package org.maun.messenger.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maun.messenger.support.FakeDb

class AuthorizedDeviceTest {
    private class Device(val account: Identity, val deviceIdentity: Identity = Identity.generate(), val number: Byte = 1) {
        val db = FakeDb()
        val registration = SignalSessions.newRegistrationId()
        private val loginKey = SoftwareDeviceSigner().apply { create(ByteArray(32)) }
        val deviceId = ByteArray(16) { number }
        val challenge = ByteArray(32) { 7 }

        fun certificate(): DeviceCertificate {
            val auth = loginKey.publicKeySpki()
            val transcript = DeviceAuthorization.transcript(
                account.publicKey, deviceId, DeviceAuthorization.Type.PHONE, deviceIdentity.publicKey, auth, challenge,
            )
            return DeviceCertificate(
                deviceId.copyOf(), DeviceAuthorization.Type.PHONE, deviceIdentity.publicKey.copyOf(), auth,
                challenge.copyOf(), account.sign(transcript), deviceIdentity.sign(transcript), loginKey.sign(transcript),
            )
        }

        fun bundle(): PeerKeys {
            val sessions = SignalSessions(deviceIdentity, registration, db)
            val (keys, _) = db.inTransaction { sessions.publishedKeys(1_000) }
            val otk = db.inTransaction { sessions.newOneTimeKeys(1) }.single()
            return PeerKeys(keys.registrationId, keys.signedPreKey, keys.kyberPreKey, otk)
        }
    }

    @Test
    fun `certificate requires account and both device proofs`() {
        val account = Identity.generate()
        val device = Device(account)
        val good = device.certificate()
        val verified = AuthorizedDevice.verify(account.id, good)
        assertNotNull(verified)
        assertEquals(account.id, verified!!.accountId)
        assertEquals(device.deviceIdentity.id, verified.identityId)
        assertNull(AuthorizedDevice.verify(Identity.generate().id, good))
        val changed = good.accountSignature.copyOf().apply { this[0] = (this[0].toInt() xor 1).toByte() }
        assertNull(AuthorizedDevice.verify(account.id, DeviceCertificate(
            good.deviceId, good.type, good.identityKey, good.authKey, good.challenge,
            changed, good.identitySignature, good.authSignature,
        )))
        assertNull(AuthorizedDevice.verify(account.id, DeviceCertificate(
            good.deviceId, good.type, good.identityKey, good.authKey, good.challenge,
            good.accountSignature, ByteArray(64), good.authSignature,
        )))
        assertNull(AuthorizedDevice.verify(account.id, DeviceCertificate(
            good.deviceId, good.type, good.identityKey, good.authKey, good.challenge,
            good.accountSignature, good.identitySignature, ByteArray(64),
        )))
        assertNull(AuthorizedDevice.verify("bad", good))
    }

    @Test
    fun `same identity under distinct device ids still uses distinct session records`() {
        val alice = Identity.generate()
        val aliceDb = FakeDb()
        val registration = SignalSessions.newRegistrationId()
        val account = Identity.generate()
        val identity = Identity.generate()
        val one = Device(account, identity, 1)
        val two = Device(account, identity, 2)
        val first = DeviceSignalSessions(alice, registration, aliceDb, AuthorizedDevice.verify(account.id, one.certificate())!!)
        val second = DeviceSignalSessions(alice, registration, aliceDb, AuthorizedDevice.verify(account.id, two.certificate())!!)
        aliceDb.inTransaction { first.startSession(one.bundle()) }
        assertTrue(aliceDb.inTransaction { first.hasSession() })
        assertFalse(aliceDb.inTransaction { second.hasSession() })
        aliceDb.inTransaction { second.startSession(two.bundle()) }
        aliceDb.inTransaction { first.endSession() }
        assertTrue(aliceDb.inTransaction { second.hasSession() })
    }

    @Test
    fun `separate authorized devices use separate signal sessions without disturbing legacy sessions`() {
        val alice = Identity.generate()
        val aliceDb = FakeDb()
        val aliceReg = SignalSessions.newRegistrationId()
        val bobAccount = Identity.generate()
        val phone = Device(bobAccount, number = 1)
        val companion = Device(bobAccount, number = 2)
        val phoneVerified = AuthorizedDevice.verify(bobAccount.id, phone.certificate())!!
        val companionVerified = AuthorizedDevice.verify(bobAccount.id, companion.certificate())!!
        val phoneSession = DeviceSignalSessions(alice, aliceReg, aliceDb, phoneVerified)
        val companionSession = DeviceSignalSessions(alice, aliceReg, aliceDb, companionVerified)
        val legacy = SignalSessions(alice, aliceReg, aliceDb)

        aliceDb.inTransaction { phoneSession.startSession(phone.bundle()) }
        assertTrue(aliceDb.inTransaction { phoneSession.hasSession() })
        assertFalse(aliceDb.inTransaction { companionSession.hasSession() })
        assertFalse(aliceDb.inTransaction { legacy.hasSession(phone.deviceIdentity.id) })
        aliceDb.inTransaction { companionSession.startSession(companion.bundle()) }
        val first = aliceDb.inTransaction { phoneSession.encrypt("phone".toByteArray()) }
        val second = aliceDb.inTransaction { companionSession.encrypt("companion".toByteArray()) }
        val phonePlain = phone.db.inTransaction { SignalSessions(phone.deviceIdentity, phone.registration, phone.db).decrypt(alice.id, first.kind, first.body) }
        val companionPlain = companion.db.inTransaction { SignalSessions(companion.deviceIdentity, companion.registration, companion.db).decrypt(alice.id, second.kind, second.body) }
        assertEquals("phone", String(phonePlain))
        assertEquals("companion", String(companionPlain))
        aliceDb.inTransaction { phoneSession.endSession() }
        assertFalse(aliceDb.inTransaction { phoneSession.hasSession() })
        assertTrue(aliceDb.inTransaction { companionSession.hasSession() })
    }
}
