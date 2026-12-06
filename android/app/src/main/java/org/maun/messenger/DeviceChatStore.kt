package org.maun.messenger

import org.maun.messenger.data.ChatDao
import org.maun.messenger.data.MessageEntity
import org.maun.messenger.data.MessageKind
import org.maun.messenger.data.MessageStatus
import org.maun.messenger.data.ReceiptLevel

/**
 * Experimental adapter from a validated, decrypted device envelope to Maun's
 * normal chat table. Call only from DeviceInboxProcessor's database transaction,
 * with the same ChatDao, Signal storage and receipt metadata database. This is
 * not installed in Messenger; receipts, notifications, control payloads and
 * attachment retrieval on companion devices still need integration.
 *
 * A supported blocked message is deliberately discarded as in legacy chat.
 * Unsupported payloads throw so the mailbox consumer cannot ACK and lose them.
 */
class DeviceChatStore(
    private val selfAccount: String,
    private val dao: ChatDao,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun save(content: DeviceEnvelope.Content) {
        require(content.sender != content.recipient && (content.sender == selfAccount || content.recipient == selfAccount))
        val outgoing = content.sender == selfAccount
        val peer = if (outgoing) content.recipient else content.sender
        val payload = Payload.decode(content.payload)
        val (id, at, kind, text, reply) = when (payload) {
            is Payload.Text -> Fields(payload.id, payload.sentAt, MessageKind.TEXT, payload.text, payload.replyTo)
            is Payload.File -> Fields(payload.id, payload.sentAt, MessageKind.FILE, payload.file.toLocal(), null)
            is Payload.Pin -> Fields(payload.id, payload.sentAt, MessageKind.LOCATION, payload.place.toLocal(), null)
            else -> throw UnsupportedOperationException("Device payload type is not integrated")
        }
        if (dao.isBlocked(peer)) return
        if (outgoing) check(dao.isContact(peer)) { "Cannot sync an outgoing message for an unknown contact" }
        // Do not claim a delivery receipt: per-device receipt sending is not
        // integrated. Sender-side relay acceptance also remains unknown here.
        dao.insertMessage(MessageEntity(peer = peer, id = id, outgoing = outgoing, kind = kind, text = text,
            at = minOf(at, now()), status = MessageStatus.PENDING, unread = !outgoing,
            receipt = ReceiptLevel.NONE, replyTo = reply?.takeIf { dao.seqOf(peer, it) != null }))
    }

    private data class Fields(val id: String, val at: Long, val kind: Int, val text: String, val reply: String?)
}
