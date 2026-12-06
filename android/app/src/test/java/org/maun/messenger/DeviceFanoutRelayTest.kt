package org.maun.messenger

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.security.SecureRandom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.maun.messenger.crypto.DeviceAuthorization
import org.maun.messenger.crypto.DeviceCertificate
import org.maun.messenger.crypto.Identity
import org.maun.messenger.crypto.SignalSessions
import org.maun.messenger.crypto.SoftwareDeviceSigner
import org.maun.messenger.crypto.toHex
import org.maun.messenger.data.AppDatabase
import org.maun.messenger.data.MessageEntity
import org.maun.messenger.data.RoomSignalStorage
import org.maun.messenger.network.Backoff
import org.maun.messenger.network.CompanionCredentials
import org.maun.messenger.network.DeviceDiscoveryApi
import org.maun.messenger.network.DeviceEnrollmentApi
import org.maun.messenger.network.DeviceMailboxApi
import org.maun.messenger.network.DevicePrekeyApi
import org.maun.messenger.network.RelayConnection
import org.maun.messenger.network.RelayException
import org.maun.messenger.network.RelayLink
import org.maun.messenger.network.RelayState
import org.maun.messenger.support.FakeDb
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Experimental components against the real local relay, not the chat UI. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DeviceFanoutRelayTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val connections = mutableListOf<RelayConnection>()

    @After
    fun close() {
        connections.forEach { it.stop() }
        scope.cancel()
    }

    @Test
    fun `fanout reaches recipient devices and sender device through relay`() = runBlocking {
        val url = System.getenv("MAUN_TEST_RELAY_URL")
        assumeTrue("MAUN_TEST_RELAY_URL not set", !url.isNullOrBlank())
        val relay = url!!.toHttpUrl()
        suspend fun start(connection: RelayConnection): RelayConnection {
            connections.add(connection)
            connection.start()
            assertEquals(RelayState.Online, withTimeout(15_000) { connection.state.first { it is RelayState.Online || it is RelayState.Rejected } })
            return connection
        }
        suspend fun account(identity: Identity): RelayConnection {
            var registered = false
            return start(RelayConnection(relay, identity, SoftwareDeviceSigner(), scope, { registered }, { registered = true },
                backoff = Backoff(baseMillis = 50, maxMillis = 200)))
        }
        data class Device(val id: String, val identity: Identity, val registration: Int, val store: FakeDb, val socket: RelayConnection)
        suspend fun enroll(account: Identity, primary: RelayConnection): Device {
            val api = DeviceEnrollmentApi(primary)
            val challenge = api.challenge()
            val identity = Identity.generate()
            val signer = SoftwareDeviceSigner().apply { create(challenge) }
            val id = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val transcript = DeviceAuthorization.transcript(account.publicKey, id, DeviceAuthorization.Type.PHONE, identity.publicKey, signer.publicKeySpki(), challenge)
            api.enroll(account.id, DeviceCertificate(id, DeviceAuthorization.Type.PHONE, identity.publicKey, signer.publicKeySpki(), challenge,
                account.sign(transcript), identity.sign(transcript), signer.sign(transcript)))
            val socket = start(RelayConnection(relay, identity, signer, scope, { true }, {},
                backoff = Backoff(baseMillis = 50, maxMillis = 200), companion = CompanionCredentials(account.id, id)))
            val device = Device(id.toHex(), identity, SignalSessions.newRegistrationId(), FakeDb(), socket)
            val sessions = SignalSessions(identity, device.registration, device.store)
            val keys = device.store.inTransaction { sessions.publishedKeys(1_000).first }
            val oneTime = device.store.inTransaction { sessions.newOneTimeKeys(1) }
            DevicePrekeyApi(socket).publish(keys)
            DevicePrekeyApi(socket).publishOneTime(oneTime)
            return device
        }

        val aliceAccount = Identity.generate()
        val bobAccount = Identity.generate()
        val alicePrimary = account(aliceAccount)
        val bobPrimary = account(bobAccount)
        val alice = enroll(aliceAccount, alicePrimary)
        val aliceOther = enroll(aliceAccount, alicePrimary)
        val bob = enroll(bobAccount, bobPrimary)
        val bobOther = enroll(bobAccount, bobPrimary)
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            val outbox = DeviceFanoutOutbox(db, db.deviceOutbox(), db.meta(), alice.identity, alice.registration, RoomSignalStorage(db.signal()))
            val discovery = DeviceDiscoveryApi(alice.socket)
            val prekeys = DevicePrekeyApi(alice.socket)
            val fanout = DeviceFanoutCoordinator(aliceAccount.id, alice.id, outbox, { discovery.list(it) }, { prekeys.fetch(it) }, DeviceMailboxApi(alice.socket))
            val one = "ff".repeat(16)
            val two = "00".repeat(16)
            assertEquals(3, fanout.prepare(one, bobAccount.id, "first".toByteArray()).size)
            assertEquals(3, fanout.prepare(two, bobAccount.id, "second".toByteArray()).size)
            val sent = fanout.drain()
            assertEquals(6, sent.sent)
            assertTrue(sent.held.isEmpty())
            assertTrue(outbox.pending().isEmpty())

            for ((index, device) in listOf(aliceOther, bob, bobOther).withIndex()) {
                var loseAck = index == 0
                val link = object : RelayLink by device.socket {
                    override suspend fun request(frame: JSONObject, timeoutMillis: Long): JSONObject {
                        if (frame.optString("t") == "md_ack" && loseAck) {
                            loseAck = false
                            throw RelayException("simulated lost ACK before relay")
                        }
                        return device.socket.request(frame, timeoutMillis)
                    }
                }
                val mailbox = DeviceMailboxApi(link)
                val remote = DeviceDiscoveryApi(device.socket)
                val localAccount = if (index == 0) aliceAccount.id else bobAccount.id
                val processor = DeviceInboxProcessor(localAccount, device.id, device.identity, device.registration, device.store, device.store,
                    device.store.meta(), mailbox, { remote.list(it) }, { content ->
                        val peer = if (content.sender == localAccount) content.recipient else content.sender
                        device.store.insertMessage(MessageEntity(peer = peer, id = content.messageId, outgoing = content.sender == localAccount,
                            text = content.payload.toString(Charsets.UTF_8), at = 1))
                    })
                if (index == 0) assertThrows(RelayException::class.java) { runBlocking { processor.receiveOne() } }
                assertTrue(processor.receiveOne())
                assertTrue(processor.receiveOne())
                assertFalse(processor.receiveOne())
                val peer = if (index == 0) bobAccount.id else aliceAccount.id
                assertEquals(listOf("first", "second"), device.store.messagesWith(peer).map { it.text })
                assertEquals(listOf(one, two), device.store.messagesWith(peer).map { it.id })
            }
        } finally {
            db.close()
        }
    }
}
