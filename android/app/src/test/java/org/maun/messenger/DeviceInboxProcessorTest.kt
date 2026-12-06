package org.maun.messenger

import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maun.messenger.crypto.AuthorizedDevice
import org.maun.messenger.crypto.DeviceAuthorization
import org.maun.messenger.crypto.DeviceCertificate
import org.maun.messenger.crypto.DeviceSignalSessions
import org.maun.messenger.crypto.Identity
import org.maun.messenger.crypto.PeerKeys
import org.maun.messenger.crypto.SignalSessions
import org.maun.messenger.crypto.SoftwareDeviceSigner
import org.maun.messenger.data.MessageEntity
import org.maun.messenger.network.DeviceDiscoveryApi
import org.maun.messenger.network.DeviceMailboxApi
import org.maun.messenger.network.Ready
import org.maun.messenger.network.RelayException
import org.maun.messenger.network.RelayLink
import org.maun.messenger.support.FakeDb

class DeviceInboxProcessorTest {
    private class Device(val account: Identity, number: Byte) {
        val identity = Identity.generate()
        val store = FakeDb()
        val registration = SignalSessions.newRegistrationId()
        val signer = SoftwareDeviceSigner().apply { create(ByteArray(32)) }
        val id = ByteArray(16) { number }
        val certificate: AuthorizedDevice
        init {
            val nonce = ByteArray(32)
            val transcript = DeviceAuthorization.transcript(account.publicKey, id, DeviceAuthorization.Type.PHONE, identity.publicKey, signer.publicKeySpki(), nonce)
            certificate = AuthorizedDevice.verify(account.id, DeviceCertificate(id, DeviceAuthorization.Type.PHONE, identity.publicKey, signer.publicKeySpki(), nonce,
                account.sign(transcript), identity.sign(transcript), signer.sign(transcript)))!!
        }
    }

    private class Fixture {
        val sender = Device(Identity.generate(), 1)
        val recipient = Device(Identity.generate(), 2)
        val messageId = "12".repeat(16)
        val token = "34".repeat(16)
        var queued: JSONObject
        var failAck = false
        var failSave = false
        var acknowledgements = 0
        val link = object : RelayLink {
            override val ready: Ready? = null
            override suspend fun request(frame: JSONObject, timeoutMillis: Long): JSONObject = when (frame.getString("t")) {
                "md_poll" -> JSONObject().put("t", "md_delivery").put("message", queued)
                "md_ack" -> {
                    if (failAck) { failAck = false; throw RelayException("ack lost") }
                    acknowledgements++
                    JSONObject().put("t", "md_acked")
                }
                else -> error("unexpected frame")
            }
            override fun send(frame: JSONObject) = false
        }
        lateinit var processor: DeviceInboxProcessor
        fun newProcessor() = DeviceInboxProcessor(recipient.account.id, recipient.certificate.deviceId, recipient.identity, recipient.registration, recipient.store, recipient.store, recipient.store.meta(),
            DeviceMailboxApi(link), { account -> if (account == sender.account.id) listOf(DeviceDiscoveryApi.Entry(sender.certificate, false)) else emptyList() },
            { content ->
                if (failSave) { failSave = false; throw IllegalStateException("storage failure") }
                recipient.store.insertMessage(MessageEntity(peer = content.sender, id = content.messageId, outgoing = false, text = content.payload.toString(Charsets.UTF_8), at = 1))
            })
        init {
            val receiverSession = SignalSessions(recipient.identity, recipient.registration, recipient.store)
            val keys = recipient.store.inTransaction { receiverSession.publishedKeys(1_000).first }
            val otk = recipient.store.inTransaction { receiverSession.newOneTimeKeys(1).single() }
            val session = DeviceSignalSessions(sender.identity, sender.registration, sender.store, recipient.certificate)
            val plaintext = DeviceEnvelope.encode(messageId, sender.account.id, recipient.account.id, "hello".toByteArray())
            val sealed = sender.store.inTransaction {
                session.startSession(PeerKeys(keys.registrationId, keys.signedPreKey, keys.kyberPreKey, otk))
                session.encrypt(plaintext)
            }
            queued = JSONObject().put("seq", 1).put("from", sender.account.id).put("senderDevice", sender.certificate.deviceId)
                .put("kind", sealed.kind).put("body", Base64.getEncoder().encodeToString(sealed.body)).put("token", token).put("at", 1)
            processor = newProcessor()
        }
    }

    @Test
    fun `storage failure rolls back decryption and is never acknowledged`() = runBlocking {
        val f = Fixture()
        f.failSave = true
        assertThrows(IllegalStateException::class.java) { runBlocking { f.processor.receiveOne() } }
        assertEquals(0, f.acknowledgements)
        assertTrue(f.recipient.store.messagesWith(f.sender.account.id).isEmpty())
        assertTrue(f.processor.receiveOne())
        assertEquals("hello", f.recipient.store.messagesWith(f.sender.account.id).single().text)
        assertEquals(1, f.acknowledgements)
    }

    @Test
    fun `lost acknowledgement retries exact committed delivery without another save`() = runBlocking {
        val f = Fixture()
        f.failAck = true
        assertThrows(RelayException::class.java) { runBlocking { f.processor.receiveOne() } }
        assertEquals(1, f.recipient.store.messagesWith(f.sender.account.id).size)
        f.processor = f.newProcessor() // survives processor recreation
        assertTrue(f.processor.receiveOne())
        assertEquals(1, f.recipient.store.messagesWith(f.sender.account.id).size)
        assertEquals(1, f.acknowledgements)
    }

    @Test
    fun `different token cannot use a committed delivery receipt`() = runBlocking {
        val f = Fixture()
        f.failAck = true
        assertThrows(RelayException::class.java) { runBlocking { f.processor.receiveOne() } }
        f.queued.put("token", "ab".repeat(16))
        assertThrows(Exception::class.java) { runBlocking { f.processor.receiveOne() } }
        assertEquals(1, f.recipient.store.messagesWith(f.sender.account.id).size)
        assertEquals(0, f.acknowledgements)
    }

    @Test
    fun `a mismatched sender label never decrypts or acknowledges`() = runBlocking {
        val f = Fixture()
        f.queued.put("from", "ff".repeat(32))
        assertThrows(RelayException::class.java) { runBlocking { f.processor.receiveOne() } }
        assertFalse(f.recipient.store.messagesWith(f.sender.account.id).isNotEmpty())
        assertEquals(0, f.acknowledgements)
    }
}
