package org.maun.messenger

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DeviceEnvelopeTest {
    @Test
    fun `envelope includes the conversation destination inside ciphertext`() {
        val id = "12".repeat(16)
        val from = "ab".repeat(32)
        val to = "cd".repeat(32)
        val payload = byteArrayOf(1, 2, 3)
        val encoded = DeviceEnvelope.encode(id, from, to, payload)
        val decoded = DeviceEnvelope.decode(encoded)!!
        assertEquals(id, decoded.messageId)
        assertEquals(from, decoded.sender)
        assertEquals(to, decoded.recipient)
        assertArrayEquals(payload, decoded.payload)
        val json = JSONObject(encoded.toString(Charsets.UTF_8)).put("v", 2)
        assertNull(DeviceEnvelope.decode(json.toString().toByteArray()))
        assertNull(DeviceEnvelope.decode("not json".toByteArray()))
        assertThrows(IllegalArgumentException::class.java) { DeviceEnvelope.encode(id, from, from, payload) }
    }
}
