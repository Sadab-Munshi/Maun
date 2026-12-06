package org.maun.messenger.network

import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maun.messenger.crypto.DeviceAuthorization
import org.maun.messenger.crypto.Identity
import org.maun.messenger.crypto.SoftwareDeviceSigner

class DeviceDiscoveryApiTest {
    @Test
    fun `discovery verifies certificates and revocation proofs and rejects partial or forged lists`() {
        val account = Identity.generate()
        val device = Identity.generate()
        val key = SoftwareDeviceSigner().apply { create(ByteArray(32)) }
        val id = ByteArray(16) { 4 }
        val nonce = ByteArray(32) { 5 }
        val enc = Base64.getEncoder()
        fun b(bytes: ByteArray) = enc.encodeToString(bytes)
        val transcript = DeviceAuthorization.transcript(account.publicKey, id, DeviceAuthorization.Type.PHONE, device.publicKey, key.publicKeySpki(), nonce)
        val record = JSONObject().put("deviceId", b(id)).put("deviceType", "phone")
            .put("identityKey", b(device.publicKey)).put("authKey", b(key.publicKeySpki()))
            .put("nonce", b(nonce)).put("accountSig", b(account.sign(transcript)))
            .put("identitySig", b(device.sign(transcript))).put("authSig", b(key.sign(transcript)))
            .put("revocation", JSONObject.NULL)
        fun response(vararg records: JSONObject) = JSONObject().put("t", "md_devices").put("of", account.id)
            .put("devices", JSONArray().apply { records.forEach { put(it) } })
        val first = DeviceDiscoveryApi.parse(account.id, response(record))
        assertEquals(device.id, first.single().device.identityId)
        assertFalse(first.single().revoked)
        assertThrows(RelayException::class.java) { DeviceDiscoveryApi.parse(account.id, response(record, record)) }
        assertThrows(RelayException::class.java) { DeviceDiscoveryApi.parse(Identity.generate().id, response(record)) }
        val revokeNonce = ByteArray(32) { 6 }
        val revoke = DeviceAuthorization.revocationTranscript(account.publicKey, id, revokeNonce)
        record.put("revocation", JSONObject().put("nonce", b(revokeNonce)).put("accountSig", b(account.sign(revoke))))
        assertTrue(DeviceDiscoveryApi.parse(account.id, response(record)).single().revoked)
        record.getJSONObject("revocation").put("accountSig", b(ByteArray(64)))
        assertThrows(RelayException::class.java) { DeviceDiscoveryApi.parse(account.id, response(record)) }
        record.put("revocation", JSONObject.NULL).put("identitySig", b(ByteArray(64)))
        assertThrows(RelayException::class.java) { DeviceDiscoveryApi.parse(account.id, response(record)) }
    }
}
