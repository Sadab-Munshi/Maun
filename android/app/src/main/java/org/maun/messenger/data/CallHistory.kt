package org.maun.messenger.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

/** A local call record stored in the encrypted Room database. */
data class CallRecord(
    val id: String,
    val peer: String,
    val incoming: Boolean,
    val video: Boolean,
    val startedAt: Long,
    val answered: Boolean = false,
    val finished: Boolean = false,
    val missed: Boolean = false,
    val durationMillis: Long = 0,
    val result: String = "",
) {
    internal fun encode(): String = JSONObject().put("id", id).put("peer", peer).put("incoming", incoming)
        .put("video", video).put("started", startedAt).put("answered", answered).put("finished", finished)
        .put("missed", missed).put("duration", durationMillis).put("result", result).toString()

    companion object {
        internal fun decode(text: String): CallRecord? = try {
            val obj = JSONObject(text)
            CallRecord(obj.getString("id"), obj.getString("peer"), obj.getBoolean("incoming"), obj.getBoolean("video"),
                obj.getLong("started"), obj.getBoolean("answered"), obj.getBoolean("finished"), obj.getBoolean("missed"),
                obj.getLong("duration"), obj.getString("result"))
        } catch (_: Exception) { null }
    }
}

/** Uses the existing encrypted meta table, so no destructive database migration is needed. */
@Dao
interface CallHistoryDao {
    @Query("SELECT * FROM meta WHERE `key` LIKE :prefix || '%' ")
    fun observeEntries(prefix: String): Flow<List<MetaEntry>>

    @Query("SELECT value FROM meta WHERE `key` = :key")
    suspend fun read(key: String): String?

    @Query("UPDATE meta SET value = 'deleted' WHERE substr(`key`, 1, length(:prefix)) = :prefix")
    suspend fun deleteEntries(prefix: String)

    @Query("UPDATE meta SET value = 'deleted' WHERE `key` IN (:keys)")
    suspend fun deleteSelected(keys: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: MetaEntry)
}

class CallHistory(private val dao: CallHistoryDao, private val account: String) {
    private val prefix = "call-history:$account:"
    private fun key(record: CallRecord) = "$prefix${record.peer}:${record.id}"

    fun observe(): Flow<List<CallRecord>> = dao.observeEntries(prefix).map { entries ->
        entries.mapNotNull { CallRecord.decode(it.value) }.sortedByDescending { it.startedAt }
    }

    suspend fun clear() = dao.deleteEntries(prefix)

    suspend fun delete(records: List<CallRecord>) {
        if (records.isNotEmpty()) dao.deleteSelected(records.map(::key))
    }

    /** Do not let an old snapshot restore a deleted or finished call. */
    suspend fun save(record: CallRecord) {
        val key = key(record)
        val value = dao.read(key)
        if (value == "deleted") return
        val previous = value?.let(CallRecord::decode)
        if (previous?.finished == true) return
        dao.put(MetaEntry(key, record.encode()))
    }
}
