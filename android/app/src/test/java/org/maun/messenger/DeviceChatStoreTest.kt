package org.maun.messenger

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maun.messenger.data.MessageKind
import org.maun.messenger.data.MessageStatus
import org.maun.messenger.data.ReceiptLevel
import org.maun.messenger.support.FakeDb

class DeviceChatStoreTest {
    private val self = "ab".repeat(32)
    private val peer = "cd".repeat(32)
    private val db = FakeDb()
    private val chat = DeviceChatStore(self, db) { 1000 }
    private fun content(from: String, to: String, payload: Payload) =
        DeviceEnvelope.Content("01".repeat(16), from, to, Payload.encode(payload))

    @Test
    fun `incoming and sender-device copies use the normal chat table without claiming receipts`() {
        db.addContact(peer)
        db.inTransaction { chat.save(content(peer, self, Payload.Text("id1", 1200, "hello"))) }
        db.inTransaction { chat.save(content(self, peer, Payload.Text("id2", 900, "reply", "id1"))) }
        val messages = db.messagesWith(peer)
        assertEquals(2, messages.size)
        assertFalse(messages[0].outgoing)
        assertTrue(messages[0].unread)
        assertEquals(1000L, messages[0].at)
        assertEquals(ReceiptLevel.NONE, messages[0].receipt)
        assertTrue(messages[1].outgoing)
        assertFalse(messages[1].unread)
        assertEquals(MessageStatus.PENDING, messages[1].status)
        assertEquals("id1", messages[1].replyTo)
        db.inTransaction { chat.save(content(peer, self, Payload.Text("id1", 1200, "hello"))) }
        assertEquals(2, db.messagesWith(peer).size)
    }

    @Test
    fun `encrypted file pointer and key are stored as remote and not uploaded again`() {
        val file = Attachment("12".repeat(32), Base64.getEncoder().encodeToString(ByteArray(32) { 7 }), "voice.ogg", "audio/ogg", 42, duration = 500)
        db.addContact(peer)
        db.inTransaction { chat.save(content(peer, self, Payload.File("file1", 10, file))) }
        val row = db.messagesWith(peer).single()
        assertEquals(MessageKind.FILE, row.kind)
        val saved = Attachment.fromLocal(row.text)!!
        assertEquals(file.key, saved.key)
        assertEquals(file.secret, saved.secret)
        assertEquals(Attachment.REMOTE, saved.state)
        assertTrue(saved.isVoice)
    }

    @Test
    fun `unknown control payloads and unknown outgoing contacts fail closed`() {
        assertThrows(UnsupportedOperationException::class.java) {
            db.inTransaction { chat.save(content(peer, self, Payload.Receipt(delivered = listOf("id")))) }
        }
        assertThrows(IllegalStateException::class.java) {
            db.inTransaction { chat.save(content(self, peer, Payload.Text("id", 1, "text"))) }
        }
        assertTrue(db.messagesWith(peer).isEmpty())
    }

    @Test
    fun `blocked peer has no stored messages`() {
        db.addContact(peer)
        db.block(org.maun.messenger.data.BlockedEntity(peer, 1))
        db.inTransaction { chat.save(content(peer, self, Payload.Text("id", 1, "text"))) }
        assertTrue(db.messagesWith(peer).isEmpty())
    }
}
