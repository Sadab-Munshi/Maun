package org.maun.messenger

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.maun.messenger.crypto.AuthorizedDevice
import org.maun.messenger.crypto.PeerKeys
import org.maun.messenger.data.DeviceOutboxEntity
import org.maun.messenger.network.DeviceDiscoveryApi
import org.maun.messenger.network.DeviceMailboxApi
import org.maun.messenger.network.RelayException

/**
 * Experimental orchestration for a single enrolled sender. It is not connected
 * to ChatEngine. Certificates and revocation proofs are checked by discovery,
 * but a relay can omit devices or hide revocation; this cannot prove freshness.
 * Use one coordinator per sender and persist logical messages before calling it.
 */
class DeviceFanoutCoordinator(
    private val selfAccount: String,
    private val senderDevice: String,
    private val outbox: DeviceFanoutOutbox,
    private val discover: suspend (String) -> List<DeviceDiscoveryApi.Entry>,
    private val fetchKeys: suspend (AuthorizedDevice) -> PeerKeys,
    private val mailbox: DeviceMailboxApi,
) {
    private val lock = Mutex()
    data class DeviceRef(val accountId: String, val deviceId: String)
    data class DrainResult(val sent: Int, val held: Map<DeviceRef, String>)

    /** Selects recipient devices and this sender's other active devices, then encrypts atomically. */
    suspend fun prepare(messageId: String, recipient: String, payload: ByteArray): List<DeviceOutboxEntity> = lock.withLock {
        val content = DeviceEnvelope.encode(messageId, selfAccount, recipient, payload.copyOf())
        val own = discover(selfAccount)
        val theirs = discover(recipient)
        require(own.all { it.device.accountId == selfAccount } && theirs.all { it.device.accountId == recipient })
        val sender = own.singleOrNull { it.device.deviceId == senderDevice && !it.revoked }
        require(sender != null && sender.device.identityId == outbox.localIdentityId) { "sender is not an active enrolled device" }
        val selected = MultiDeviceFanout.targets(
            selfAccount, senderDevice, own.map { MultiDeviceFanout.Device(it.device.deviceId, !it.revoked) },
            recipient, theirs.map { MultiDeviceFanout.Device(it.device.deviceId, !it.revoked) },
        )
        val certificates = (own + theirs).associateBy { DeviceRef(it.device.accountId, it.device.deviceId) }
        // A prepared message is never re-encrypted or made to consume new prekeys.
        val alreadyPrepared = withContext(Dispatchers.IO) { outbox.forMessage(messageId).isNotEmpty() }
        val targets = selected.map { target ->
            val device = requireNotNull(certificates[DeviceRef(target.accountId, target.deviceId)]).device
            val hasSession = if (alreadyPrepared) true else withContext(Dispatchers.IO) { outbox.hasSession(device) }
            DeviceFanoutOutbox.Target(device, if (hasSession) null else fetchKeys(device))
        }
        withContext(Dispatchers.IO) { outbox.prepare(messageId, content, targets) }
    }

    /**
     * Send saved ciphertexts in insertion order. A failed destination is held
     * for this pass so later ratchet messages cannot pass it; others may proceed.
     * Revoked, missing, changed or unavailable device records remain pending.
     */
    suspend fun drain(): DrainResult = lock.withLock {
        val pending = withContext(Dispatchers.IO) { outbox.pending() }
        val lists = mutableMapOf<String, List<DeviceDiscoveryApi.Entry>?>()
        val held = linkedMapOf<DeviceRef, String>()
        var sent = 0
        for (entry in pending) {
            val ref = DeviceRef(entry.accountId, entry.deviceId)
            if (ref in held) continue
            if (!lists.containsKey(entry.accountId)) {
                lists[entry.accountId] = try { discover(entry.accountId) } catch (_: RelayException) { null }
            }
            val list = lists[entry.accountId]
            val current = list?.singleOrNull {
                it.device.accountId == entry.accountId && it.device.deviceId == entry.deviceId && !it.revoked &&
                    it.device.identityId == entry.identityId
            }
            if (current == null) {
                held[ref] = if (list == null) "device list unavailable" else "device unavailable or changed"
                continue
            }
            try {
                if (outbox.deliver(entry, current.device, mailbox)) sent++
            } catch (_: RelayException) {
                held[ref] = "relay did not accept ciphertext"
            }
        }
        DrainResult(sent, held)
    }
}
