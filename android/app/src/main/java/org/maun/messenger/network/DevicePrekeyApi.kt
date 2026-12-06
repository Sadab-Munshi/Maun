package org.maun.messenger.network

import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.maun.messenger.crypto.AuthorizedDevice
import org.maun.messenger.crypto.PeerKeys
import org.maun.messenger.crypto.PublicPreKey
import org.maun.messenger.crypto.PublishedKeys
import org.maun.messenger.crypto.SignedPublicKey
import org.maun.messenger.crypto.hexToBytes
import org.signal.libsignal.protocol.ecc.ECPublicKey

/** Experimental device-scoped prekey transport, not connected to messaging. */
class DevicePrekeyApi(private val link: RelayLink) {
    private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)
    private fun wire(key: SignedPublicKey) = JSONObject().put("id", key.id).put("key", encode(key.key)).put("sig", encode(key.signature))

    /** The relay binds this publication to the authenticated companion, not a caller-supplied ID. */
    suspend fun publish(keys: PublishedKeys) {
        val frame = JSONObject().put("t", "md_put_keys").put("regId", keys.registrationId)
            .put("spk", wire(keys.signedPreKey)).put("kpk", wire(keys.kyberPreKey))
        if (link.request(frame).optString("t") != "md_keys_saved") throw RelayException("Device prekeys were not accepted")
    }

    /** Private one-time keys must already be stored durably before calling this. */
    suspend fun publishOneTime(keys: List<PublicPreKey>) {
        require(keys.size in 1..50)
        val list = JSONArray().apply { keys.forEach { put(JSONObject().put("id", it.id).put("key", encode(it.key))) } }
        if (link.request(JSONObject().put("t", "md_put_otks").put("keys", list)).optString("t") != "md_keys_saved") {
            throw RelayException("Device one-time keys were not accepted")
        }
    }

    /** Caller must separately establish current authorization and non-revocation of [device]. */
    suspend fun fetch(device: AuthorizedDevice): PeerKeys {
        val reply = link.request(JSONObject().put("t", "md_get_keys").put("of", device.accountId).put("deviceId", device.deviceId))
        return parse(device, reply)
    }

    companion object {
        internal fun parse(device: AuthorizedDevice, reply: JSONObject): PeerKeys {
            try {
                require(reply.get("t") == "md_keys" && reply.get("of") == device.accountId && reply.get("deviceId") == device.deviceId)
                fun number(obj: JSONObject, name: String, max: Int): Int {
                    val value = obj.get(name)
                    require(value is Int && value in 1..max)
                    return value
                }
                fun bytes(obj: JSONObject, name: String, size: Int): ByteArray {
                    val encoded = obj.get(name) as? String ?: error("bad key")
                    require(encoded.length <= ((size + 2) / 3) * 4)
                    return Base64.getDecoder().decode(encoded).also { require(it.size == size) }
                }
                fun signed(name: String, size: Int): SignedPublicKey {
                    val obj = reply.getJSONObject(name)
                    return SignedPublicKey(number(obj, "id", 0xffffff), bytes(obj, "key", size), bytes(obj, "sig", 64))
                }
                val spk = signed("spk", 33)
                val kpk = signed("kpk", 1569)
                val identity = ECPublicKey.fromPublicKeyBytes(device.identityId.hexToBytes())
                require(identity.verifySignature(spk.key, spk.signature) && identity.verifySignature(kpk.key, kpk.signature))
                require(reply.has("otk"))
                val otk = if (reply.isNull("otk")) null else reply.getJSONObject("otk").let {
                    PublicPreKey(number(it, "id", 0xffffff), bytes(it, "key", 33))
                }
                return PeerKeys(number(reply, "regId", 0x3fff), spk, kpk, otk)
            } catch (error: Exception) {
                throw RelayException("Invalid device prekey response", error)
            }
        }
    }
}
