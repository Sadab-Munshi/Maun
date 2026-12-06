package org.maun.messenger.network

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.maun.messenger.crypto.Identity
import org.maun.messenger.crypto.DeviceAuthorization
import org.maun.messenger.crypto.DeviceCertificate
import org.maun.messenger.crypto.DeviceSignalSessions
import org.maun.messenger.crypto.SoftwareDeviceSigner
import org.maun.messenger.crypto.SignalSessions
import org.maun.messenger.support.FakeDb

/**
 * Runs the app's real connection code against a real relay: libsignal signs
 * with the identity key and the relay's WebCrypto checks it. Skipped unless
 * MAUN_TEST_RELAY_URL is set, e.g. to http://127.0.0.1:8787 while
 * `npm run dev` is running in /backend. CI starts a relay for these tests.
 */
class RelayConnectionTest {

    private lateinit var relayUrl: HttpUrl
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** A phone as the connection sees it: an identity, a device key, and a "registered" flag. */
    private inner class Phone(val identity: Identity = Identity.generate()) {
        val device = SoftwareDeviceSigner()
        var registered = false
        var logins = 0

        fun connection() = RelayConnection(
            relayUrl = relayUrl,
            identity = identity,
            device = device,
            scope = scope,
            isRegistered = { registered },
            onLoggedIn = {
                registered = true
                logins++
            },
            backoff = Backoff(baseMillis = 50, maxMillis = 200),
        )
    }

    private fun RelayConnection.settle(): RelayState = runBlocking {
        withTimeout(15_000) { state.first { it is RelayState.Online || it is RelayState.Rejected } }
    }

    @Before
    fun requireRelay() {
        val configured = System.getenv("MAUN_TEST_RELAY_URL")
        assumeTrue("MAUN_TEST_RELAY_URL not set", !configured.isNullOrBlank())
        relayUrl = configured!!.toHttpUrl()
    }

    @After
    fun stopEverything() {
        scope.cancel()
    }

    @Test
    fun `an account can enroll a signed device through the real relay`() = runBlocking {
        val phone = Phone()
        val link = phone.connection()
        link.start()
        assertEquals(RelayState.Online, link.settle())
        val api = DeviceEnrollmentApi(link)
        val challenge = api.challenge()
        val device = Identity.generate()
        val auth = SoftwareDeviceSigner().apply { create(challenge) }
        val deviceId = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        val authKey = auth.publicKeySpki()
        val transcript = DeviceAuthorization.transcript(
            phone.identity.publicKey, deviceId, DeviceAuthorization.Type.PHONE, device.publicKey, authKey, challenge,
        )
        val certificate = DeviceCertificate(
            deviceId, DeviceAuthorization.Type.PHONE, device.publicKey, authKey, challenge,
            phone.identity.sign(transcript), device.sign(transcript), auth.sign(transcript),
        )
        api.enroll(phone.identity.id, certificate)
        assertThrows(RelayException::class.java) { runBlocking { api.enroll(phone.identity.id, certificate) } }
        val companion = RelayConnection(
            relayUrl = relayUrl,
            identity = device,
            device = auth,
            scope = scope,
            isRegistered = { true },
            onLoggedIn = {},
            backoff = Backoff(baseMillis = 50, maxMillis = 200),
            companion = CompanionCredentials(phone.identity.id, deviceId),
        )
        companion.start()
        assertEquals(RelayState.Online, companion.settle())
        assertTrue(companion.echo() >= 0)
        assertTrue(link.echo() >= 0)
        val discovery = DeviceDiscoveryApi(link)
        val before = discovery.list(phone.identity.id)
        assertEquals(1, before.size)
        assertEquals(device.id, before.single().device.identityId)
        assertFalse(before.single().revoked)
        assertEquals(1, DeviceDiscoveryApi(companion).list(phone.identity.id).size)
        val store = FakeDb()
        val sessions = SignalSessions(device, SignalSessions.newRegistrationId(), store)
        val published = store.inTransaction { sessions.publishedKeys(1_000).first }
        val oneTime = store.inTransaction { sessions.newOneTimeKeys(1) }
        DevicePrekeyApi(companion).publish(published)
        DevicePrekeyApi(companion).publishOneTime(oneTime)
        val fetched = DevicePrekeyApi(link).fetch(before.single().device)
        assertEquals(published.registrationId, fetched.registrationId)
        assertEquals(oneTime.single().id, fetched.oneTimePreKey!!.id)
        DevicePrekeyApi(companion).publishOneTime(oneTime)
        assertEquals(null, DevicePrekeyApi(link).fetch(before.single().device).oneTimePreKey)
        val mailbox = DeviceMailboxApi(companion)
        val ciphertext = ByteArray(24) { it.toByte() }
        mailbox.send(phone.identity.id, before.single().device.deviceId, "ab".repeat(16), 3, ciphertext)
        val delivery = mailbox.poll()!!
        assertEquals(phone.identity.id, delivery.senderAccount)
        assertEquals(before.single().device.deviceId, delivery.senderDevice)
        assertArrayEquals(ciphertext, delivery.body)
        mailbox.acknowledge(delivery)
        assertEquals(null, mailbox.poll())
        val revokeChallenge = api.challenge()
        val revoke = DeviceAuthorization.revocationTranscript(phone.identity.publicKey, deviceId, revokeChallenge)
        api.revoke(deviceId, revokeChallenge, phone.identity.sign(revoke))
        assertTrue(discovery.list(phone.identity.id).single().revoked)
        assertThrows(RelayException::class.java) { runBlocking { api.revoke(deviceId, revokeChallenge, phone.identity.sign(revoke)) } }
        assertTrue(link.echo() >= 0)
        companion.stop()
        link.stop()
    }

