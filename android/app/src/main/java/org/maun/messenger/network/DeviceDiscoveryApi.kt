package org.maun.messenger.network

import java.util.Base64
import org.json.JSONObject
import org.maun.messenger.MultiDeviceFanout
import org.maun.messenger.crypto.AuthorizedDevice
import org.maun.messenger.crypto.DeviceAuthorization
import org.maun.messenger.crypto.DeviceCertificate
import org.maun.messenger.crypto.hexToBytes
import org.signal.libsignal.protocol.ecc.ECPublicKey

/** Experimental discovery. Signatures do not establish list completeness or freshness. */
class DeviceDiscoveryApi(private val link: RelayLink) {
    data class Entry(val device: AuthorizedDevice, val revoked: Boolean)

    suspend fun list(accountId: String): List<Entry> {
        require(accountId.matches(Regex("[0-9a-f]{64}")))
        val reply = link.request(JSONObject().put("t", "md_devices").put("of", accountId))
        return parse(accountId, reply)
    }

    companion object {
        /** Reject the entire answer on any malformed or forged record, never a partial list. */
        internal fun parse(accountId: String, reply: JSONObject): List<Entry> {
            try {
                require(accountId.matches(Regex("[0-9a-f]{64}")))
                require(reply.get("t") == "md_devices" && reply.get("of") == accountId)
                val records = reply.getJSONArray("devices")
                require(records.length() <= MultiDeviceFanout.MAX_DEVICES_PER_ACCOUNT)
                val seen = HashSet<String>()
                return (0 until records.length()).map { index ->
                    val record = records.getJSONObject(index)
                    fun field(name: String, size: Int): ByteArray {
                        val encoded = record.get(name) as? String ?: error("bad field")
                        require(encoded.length <= ((size + 2) / 3) * 4)
                        return Base64.getDecoder().decode(encoded).also { require(it.size == size) }
                    }
                    val type = when (record.get("deviceType")) {
                        "phone" -> DeviceAuthorization.Type.PHONE
                        "web" -> DeviceAuthorization.Type.WEB
                        "desktop" -> DeviceAuthorization.Type.DESKTOP
                        "bot" -> DeviceAuthorization.Type.BOT
                        else -> error("bad device type")
                    }
                    val authSig = record.get("authSig") as? String ?: error("bad signature")
                    require(authSig.length <= 96)
                    val certificate = DeviceCertificate(
                        field("deviceId", 16), type, field("identityKey", 32), field("authKey", 91),
                        field("nonce", 32), field("accountSig", 64), field("identitySig", 64),
                        Base64.getDecoder().decode(authSig).also { require(it.size in 8..72) },
                    )
                    val device = AuthorizedDevice.verify(accountId, certificate) ?: error("invalid certificate")
                    require(seen.add(device.deviceId))
                    require(record.has("revocation"))
                    val revoked = if (record.isNull("revocation")) {
                        false
                    } else {
                        val revocation = record.getJSONObject("revocation")
                        fun proof(name: String, size: Int): ByteArray {
                            val encoded = revocation.get(name) as? String ?: error("bad proof")
                            require(encoded.length <= ((size + 2) / 3) * 4)
                            return Base64.getDecoder().decode(encoded).also { require(it.size == size) }
                        }
                        val nonce = proof("nonce", 32)
                        val signature = proof("accountSig", 64)
                        val transcript = DeviceAuthorization.revocationTranscript(accountId.hexToBytes(), certificate.deviceId, nonce)
                        require(ECPublicKey.fromPublicKeyBytes(accountId.hexToBytes()).verifySignature(transcript, signature))
                        true
                    }
                    Entry(device, revoked)
                }
            } catch (error: Exception) {
                throw RelayException("Invalid device discovery response", error)
            }
        }
    }
}
