package org.maun.messenger

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
import org.maun.messenger.support.FakeDb
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DeviceFanoutOutboxTest {
    private lateinit var database: AppDatabase
    private lateinit var sender: Identity
    private lateinit var outbox: DeviceFanoutOutbox

    private class Destination(account: Identity, number: Byte) {
        val identity = Identity.generate()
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
        outbox = DeviceFanoutOutbox(database, database.deviceOutbox(), sender, SignalSessions.newRegistrationId(), RoomSignalStorage(database.signal()))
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
