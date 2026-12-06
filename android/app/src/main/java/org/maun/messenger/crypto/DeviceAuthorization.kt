package org.maun.messenger.crypto

/**
 * Experimental Phase 1 authorization transcript, matching the relay's
 * device-authorization.ts. Not an enrollment protocol: callers must verify
 * signatures and proof of possession and consume a fresh single-use challenge.
 * No existing account or wire behavior uses this yet.
 */
object DeviceAuthorization {
    const val ACCOUNT_KEY_BYTES = 32
    const val DEVICE_ID_BYTES = 16
    const val DEVICE_IDENTITY_BYTES = 32
    const val DEVICE_AUTH_KEY_BYTES = 91
    const val CHALLENGE_BYTES = 32

    enum class Type(val code: Byte) {
        PHONE(1), WEB(2), DESKTOP(3), BOT(4),
    }

    private val LABEL = "maun:device-authorize:v1\n".toByteArray(Charsets.US_ASCII)
    private val REVOKE_LABEL = "maun:device-revoke:v1\n".toByteArray(Charsets.US_ASCII)
    private val LOGIN_LABEL = "maun:device-login:v1\n".toByteArray(Charsets.US_ASCII)

    /** The socket must issue and consume a fresh nonce for each login. */
    fun loginTranscript(accountKey: ByteArray, deviceId: ByteArray, nonce: ByteArray): ByteArray {
        require(accountKey.size == ACCOUNT_KEY_BYTES)
        require(deviceId.size == DEVICE_ID_BYTES)
        require(nonce.size == CHALLENGE_BYTES)
        return LOGIN_LABEL + accountKey + deviceId + nonce
    }

    /** Experimental account-signed revocation using a single-use challenge. */
    fun revocationTranscript(accountKey: ByteArray, deviceId: ByteArray, challenge: ByteArray): ByteArray {
        require(accountKey.size == ACCOUNT_KEY_BYTES)
        require(deviceId.size == DEVICE_ID_BYTES)
        require(challenge.size == CHALLENGE_BYTES)
        return REVOKE_LABEL + accountKey + deviceId + challenge
    }

    /** Canonical bytes for an account signature. Sizes alone do not validate keys. */
    fun transcript(
        accountKey: ByteArray,
        deviceId: ByteArray,
        type: Type,
        identityKey: ByteArray,
        authKey: ByteArray,
        challenge: ByteArray,
    ): ByteArray {
        require(accountKey.size == ACCOUNT_KEY_BYTES)
        require(deviceId.size == DEVICE_ID_BYTES)
        require(identityKey.size == DEVICE_IDENTITY_BYTES)
        require(authKey.size == DEVICE_AUTH_KEY_BYTES)
        require(challenge.size == CHALLENGE_BYTES)
        return LABEL + accountKey + deviceId + byteArrayOf(type.code) + identityKey + authKey + challenge
    }
}
