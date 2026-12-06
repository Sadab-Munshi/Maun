package org.maun.messenger

import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.maun.messenger.crypto.DeviceSignalSessions
import org.maun.messenger.crypto.DuplicateMessageError
import org.maun.messenger.crypto.Identity
import org.maun.messenger.crypto.SignalStorage
import org.maun.messenger.crypto.toHex
import org.maun.messenger.data.MetaDao
import org.maun.messenger.data.MetaEntry
import org.maun.messenger.data.Transactor
import org.maun.messenger.network.DeviceDiscoveryApi
import org.maun.messenger.network.DeviceMailboxApi
import org.maun.messenger.network.RelayException

/**
 * Experimental receive path; not connected to ChatEngine or UI. Discovery
 * signatures do not prove completeness, freshness or non-revocation against
 * a malicious relay. [save] must persist the payload using this same database
 * transaction; it must not perform network operations or external side effects.
 * Exactly one processor may consume this device mailbox, whose poll operation
 * must always return its oldest unacknowledged item. Receipts and Signal state
 * must live in the same database and transaction as the saved payload.
 */
class DeviceInboxProcessor(
    private val accountId: String,
    private val deviceId: String,
    private val identity: Identity,
    private val registrationId: Int,
    private val storage: SignalStorage,
    private val tx: Transactor,
    private val receipts: MetaDao,
    private val mailbox: DeviceMailboxApi,
    private val discover: suspend (String) -> List<DeviceDiscoveryApi.Entry>,
    private val save: (DeviceEnvelope.Content) -> Unit,
) {
    private val lock = Mutex()

    /** Poll one delivery; ACK only after decrypt, validation and durable save commit. */
    suspend fun receiveOne(): Boolean = lock.withLock {
        val delivery = mailbox.poll() ?: return@withLock false
        if (delivery.senderAccount == accountId && delivery.senderDevice == deviceId) {
            throw RelayException("Device message came from this device")
        }
        val sender = discover(delivery.senderAccount).singleOrNull {
            !it.revoked && it.device.accountId == delivery.senderAccount && it.device.deviceId == delivery.senderDevice
        }?.device ?: throw RelayException("Sender device is not authorized")
        // The relay returns a single FIFO head. Keep exactly the latest committed
        // receipt per local device, including the token and exact ciphertext.
        // One processor must exclusively own this mailbox and transaction scope.
        val receiptKey = "md-inbox-v1:$accountId:$deviceId:${identity.id}"
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("maun:device-delivery-receipt:v1\n".toByteArray(Charsets.US_ASCII))
        digest.update("${delivery.sequence}:${delivery.token}:${delivery.senderAccount}:${delivery.senderDevice}:${sender.identityId}:${delivery.kind}:".toByteArray(Charsets.US_ASCII))
        val receipt = digest.digest(delivery.body).toHex()
        try {
            withContext(Dispatchers.IO) {
                tx.inTransaction {
                    if (receipts.getInTransaction(receiptKey) == receipt) return@inTransaction
                    val session = DeviceSignalSessions(identity, registrationId, storage, sender)
                    val content = DeviceEnvelope.decode(session.decrypt(delivery.kind, delivery.body))
                        ?: throw RelayException("Invalid encrypted device envelope")
                    if (content.sender != delivery.senderAccount ||
                        (content.sender != accountId && content.recipient != accountId)) {
                        throw RelayException("Device envelope does not match its conversation")
                    }
                    save(content)
                    receipts.putInTransaction(MetaEntry(receiptKey, receipt))
                }
            }
        } catch (_: DuplicateMessageError) {
            // An unrecognized duplicate has no durable exact-delivery receipt.
            throw RelayException("Duplicate device message requires reconciliation")
        }
        mailbox.acknowledge(delivery)
        true
    }
}
