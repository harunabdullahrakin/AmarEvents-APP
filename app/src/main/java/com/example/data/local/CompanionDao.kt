package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingSmsDao {

    @Query("SELECT * FROM pending_sms_queue ORDER BY receivedAt DESC, id DESC")
    fun observePending(): Flow<List<PendingSmsEntity>>

    @Query("SELECT COUNT(*) FROM pending_sms_queue")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT * FROM pending_sms_queue ORDER BY receivedAt ASC, id ASC LIMIT :limit")
    suspend fun getBatch(limit: Int): List<PendingSmsEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(item: PendingSmsEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(items: List<PendingSmsEntity>): List<Long>

    @Query("DELETE FROM pending_sms_queue WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("UPDATE pending_sms_queue SET retryCount = retryCount + 1, lastError = :error WHERE id IN (:ids)")
    suspend fun markBatchFailed(ids: List<Long>, error: String)

    @Query("DELETE FROM pending_sms_queue WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM pending_sms_queue")
    suspend fun clearAll()
}

@Dao
interface CachedServerLogDao {

    @Query("SELECT * FROM cached_server_logs ORDER BY sortOrder ASC")
    fun observeAllLogs(): Flow<List<CachedServerLogEntity>>

    @Query("DELETE FROM cached_server_logs")
    suspend fun clearAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(logs: List<CachedServerLogEntity>)

    @Transaction
    suspend fun replaceAll(logs: List<CachedServerLogEntity>) {
        clearAll()
        if (logs.isNotEmpty()) {
            insertAll(logs)
        }
    }
}