    @Test
    fun `two enrolled devices exchange signal ciphertext through the real relay`() = runBlocking {
        val aliceAccount = Phone()
        val bobAccount = Phone()
        val alicePrimary = aliceAccount.connection().also { it.start() }
        val bobPrimary = bobAccount.connection().also { it.start() }
        assertEquals(RelayState.Online, alicePrimary.settle())
        assertEquals(RelayState.Online, bobPrimary.settle())

        data class Enrolled(val identity: Identity, val connection: RelayConnection, val database: FakeDb, val registration: Int)
        suspend fun enroll(account: Phone, primary: RelayConnection): Enrolled {
            val api = DeviceEnrollmentApi(primary)
            val challenge = api.challenge()
            val identity = Identity.generate()
            val signer = SoftwareDeviceSigner().apply { create(challenge) }
            val id = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
            val transcript = DeviceAuthorization.transcript(account.identity.publicKey, id, DeviceAuthorization.Type.PHONE, identity.publicKey, signer.publicKeySpki(), challenge)
            api.enroll(account.identity.id, DeviceCertificate(id, DeviceAuthorization.Type.PHONE, identity.publicKey, signer.publicKeySpki(), challenge,
                account.identity.sign(transcript), identity.sign(transcript), signer.sign(transcript)))
            val socket = RelayConnection(relayUrl, identity, signer, scope, { true }, {},
                backoff = Backoff(baseMillis = 50, maxMillis = 200), companion = CompanionCredentials(account.identity.id, id))
            socket.start()
            assertEquals(RelayState.Online, socket.settle())
            return Enrolled(identity, socket, FakeDb(), SignalSessions.newRegistrationId())
        }
        val alice = enroll(aliceAccount, alicePrimary)
        val bob = enroll(bobAccount, bobPrimary)
        val bobSignal = SignalSessions(bob.identity, bob.registration, bob.database)
        val published = bob.database.inTransaction { bobSignal.publishedKeys(1_000).first }
        val otks = bob.database.inTransaction { bobSignal.newOneTimeKeys(1) }
        DevicePrekeyApi(bob.connection).publish(published)
        DevicePrekeyApi(bob.connection).publishOneTime(otks)
        val aliceCertificate = DeviceDiscoveryApi(bob.connection).list(aliceAccount.identity.id).single().device
        val bobCertificate = DeviceDiscoveryApi(alice.connection).list(bobAccount.identity.id).single().device
        val bundle = DevicePrekeyApi(alice.connection).fetch(bobCertificate)
        val aliceSession = DeviceSignalSessions(alice.identity, alice.registration, alice.database, bobCertificate)
        val bobSession = DeviceSignalSessions(bob.identity, bob.registration, bob.database, aliceCertificate)
        val plaintext = "hello from the enrolled device".toByteArray()
        val encrypted = alice.database.inTransaction {
            aliceSession.startSession(bundle)
            aliceSession.encrypt(plaintext)
        }
        val aliceMailbox = DeviceMailboxApi(alice.connection)
        val bobMailbox = DeviceMailboxApi(bob.connection)
        aliceMailbox.send(bobAccount.identity.id, bobCertificate.deviceId, "12".repeat(16), encrypted.kind, encrypted.body)
        val received = bobMailbox.poll()!!
        assertEquals(aliceAccount.identity.id, received.senderAccount)
        assertEquals(aliceCertificate.deviceId, received.senderDevice)
        assertArrayEquals(plaintext, bob.database.inTransaction { bobSession.decrypt(received.kind, received.body) })
        bobMailbox.acknowledge(received)
        assertEquals(null, bobMailbox.poll())
        val reply = "and a reply".toByteArray()
        val sealedReply = bob.database.inTransaction { bobSession.encrypt(reply) }
        bobMailbox.send(aliceAccount.identity.id, aliceCertificate.deviceId, "34".repeat(16), sealedReply.kind, sealedReply.body)
        val deliveredReply = aliceMailbox.poll()!!
        assertArrayEquals(reply, alice.database.inTransaction { aliceSession.decrypt(deliveredReply.kind, deliveredReply.body) })
        aliceMailbox.acknowledge(deliveredReply)
        alice.connection.stop(); bob.connection.stop(); alicePrimary.stop(); bobPrimary.stop()
    }

