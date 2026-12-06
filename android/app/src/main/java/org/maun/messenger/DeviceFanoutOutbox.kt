package org.maun.messenger

import java.security.MessageDigest
import org.maun.messenger.crypto.AuthorizedDevice
import org.maun.messenger.crypto.DeviceSignalSessions
import org.maun.messenger.crypto.Identity
import org.maun.messenger.crypto.PeerKeys
import org.maun.messenger.crypto.SignalStorage
import org.maun.messenger.crypto.toHex
import org.maun.messenger.data.DeviceOutboxDao
import org.maun.messenger.data.DeviceOutboxEntity
import org.maun.messenger.data.MetaDao
import org.maun.messenger.data.MetaEntry
import org.maun.messenger.data.Transactor
import org.maun.messenger.network.DeviceMailboxApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Experimental transactional fan-out. This is not connected to the chat engine.
 * The caller must verify current device authorization, revocation and list
 * freshness before preparation and again before delivering each queued row.
 */
class DeviceFanoutOutbox(
    private val tx: Transactor,
    private val outbox: DeviceOutboxDao,
    private val meta: MetaDao,
    private val identity: Identity,
    private val registrationId: Int,
    private val storage: SignalStorage,
) {
    class Target(val device: AuthorizedDevice, val keys: PeerKeys?)

    val localIdentityId: String get() = identity.id

    fun hasSession(device: AuthorizedDevice): Boolean = tx.inTransaction {
        DeviceSignalSessions(identity, registrationId, storage, device).hasSession()
    }

    fun forMessage(messageId: String): List<DeviceOutboxEntity> = tx.inTransaction { outbox.forMessage(messageId) }

    /**
     * Persist all ciphertexts atomically with the ratchets that produced them.
     * A retry with the same ID must use the same payload and exact target set.
     * Prekeys are required for a target only if it has no existing session.
     * Callers must never reuse a message ID, including after completed cleanup.
     */
    fun prepare(messageId: String, payload: ByteArray, targets: List<Target>): List<DeviceOutboxEntity> {
        require(messageId.matches(Regex("[0-9a-f]{32}")))
        require(payload.isNotEmpty() && payload.size <= MAX_PAYLOAD_BYTES)
        require(targets.isNotEmpty() && targets.size <= MAX_TARGETS)
        val content = payload.copyOf()
        val ordered = targets.sortedWith(compareBy({ it.device.accountId }, { it.device.deviceId }))
        require(ordered.map { it.device.accountId to it.device.deviceId }.toSet().size == ordered.size)
        val digest = hash(content)
        val targetDigest = hash(ordered.joinToString("\n") { "${it.device.accountId}:${it.device.deviceId}:${it.device.identityId}" }.toByteArray(Charsets.US_ASCII))
        return tx.inTransaction {
            validateOrdering()
            val existing = outbox.forMessage(messageId)
            if (existing.isNotEmpty()) {
                require(existing.size == ordered.size && existing.all { it.payloadHash == digest && it.targetsHash == targetDigest }) {
                    "message id already used with different content or targets"
                }
                return@inTransaction existing
            }
            check(meta.getInTransaction(orderKey(messageId)) == null) { "orphaned outbox ordering metadata" }
            val counter = meta.getInTransaction(ORDER_COUNTER)
            val last = if (counter == null) 0L else requireNotNull(counter.toLongOrNull()) { "invalid outbox order counter" }
            check(last >= 0 && last < Long.MAX_VALUE) { "outbox order counter exhausted" }
            val next = last + 1
            meta.putInTransaction(MetaEntry(ORDER_COUNTER, next.toString()))
            meta.putInTransaction(MetaEntry(orderKey(messageId), next.toString()))
            for (target in ordered) {
                val device = target.device
                val session = DeviceSignalSessions(identity, registrationId, storage, device)
                if (!session.hasSession()) session.startSession(requireNotNull(target.keys) { "missing device prekeys" })
                val sealed = session.encrypt(content)
                require(sealed.body.size <= MAX_CIPHERTEXT_BYTES) { "encrypted message too large" }
                outbox.insert(DeviceOutboxEntity(messageId, device.accountId, device.deviceId, device.identityId, digest, targetDigest, sealed.kind, sealed.body, false))
            }
            outbox.forMessage(messageId)
        }
    }

    /** Retain sent rows until every destination succeeds, so retries cannot re-encrypt. */
    fun markSent(entry: DeviceOutboxEntity): Boolean = tx.inTransaction {
        outbox.markSent(entry.messageId, entry.accountId, entry.deviceId, entry.identityId) == 1
    }

    /** Caller must supply the currently authorized, non-revoked target at send time. */
    suspend fun deliver(entry: DeviceOutboxEntity, current: AuthorizedDevice, mailbox: DeviceMailboxApi): Boolean {
        require(current.accountId == entry.accountId && current.deviceId == entry.deviceId && current.identityId == entry.identityId)
        mailbox.send(entry.accountId, entry.deviceId, entry.messageId, entry.kind, entry.cipher)
        return withContext(Dispatchers.IO) { markSent(entry) }
    }

    fun pending(): List<DeviceOutboxEntity> = tx.inTransaction {
        val orders = validateOrdering()
        outbox.pending().sortedWith(compareBy({ orders.getValue(it.messageId) }, { it.accountId }, { it.deviceId }))
    }

    /** Fail closed if rows from the earlier rowid-only experiment survive upgrade. */
    private fun validateOrdering(): Map<String, Long> {
        check(outbox.unorderedCount() == 0) { "old experimental outbox rows need ordering reconciliation" }
        val rows = outbox.all()
        val counter = meta.getInTransaction(ORDER_COUNTER)?.toLongOrNull()
        val orders = mutableMapOf<String, Long>()
        for (row in rows) {
            val order = meta.getInTransaction(orderKey(row.messageId))?.toLongOrNull()
            check(counter != null && order != null && order > 0 && order <= counter) { "invalid outbox ordering metadata" }
            orders[row.messageId] = order
        }
        check(orders.values.toSet().size == orders.size) { "duplicate outbox ordering metadata" }
        return orders
    }

    fun deleteCompleted(messageId: String): Int = tx.inTransaction {
        val deleted = outbox.deleteCompleted(messageId)
        if (deleted > 0) outbox.deleteOrder(messageId)
        deleted
    }

    private fun orderKey(messageId: String) = "md-outbox-order:v1:$messageId"

    private fun hash(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    companion object {
        private const val ORDER_COUNTER = "md-outbox-order-counter:v1"
        const val MAX_TARGETS = 128
        const val MAX_CIPHERTEXT_BYTES = 8192
        const val MAX_PAYLOAD_BYTES = 8192
    }
}
