package org.maun.messenger

import java.util.Base64
import org.json.JSONObject

/** Metadata and a normal Maun payload, carried only inside each Signal ciphertext. */
object DeviceEnvelope {
    data class Content(val messageId: String, val sender: String, val recipient: String, val payload: ByteArray)
    private val id = Regex("[0-9a-f]{64}")
    private val message = Regex("[0-9a-f]{32}")

    fun encode(messageId: String, sender: String, recipient: String, payload: ByteArray): ByteArray {
        require(messageId.matches(message) && sender.matches(id) && recipient.matches(id) && sender != recipient)
        require(payload.isNotEmpty() && payload.size <= DeviceFanoutOutbox.MAX_PAYLOAD_BYTES)
        return JSONObject().put("v", 1).put("id", messageId).put("from", sender).put("to", recipient)
            .put("payload", Base64.getEncoder().encodeToString(payload)).toString().toByteArray(Charsets.UTF_8)
            .also { require(it.size <= DeviceFanoutOutbox.MAX_PAYLOAD_BYTES) }
    }

    /** Caller must authenticate the sender's device and verify both account IDs before saving. */
    fun decode(data: ByteArray): Content? = try {
        require(data.isNotEmpty() && data.size <= DeviceFanoutOutbox.MAX_PAYLOAD_BYTES)
        val obj = JSONObject(data.toString(Charsets.UTF_8))
        require(obj.get("v") == 1)
        val messageId = obj.get("id") as String
        val sender = obj.get("from") as String
        val recipient = obj.get("to") as String
        require(messageId.matches(message) && sender.matches(id) && recipient.matches(id) && sender != recipient)
        val encoded = obj.get("payload") as String
        require(encoded.length <= 10924)
        val payload = Base64.getDecoder().decode(encoded)
        require(payload.isNotEmpty() && payload.size <= DeviceFanoutOutbox.MAX_PAYLOAD_BYTES)
        Content(messageId, sender, recipient, payload)
    } catch (_: Exception) {
        null
    }
}
