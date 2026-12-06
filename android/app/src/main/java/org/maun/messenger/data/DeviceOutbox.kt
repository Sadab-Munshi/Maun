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

    @Query("SELECT * FROM device_outbox WHERE sent = 0 ORDER BY message_id, account_id, device_id")
    fun pending(): List<DeviceOutboxEntity>

    @Query("UPDATE device_outbox SET sent = 1 WHERE message_id = :messageId AND account_id = :accountId AND device_id = :deviceId AND identity_id = :identityId AND sent = 0")
    fun markSent(messageId: String, accountId: String, deviceId: String, identityId: String): Int

    /** Only fully accepted logical messages may be removed. */
    @Query("DELETE FROM device_outbox WHERE message_id = :messageId AND NOT EXISTS (SELECT 1 FROM device_outbox WHERE message_id = :messageId AND sent = 0)")
    fun deleteCompleted(messageId: String): Int

    @Query("DELETE FROM device_outbox")
    fun clear()
}
