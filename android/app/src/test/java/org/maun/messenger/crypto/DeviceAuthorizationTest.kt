package org.maun.messenger.crypto

import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

class DeviceAuthorizationTest {
    private val account = ByteArray(32) { 1 }
    private val device = ByteArray(16) { 2 }
    private val identity = ByteArray(32) { 3 }
    private val auth = ByteArray(91) { 4 }
    private val challenge = ByteArray(32) { 5 }

    @Test
    fun `layout matches the relay`() {
        val bytes = DeviceAuthorization.transcript(account, device, DeviceAuthorization.Type.WEB, identity, auth, challenge)
        assertEquals(229, bytes.size)
        assertEquals(
            "dda15c3ca7a6ae7d2887a012af902761f70314411ca7244ad9d8bc39e4acd3cb",
            MessageDigest.getInstance("SHA-256").digest(bytes).toHex(),
        )
    }

    @Test
    fun `device login layout matches the relay and rejects malformed fields`() {
        val bytes = DeviceAuthorization.loginTranscript(account, device, challenge)
        assertEquals(
            "1667b94017876bbfd989f4e5bad499e92a1c33205a15c956063ac42d0ce06dcf",
            MessageDigest.getInstance("SHA-256").digest(bytes).toHex(),
        )
        assertThrows(IllegalArgumentException::class.java) {
            DeviceAuthorization.loginTranscript(account, ByteArray(15), challenge)
        }
    }

    @Test
    fun `revocation layout matches the relay and rejects malformed fields`() {
        val bytes = DeviceAuthorization.revocationTranscript(account, device, challenge)
        assertEquals(
            "50b4a7c08afbd96d9d2764ed20f24d238f23566428843613491a99b15111663e",
            MessageDigest.getInstance("SHA-256").digest(bytes).toHex(),
        )
        assertThrows(IllegalArgumentException::class.java) {
            DeviceAuthorization.revocationTranscript(account, ByteArray(15), challenge)
        }
    }

    @Test
    fun `each field and device type is bound`() {
        fun changed(value: ByteArray) = value.copyOf().apply { this[0] = (this[0].toInt() xor 1).toByte() }
        fun transcript(a: ByteArray, d: ByteArray, t: DeviceAuthorization.Type, i: ByteArray, k: ByteArray, c: ByteArray) =
            DeviceAuthorization.transcript(a, d, t, i, k, c)
        val web = DeviceAuthorization.Type.WEB
        val original = transcript(account, device, web, identity, auth, challenge)
        val variants = listOf(
            transcript(changed(account), device, web, identity, auth, challenge),
            transcript(account, changed(device), web, identity, auth, challenge),
            transcript(account, device, DeviceAuthorization.Type.PHONE, identity, auth, challenge),
            transcript(account, device, DeviceAuthorization.Type.DESKTOP, identity, auth, challenge),
            transcript(account, device, DeviceAuthorization.Type.BOT, identity, auth, challenge),
            transcript(account, device, web, changed(identity), auth, challenge),
            transcript(account, device, web, identity, changed(auth), challenge),
            transcript(account, device, web, identity, auth, changed(challenge)),
        )
        variants.forEach { assertFalse(original.contentEquals(it)) }
    }

    @Test
    fun `invalid lengths are rejected`() {
        fun transcript(a: ByteArray, d: ByteArray, i: ByteArray, k: ByteArray, c: ByteArray) =
            DeviceAuthorization.transcript(a, d, DeviceAuthorization.Type.WEB, i, k, c)
        assertThrows(IllegalArgumentException::class.java) { transcript(ByteArray(31), device, identity, auth, challenge) }
        assertThrows(IllegalArgumentException::class.java) { transcript(account, ByteArray(15), identity, auth, challenge) }
        assertThrows(IllegalArgumentException::class.java) { transcript(account, device, ByteArray(31), auth, challenge) }
        assertThrows(IllegalArgumentException::class.java) { transcript(account, device, identity, ByteArray(90), challenge) }
        assertThrows(IllegalArgumentException::class.java) { transcript(account, device, identity, auth, ByteArray(31)) }
    }
}
