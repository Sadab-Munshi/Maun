package org.maun.messenger

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.maun.messenger.crypto.AuthorizedDevice
import org.maun.messenger.crypto.DeviceAuthorization
import org.maun.messenger.crypto.DeviceCertificate
import org.maun.messenger.crypto.DeviceSignalSessions
import org.maun.messenger.crypto.Identity
import org.maun.messenger.crypto.PeerKeys
import org.maun.messenger.crypto.SignalSessions
import org.maun.messenger.crypto.SoftwareDeviceSigner
import org.maun.messenger.data.AppDatabase
import org.maun.messenger.data.RoomSignalStorage
import org.maun.messenger.data.DeviceOutboxEntity
import org.maun.messenger.data.MetaEntry
import org.maun.messenger.support.FakeDb
import org.maun.messenger.network.DeviceMailboxApi
import org.maun.messenger.network.DeviceDiscoveryApi
import org.maun.messenger.network.Ready
import org.maun.messenger.network.RelayException
import org.maun.messenger.network.RelayLink
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DeviceFanoutOutboxTest {
    private lateinit var database: AppDatabase
    private lateinit var sender: Identity
    private lateinit var outbox: DeviceFanoutOutbox

    private class Destination(account: Identity, number: Byte, val identity: Identity = Identity.generate()) {
        private val signer = SoftwareDeviceSigner().apply { create(ByteArray(32)) }
        val id = ByteArray(16) { number }
        private val challenge = ByteArray(32)
        val authorized: AuthorizedDevice
        val store = FakeDb()
        val registration = SignalSessions.newRegistrationId()
        val keys: PeerKeys
        init {
            val transcript = DeviceAuthorization.transcript(account.publicKey, id, DeviceAuthorization.Type.PHONE, identity.publicKey, signer.publicKeySpki(), challenge)
            authorized = AuthorizedDevice.verify(account.id, DeviceCertificate(id, DeviceAuthorization.Type.PHONE, identity.publicKey, signer.publicKeySpki(), challenge,
                account.sign(transcript), identity.sign(transcript), signer.sign(transcript)))!!
            val sessions = SignalSessions(identity, registration, store)
            val published = store.inTransaction { sessions.publishedKeys(1_000).first }
            val otk = store.inTransaction { sessions.newOneTimeKeys(1).single() }
            keys = PeerKeys(registration, published.signedPreKey, published.kyberPreKey, otk)
        }
    }

    @Before
    fun open() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        sender = Identity.generate()
        outbox = DeviceFanoutOutbox(database, database.deviceOutbox(), database.meta(), sender, SignalSessions.newRegistrationId(), RoomSignalStorage(database.signal()))
    }

    @After
    fun close() = database.close()

    @Test
    fun `ratchets and every target ciphertext commit together and retries reuse bytes`() {
        val account = Identity.generate()
        val first = Destination(account, 1)
        val second = Destination(account, 2)
        val message = "01".repeat(16)
        val payload = "hello devices".toByteArray()
        val targets = listOf(DeviceFanoutOutbox.Target(first.authorized, first.keys), DeviceFanoutOutbox.Target(second.authorized, second.keys))
        val rows = outbox.prepare(message, payload, targets)
        assertEquals(2, rows.size)
        assertFalse(rows[0].cipher.contentEquals(rows[1].cipher))
        val retry = outbox.prepare(message, payload, targets.reversed())
        assertArrayEquals(rows[0].cipher, retry[0].cipher)
        assertArrayEquals(rows[1].cipher, retry[1].cipher)
        assertThrows(IllegalArgumentException::class.java) { outbox.prepare(message, "changed".toByteArray(), targets) }
        assertThrows(IllegalArgumentException::class.java) { outbox.prepare(message, payload, targets.take(1)) }
        assertTrue(outbox.markSent(rows[0]))
        assertEquals(1, outbox.pending().size)
        assertEquals(0, outbox.deleteCompleted(message))
        assertArrayEquals(rows[1].cipher, outbox.prepare(message, payload, targets)[1].cipher)
        assertTrue(outbox.markSent(rows[1]))
        assertEquals(2, outbox.deleteCompleted(message))
        assertTrue(outbox.pending().isEmpty())
    }

    @Test
    fun `lost send response keeps the same ciphertext pending for retry`() = runBlocking {
        val destination = Destination(Identity.generate(), 1)
        val row = outbox.prepare("03".repeat(16), "retry".toByteArray(), listOf(DeviceFanoutOutbox.Target(destination.authorized, destination.keys))).single()
        val frames = mutableListOf<String>()
        val link = object : RelayLink {
            override val ready: Ready? = null
            override suspend fun request(frame: JSONObject, timeoutMillis: Long): JSONObject {
                frames.add(frame.getString("body"))
                if (frames.size == 1) throw RelayException("response lost")
                return JSONObject().put("t", "md_stored")
            }
            override fun send(frame: JSONObject) = false
        }
        val mailbox = DeviceMailboxApi(link)
        assertThrows(RelayException::class.java) { runBlocking { outbox.deliver(row, destination.authorized, mailbox) } }
        assertEquals(1, outbox.pending().size)
        assertTrue(outbox.deliver(outbox.pending().single(), destination.authorized, mailbox))
        assertEquals(frames[0], frames[1])
        assertTrue(outbox.pending().isEmpty())
    }

    @Test
    fun `pending ciphertexts are delivered in preparation order rather than message id order`() {
        val target = Destination(Identity.generate(), 1)
        outbox.prepare("ff".repeat(16), byteArrayOf(1), listOf(DeviceFanoutOutbox.Target(target.authorized, target.keys)))
        outbox.prepare("00".repeat(16), byteArrayOf(2), listOf(DeviceFanoutOutbox.Target(target.authorized, null)))
        // Simulates rowid reassignment by database maintenance, not message order.
        database.openHelper.writableDatabase.execSQL("UPDATE device_outbox SET rowid = 100 WHERE message_id = ?", arrayOf("ff".repeat(16)))
        assertEquals(listOf("ff".repeat(16), "00".repeat(16)), outbox.pending().map { it.messageId })
        database.openHelper.writableDatabase.execSQL("VACUUM")
        assertEquals(listOf("ff".repeat(16), "00".repeat(16)), outbox.pending().map { it.messageId })
    }

    @Test
    fun `untracked old rows stop both sending and preparing rather than reorder`() {
        val target = Destination(Identity.generate(), 1)
        val oldId = "12".repeat(16)
        database.deviceOutbox().insert(DeviceOutboxEntity(oldId, target.authorized.accountId, target.authorized.deviceId,
            target.authorized.identityId, "hash", "targets", 3, byteArrayOf(1), false))
        assertThrows(IllegalStateException::class.java) { outbox.pending() }
        assertThrows(IllegalStateException::class.java) {
            outbox.prepare("34".repeat(16), byteArrayOf(1), listOf(DeviceFanoutOutbox.Target(target.authorized, target.keys)))
        }
        assertEquals(1, database.deviceOutbox().all().size)
    }

    @Test
    fun `invalid and duplicate persisted order fail closed`() {
        val target = Destination(Identity.generate(), 1)
        val one = "12".repeat(16)
        val two = "34".repeat(16)
        outbox.prepare(one, byteArrayOf(1), listOf(DeviceFanoutOutbox.Target(target.authorized, target.keys)))
        outbox.prepare(two, byteArrayOf(2), listOf(DeviceFanoutOutbox.Target(target.authorized, null)))
        database.meta().putInTransaction(MetaEntry("md-outbox-order:v1:$two", "1"))
        assertThrows(IllegalStateException::class.java) { outbox.pending() }
        database.meta().putInTransaction(MetaEntry("md-outbox-order:v1:$two", "not-a-number"))
        assertThrows(IllegalStateException::class.java) { outbox.pending() }
    }

    @Test
    fun `completed order metadata is cleaned and counter never reused`() {
        val target = Destination(Identity.generate(), 1)
        val one = "12".repeat(16)
        val row = outbox.prepare(one, byteArrayOf(1), listOf(DeviceFanoutOutbox.Target(target.authorized, target.keys))).single()
        assertEquals("1", database.meta().getInTransaction("md-outbox-order:v1:$one"))
        outbox.markSent(row)
        assertEquals(1, outbox.deleteCompleted(one))
        assertEquals(null, database.meta().getInTransaction("md-outbox-order:v1:$one"))
        val two = "34".repeat(16)
        outbox.prepare(two, byteArrayOf(2), listOf(DeviceFanoutOutbox.Target(target.authorized, null)))
        assertEquals("2", database.meta().getInTransaction("md-outbox-order:v1:$two"))
    }

    @Test
    fun `wiping messages also clears experimental queued ciphertext`() = runBlocking {
        val destination = Destination(Identity.generate(), 1)
        outbox.prepare("04".repeat(16), byteArrayOf(1), listOf(DeviceFanoutOutbox.Target(destination.authorized, destination.keys)))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val chat = ChatEngine(sender.id, SignalSessions(sender, SignalSessions.newRegistrationId(), RoomSignalStorage(database.signal())),
                database.chat(), database, scope, deviceOutbox = database.deviceOutbox())
            chat.wipeMessages()
            assertTrue(outbox.pending().isEmpty())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `coordinator fans out to all recipients and other sender devices and holds failures in order`() = runBlocking {
        val ownAccount = Identity.generate()
        val peerAccount = Identity.generate()
        val origin = Destination(ownAccount, 1, sender)
        val ownOther = Destination(ownAccount, 2)
        val first = Destination(peerAccount, 3)
        val second = Destination(peerAccount, 4)
        val devices = listOf(origin, ownOther, first, second)
        val entries = devices.groupBy { it.authorized.accountId }.mapValues { (_, members) ->
            members.map { DeviceDiscoveryApi.Entry(it.authorized, false) }
        }
        var keyRequests = 0
        val sent = mutableListOf<Pair<String, String>>()
        var failOnce = true
        val link = object : RelayLink {
            override val ready: Ready? = null
            override suspend fun request(frame: JSONObject, timeoutMillis: Long): JSONObject {
                val id = frame.getString("deviceId")
                val message = frame.getString("messageId")
                sent.add(id to message)
                if (id == first.authorized.deviceId && failOnce) {
                    failOnce = false
                    throw RelayException("lost reply")
                }
                return JSONObject().put("t", "md_stored")
            }
            override fun send(frame: JSONObject) = false
        }
        val coordinator = DeviceFanoutCoordinator(ownAccount.id, origin.authorized.deviceId, outbox,
            { account -> entries[account] ?: emptyList() },
            { device -> keyRequests++; devices.single { it.authorized.deviceId == device.deviceId }.keys }, DeviceMailboxApi(link))
        val one = "ff".repeat(16)
        val two = "00".repeat(16)
        val payload = "message".toByteArray()
        val rows = coordinator.prepare(one, peerAccount.id, payload)
        assertEquals(3, rows.size)
        assertEquals(setOf(ownOther.authorized.deviceId, first.authorized.deviceId, second.authorized.deviceId), rows.map { it.deviceId }.toSet())
        assertEquals(3, keyRequests)
        coordinator.prepare(one, peerAccount.id, payload)
        assertEquals(3, keyRequests)
        coordinator.prepare(two, peerAccount.id, "later".toByteArray())
        assertEquals(3, keyRequests)
        for (destination in listOf(ownOther, first, second)) {
            val row = rows.single { it.deviceId == destination.authorized.deviceId }
            val receiver = DeviceSignalSessions(destination.identity, destination.registration, destination.store, origin.authorized)
            val decoded = destination.store.inTransaction { DeviceEnvelope.decode(receiver.decrypt(row.kind, row.cipher)) }!!
            assertEquals(ownAccount.id, decoded.sender)
            assertEquals(peerAccount.id, decoded.recipient)
            assertEquals(one, decoded.messageId)
            assertArrayEquals(payload, decoded.payload)
        }
        val pass = coordinator.drain()
        assertEquals(4, pass.sent)
        assertEquals(setOf(DeviceFanoutCoordinator.DeviceRef(peerAccount.id, first.authorized.deviceId)), pass.held.keys)
        assertEquals(listOf(one), sent.filter { it.first == first.authorized.deviceId }.map { it.second })
        assertEquals(2, outbox.pending().size)
        val retry = coordinator.drain()
        assertEquals(2, retry.sent)
        assertTrue(retry.held.isEmpty())
        assertEquals(listOf(one, one, two), sent.filter { it.first == first.authorized.deviceId }.map { it.second })
        assertTrue(outbox.pending().isEmpty())
    }

    @Test
    fun `coordinator refuses missing sender and empty recipient device lists`() = runBlocking {
        val own = Identity.generate()
        val peer = Identity.generate()
        val origin = Destination(own, 1, sender)
        val link = object : RelayLink {
            override val ready: Ready? = null
            override suspend fun request(frame: JSONObject, timeoutMillis: Long) = JSONObject()
            override fun send(frame: JSONObject) = false
        }
        val coordinator = DeviceFanoutCoordinator(own.id, origin.authorized.deviceId, outbox,
            { account -> if (account == own.id) listOf(DeviceDiscoveryApi.Entry(origin.authorized, false)) else emptyList() },
            { throw IllegalStateException("must not fetch") }, DeviceMailboxApi(link))
        assertThrows(IllegalArgumentException::class.java) { runBlocking { coordinator.prepare("ab".repeat(16), peer.id, byteArrayOf(1)) } }
        assertTrue(outbox.pending().isEmpty())
    }

    @Test
    fun `failure for one target rolls back all prior sessions and ciphertexts`() {
        val account = Identity.generate()
        val first = Destination(account, 1)
        val second = Destination(account, 2)
        val message = "02".repeat(16)
        val storage = RoomSignalStorage(database.signal())
        val session = DeviceSignalSessions(sender, SignalSessions.newRegistrationId(), storage, first.authorized)
        val targets = listOf(DeviceFanoutOutbox.Target(first.authorized, first.keys), DeviceFanoutOutbox.Target(second.authorized, null))
        assertThrows(IllegalArgumentException::class.java) { outbox.prepare(message, byteArrayOf(1), targets) }
        assertTrue(outbox.pending().isEmpty())
        assertFalse(database.inTransaction { session.hasSession() })
        val saved = outbox.prepare(message, byteArrayOf(1), listOf(targets[0], DeviceFanoutOutbox.Target(second.authorized, second.keys)))
        assertEquals(2, saved.size)
        assertTrue(database.inTransaction { session.hasSession() })
    }
}
