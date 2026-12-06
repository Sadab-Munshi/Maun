package org.maun.messenger.network

import java.util.Base64
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.maun.messenger.crypto.AuthorizedDevice
import org.maun.messenger.crypto.DeviceAuthorization
import org.maun.messenger.crypto.DeviceCertificate
import org.maun.messenger.crypto.Identity
import org.maun.messenger.crypto.SignalSessions
import org.maun.messenger.crypto.SoftwareDeviceSigner
import org.maun.messenger.support.FakeDb

class DevicePrekeyApiTest {
    @Test
    fun `prekey replies must match the device and its signature`() {
        val account = Identity.generate()
        val identity = Identity.generate()
        val signer = SoftwareDeviceSigner().apply { create(ByteArray(32)) }
        val id = ByteArray(16) { 9 }
        val nonce = ByteArray(32)
        val transcript = DeviceAuthorization.transcript(account.publicKey, id, DeviceAuthorization.Type.PHONE, identity.publicKey, signer.publicKeySpki(), nonce)
        val device = AuthorizedDevice.verify(account.id, DeviceCertificate(id, DeviceAuthorization.Type.PHONE, identity.publicKey,
            signer.publicKeySpki(), nonce, account.sign(transcript), identity.sign(transcript), signer.sign(transcript)))!!
        val db = FakeDb()
        val sessions = SignalSessions(identity, SignalSessions.newRegistrationId(), db)
        val keys = db.inTransaction { sessions.publishedKeys(1_000).first }
        val b = Base64.getEncoder()
        val spk = JSONObject().put("id", keys.signedPreKey.id).put("key", b.encodeToString(keys.signedPreKey.key)).put("sig", b.encodeToString(keys.signedPreKey.signature))
        val kpk = JSONObject().put("id", keys.kyberPreKey.id).put("key", b.encodeToString(keys.kyberPreKey.key)).put("sig", b.encodeToString(keys.kyberPreKey.signature))
        val reply = JSONObject().put("t", "md_keys").put("of", account.id).put("deviceId", device.deviceId)
            .put("regId", keys.registrationId).put("spk", spk).put("kpk", kpk).put("otk", JSONObject.NULL)
        assertEquals(keys.registrationId, DevicePrekeyApi.parse(device, reply).registrationId)
        reply.put("deviceId", "0".repeat(32))
        assertThrows(RelayException::class.java) { DevicePrekeyApi.parse(device, reply) }
        reply.put("deviceId", device.deviceId)
        spk.put("sig", b.encodeToString(ByteArray(64)))
        assertThrows(RelayException::class.java) { DevicePrekeyApi.parse(device, reply) }
    }
}
