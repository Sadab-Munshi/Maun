package org.maun.messenger.network

import java.util.Base64
import java.util.Locale
import org.json.JSONObject
import org.maun.messenger.crypto.AuthorizedDevice
import org.maun.messenger.crypto.DeviceAuthorization
import org.maun.messenger.crypto.DeviceCertificate

/**
 * Experimental enrollment operations on the existing authenticated account
 * connection. Not connected to a UI or device discovery. The account owner
 * must approve and sign the certificate; a challenge alone grants no access.
 */
class DeviceEnrollmentApi(private val link: RelayLink) {
    suspend fun challenge(): ByteArray {
        val answer = link.request(JSONObject().put("t", "md_challenge"))
        if (answer.optString("t") != "md_challenge") throw RelayException("Could not start device enrollment")
        val nonce = try {
            Base64.getDecoder().decode(answer.optString("nonce"))
        } catch (_: IllegalArgumentException) {
            throw RelayException("Invalid device enrollment challenge")
        }
        if (nonce.size != DeviceAuthorization.CHALLENGE_BYTES) throw RelayException("Invalid device enrollment challenge")
        return nonce
    }

    /** Submit an account signature over the revocation transcript and a fresh challenge. */
    suspend fun revoke(deviceId: ByteArray, challenge: ByteArray, accountSignature: ByteArray) {
        require(deviceId.size == DeviceAuthorization.DEVICE_ID_BYTES)
        require(challenge.size == DeviceAuthorization.CHALLENGE_BYTES)
        require(accountSignature.size == 64)
        val encoder = Base64.getEncoder()
        val answer = link.request(JSONObject().put("t", "md_revoke")
            .put("deviceId", encoder.encodeToString(deviceId))
            .put("nonce", encoder.encodeToString(challenge))
            .put("accountSig", encoder.encodeToString(accountSignature)))
        if (answer.optString("t") != "md_revoked") throw RelayException("Device revocation was not accepted")
    }

    /** A candidate must have been signed by the already trusted account key. */
    suspend fun enroll(accountId: String, certificate: DeviceCertificate) {
        val entry = DeviceCertificate(
            certificate.deviceId.copyOf(), certificate.type, certificate.identityKey.copyOf(), certificate.authKey.copyOf(),
            certificate.challenge.copyOf(), certificate.accountSignature.copyOf(), certificate.identitySignature.copyOf(),
            certificate.authSignature.copyOf(),
        )
        if (AuthorizedDevice.verify(accountId, entry) == null) throw RelayException("Invalid device authorization")
        val encoder = Base64.getEncoder()
        val frame = JSONObject()
            .put("t", "md_enroll")
            .put("nonce", encoder.encodeToString(entry.challenge))
            .put("deviceId", encoder.encodeToString(entry.deviceId))
            .put("deviceType", entry.type.name.lowercase(Locale.ROOT))
            .put("identityKey", encoder.encodeToString(entry.identityKey))
            .put("authKey", encoder.encodeToString(entry.authKey))
            .put("accountSig", encoder.encodeToString(entry.accountSignature))
            .put("identitySig", encoder.encodeToString(entry.identitySignature))
            .put("authSig", encoder.encodeToString(entry.authSignature))
        val answer = link.request(frame)
        if (answer.optString("t") != "md_enrolled") throw RelayException("Device enrollment was not accepted")
    }
}