    @Test
    fun `a new phone registers, then logs in on the next connection`() {
        val phone = Phone()
        val first = phone.connection()
        assertEquals(RelayState.Offline, first.state.value)

        first.start()
        assertEquals(RelayState.Online, first.settle())
        assertTrue(phone.registered)
        assertEquals("the device key is created once, against the relay's nonce", 1, phone.device.challenges.size)
        assertEquals(32, phone.device.challenges.single().size)
        assertTrue(runBlocking { first.echo() } >= 0)
        first.stop()
        assertEquals(RelayState.Offline, first.state.value)

        val keyBefore = phone.device.publicKeySpki()
        val second = phone.connection()
        second.start()
        assertEquals(RelayState.Online, second.settle())
        assertEquals(2, phone.logins)
        assertArrayEquals("logging in must not replace the device key", keyBefore, phone.device.publicKeySpki())
        assertTrue(runBlocking { second.echo() } >= 0)
        second.stop()
    }

    @Test
    fun `a different phone cannot take over a registered ID`() {
        val owner = Phone()
        val ownerConnection = owner.connection()
        ownerConnection.start()
        assertEquals(RelayState.Online, ownerConnection.settle())

        // Someone who copied the identity key, but not the device key.
        val thief = Phone(identity = Identity.restore(owner.identity.serialize()))
        val thiefConnection = thief.connection()
        thiefConnection.start()
        val outcome = thiefConnection.settle()
        assertTrue("expected a refusal, got $outcome", outcome is RelayState.Rejected)
        assertFalse(thief.registered)
        assertFalse("the thief must not have created a key", thief.device.exists())

        // The owner's connection was not disturbed.
        assertEquals(RelayState.Online, ownerConnection.state.value)
        assertTrue(runBlocking { ownerConnection.echo() } >= 0)
        ownerConnection.stop()
    }

    @Test
    fun `a stolen identity key with some other device key is refused`() {
        val owner = Phone()
        val ownerConnection = owner.connection()
        ownerConnection.start()
        assertEquals(RelayState.Online, ownerConnection.settle())
        ownerConnection.stop()

        val thief = Phone(identity = Identity.restore(owner.identity.serialize()))
        thief.device.create(ByteArray(32))
        val thiefConnection = thief.connection()
        thiefConnection.start()
        val outcome = thiefConnection.settle()
        assertTrue("expected a refusal, got $outcome", outcome is RelayState.Rejected)
        assertEquals("The relay did not accept this phone's login key.", (outcome as RelayState.Rejected).reason)
    }

    @Test
    fun `a phone that was registered does not silently register again`() {
        val phone = Phone()
        phone.registered = true // This phone believes it has an account; the relay has none.
        val connection = phone.connection()
        connection.start()
        val outcome = connection.settle()
        assertTrue("expected a refusal, got $outcome", outcome is RelayState.Rejected)
        assertFalse("the device key must not be created or replaced", phone.device.exists())
    }

    @Test
    fun `echo needs a live connection`() {
        val connection = Phone().connection()
        val error = assertThrows(RelayException::class.java) { runBlocking { connection.echo() } }
        assertEquals("Not connected to the relay", error.message)
    }

    @Test
    fun `an unreachable relay is retried, not given up on`() {
        relayUrl = "http://127.0.0.1:9/".toHttpUrl()
        val connection = Phone().connection()
        connection.start()
        val state = runBlocking { withTimeout(15_000) { connection.state.first { it is RelayState.Retrying } } }
        assertTrue((state as RelayState.Retrying).reason.startsWith("Could not reach the relay"))
        // Still trying a moment later: it has not given up or stopped.
        Thread.sleep(600)
        val later = connection.state.value
        assertTrue("expected more attempts, got $later", later is RelayState.Retrying || later is RelayState.Connecting)
        connection.stop()
        assertEquals(RelayState.Offline, connection.state.value)
    }
}
