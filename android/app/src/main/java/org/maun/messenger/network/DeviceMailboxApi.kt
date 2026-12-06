package org.maun.messenger.network

import java.util.Base64
import org.json.JSONObject

/** Experimental ciphertext-only device transport. Not connected to the chat engine. */
class DeviceMailboxApi(private val link: RelayLink) {
    data class Delivery(val sequence: Long, val senderAccount: String, val senderDevice: String, val kind: Int, val body: ByteArray, val token: String, val at: Long)

    /** Retry with the same message ID and the exact same persisted ciphertext. */
    suspend fun send(accountId: String, deviceId: String, messageId: String, kind: Int, ciphertext: ByteArray) {
        require(accountId.matches(Regex("[0-9a-f]{64}")))
        require(deviceId.matches(Regex("[0-9a-f]{32}")) && messageId.matches(Regex("[0-9a-f]{32}")))
        require(kind == 2 || kind == 3)
        require(ciphertext.size in 1..8192)
        val frame = JSONObject().put("t", "md_send").put("to", accountId).put("deviceId", deviceId)
            .put("messageId", messageId).put("kind", kind).put("body", Base64.getEncoder().encodeToString(ciphertext))
        if (link.request(frame).optString("t") != "md_stored") throw RelayException("Device message was not stored")
    }

    /** Returns one unacknowledged ciphertext, or null. A caller must verify the sender's device authorization. */
    suspend fun poll(): Delivery? {
        val reply = link.request(JSONObject().put("t", "md_poll"))
        try {
            require(reply.get("t") == "md_delivery" && reply.has("message"))
            if (reply.isNull("message")) return null
            val message = reply.getJSONObject("message")
            fun hex(name: String, length: Int): String {
                val value = message.get(name) as? String ?: error("invalid identifier")
                require(value.length == length && value.all { it in '0'..'9' || it in 'a'..'f' })
                return value
            }
            fun long(name: String): Long {
                val value = message.get(name)
                require(value is Int || value is Long)
                return (value as Number).toLong().also { require(it > 0) }
            }
            val kind = message.get("kind")
            require(kind is Int && (kind == 2 || kind == 3))
            val encoded = message.get("body") as? String ?: error("invalid ciphertext")
            require(encoded.length <= 10924)
            val body = Base64.getDecoder().decode(encoded)
            require(body.size in 1..8192)
            return Delivery(long("seq"), hex("from", 64), hex("senderDevice", 32), kind, body, hex("token", 32), long("at"))
        } catch (error: Exception) {
            throw RelayException("Invalid device delivery", error)
        }
    }

    /** ACK only after decrypting and durably storing the message and updated ratchet together. */
    suspend fun acknowledge(delivery: Delivery) {
        val frame = JSONObject().put("t", "md_ack").put("seq", delivery.sequence).put("token", delivery.token)
        if (link.request(frame).optString("t") != "md_acked") throw RelayException("Device acknowledgement was not accepted")
    }
}
