package org.maun.messenger.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.Query

/** One immutable ciphertext for one logical message and destination device. */
@Entity(tableName = "device_outbox", primaryKeys = ["message_id", "account_id", "device_id"])
class DeviceOutboxEntity(
    @ColumnInfo(name = "message_id") val messageId: String,
    @ColumnInfo(name = "account_id") val accountId: String,
    @ColumnInfo(name = "device_id") val deviceId: String,
    @ColumnInfo(name = "identity_id") val identityId: String,
    @ColumnInfo(name = "payload_hash") val payloadHash: String,
    @ColumnInfo(name = "targets_hash") val targetsHash: String,
    val kind: Int,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val cipher: ByteArray,
    val sent: Boolean,
)

@Dao
interface DeviceOutboxDao {
    @Insert
    fun insert(entry: DeviceOutboxEntity)

    @Query("SELECT * FROM device_outbox WHERE message_id = :messageId ORDER BY account_id, device_id")
    fun forMessage(messageId: String): List<DeviceOutboxEntity>

    @Query("SELECT * FROM device_outbox")
    fun all(): List<DeviceOutboxEntity>

    @Query("SELECT * FROM device_outbox WHERE sent = 0")
    fun pending(): List<DeviceOutboxEntity>

    @Query("UPDATE device_outbox SET sent = 1 WHERE message_id = :messageId AND account_id = :accountId AND device_id = :deviceId AND identity_id = :identityId AND sent = 0")
    fun markSent(messageId: String, accountId: String, deviceId: String, identityId: String): Int

    /** Only fully accepted logical messages may be removed. */
    @Query("DELETE FROM device_outbox WHERE message_id = :messageId AND NOT EXISTS (SELECT 1 FROM device_outbox WHERE message_id = :messageId AND sent = 0)")
    fun deleteCompleted(messageId: String): Int

    /** Old experimental rows have no stable ordering metadata and must not be sent. */
    @Query("SELECT COUNT(*) FROM device_outbox d LEFT JOIN meta m ON m.`key` = 'md-outbox-order:v1:' || d.message_id WHERE m.`key` IS NULL")
    fun unorderedCount(): Int

    @Query("DELETE FROM meta WHERE `key` = 'md-outbox-order:v1:' || :messageId")
    fun deleteOrder(messageId: String)

    @Query("DELETE FROM meta WHERE `key` GLOB 'md-outbox-order:v1:*'")
    fun clearOrders()

    @Query("DELETE FROM device_outbox")
    fun clear()
}
