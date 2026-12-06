package org.maun.messenger.crypto

import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.ECPublicKey as JavaECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.X509EncodedKeySpec
import org.signal.libsignal.protocol.ecc.ECPublicKey

/**
 * Candidate device certificate from an untrusted registry. Arrays are untrusted
 * and may be mutable; [AuthorizedDevice.verify] copies before checking them.
 */
class DeviceCertificate(
    val deviceId: ByteArray,
    val type: DeviceAuthorization.Type,
    val identityKey: ByteArray,
    val authKey: ByteArray,
    val challenge: ByteArray,
    val accountSignature: ByteArray,
    val identitySignature: ByteArray,
    val authSignature: ByteArray,
)

/**
 * A device whose certificate and key-possession proofs match an account key.
 * This does NOT establish registry completeness, freshness, or non-revocation.
 * Those checks are required separately before encryption or sending.
 */
class AuthorizedDevice private constructor(
    val accountId: String,
    val deviceId: String,
    val identityId: String,
) {
    companion object {
        /** The account ID must be obtained from an already trusted contact, not the registry. */
        fun verify(accountId: String, candidate: DeviceCertificate): AuthorizedDevice? {
            if (!accountId.matches(Regex("[0-9a-f]{64}"))) return null
            val id = candidate.deviceId.copyOf()
            val identity = candidate.identityKey.copyOf()
            val auth = candidate.authKey.copyOf()
            val challenge = candidate.challenge.copyOf()
            val accountSignature = candidate.accountSignature.copyOf()
            val identitySignature = candidate.identitySignature.copyOf()
            val authSignature = candidate.authSignature.copyOf()
            return try {
                val account = accountId.hexToBytes()
                val transcript = DeviceAuthorization.transcript(account, id, candidate.type, identity, auth, challenge)
                if (accountSignature.size != 64 || identitySignature.size != 64) return null
                val accountKey = ECPublicKey.fromPublicKeyBytes(account)
                val deviceKey = ECPublicKey.fromPublicKeyBytes(identity)
                if (!accountKey.verifySignature(transcript, accountSignature)) return null
                if (!deviceKey.verifySignature(transcript, identitySignature)) return null
                val loginKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(auth)) as? JavaECPublicKey ?: return null
                val expected = AlgorithmParameters.getInstance("EC").run {
                    init(ECGenParameterSpec("secp256r1"))
                    getParameterSpec(ECParameterSpec::class.java)
                }
                val actual = loginKey.params
                if (actual.curve != expected.curve || actual.generator != expected.generator ||
                    actual.order != expected.order || actual.cofactor != expected.cofactor
                ) return null
                val signature = Signature.getInstance("SHA256withECDSA")
                signature.initVerify(loginKey)
                signature.update(transcript)
                if (!signature.verify(authSignature)) return null
                AuthorizedDevice(accountId, id.toHex(), identity.toHex())
            } catch (_: Exception) {
                null
            }
        }
    }
}

/**
 * Isolates session records by account, device ID, and device identity while
 * retaining the existing database and all its legacy sessions. Prekeys remain
 * local to this installation and use the existing store. Caller must verify
 * current device authorization/revocation before every use.
 */
class DeviceSignalSessions(
    identity: Identity,
    registrationId: Int,
    storage: SignalStorage,
    private val device: AuthorizedDevice,
) {
    private val prefix = "md1:${device.accountId}:${device.deviceId}:${device.identityId}:"
    private val scoped = object : SignalStorage by storage {
        override fun loadSession(peer: String): ByteArray? = storage.loadSession(prefix + peer)
        override fun storeSession(peer: String, record: ByteArray) = storage.storeSession(prefix + peer, record)
        override fun deleteSession(peer: String) = storage.deleteSession(prefix + peer)
    }
    private val sessions = SignalSessions(identity, registrationId, scoped)

    fun hasSession(): Boolean = sessions.hasSession(device.identityId)
    fun startSession(keys: PeerKeys) = sessions.startSession(device.identityId, keys)
    fun encrypt(plaintext: ByteArray): Sealed = sessions.encrypt(device.identityId, plaintext)
    fun decrypt(kind: Int, body: ByteArray): ByteArray = sessions.decrypt(device.identityId, kind, body)
    fun endSession() = sessions.endSession(device.identityId)
}
