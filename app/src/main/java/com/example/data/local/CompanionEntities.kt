package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Local offline queue item waiting to be uploaded via action-companion=sms-transmit-bulk.
 */
@Entity(
    tableName = "pending_sms_queue",
    indices = [
        Index(value = ["dedupeHash"], unique = true),
        Index(value = ["receivedAt"]),
    ],
)
data class PendingSmsEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val dedupeHash: String,
    val sender: String,
    val message: String,
    val simSlot: String,
    val receivedAt: Long,
    val retryCount: Int = 0,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * Local cache of synced logs fetched from action-companion=account-information
 * so Dashboard and Analytics render seamlessly offline and across app launches.
 */
@Entity(
    tableName = "cached_server_logs",
    indices = [
        Index(value = ["category"]),
    ],
)
data class CachedServerLogEntity(
    @PrimaryKey
    val compositeId: String,
    val serverId: String,
    val category: String, // "stored", "used", or "error"
    val sender: String,
    val message: String,
    val reason: String,
    val simSlot: String,
    val timestamp: String,
    val status: String,
    val sortOrder: Int = 0,
) {
    companion object {
        const val CATEGORY_STORED = "stored"
        const val CATEGORY_USED = "used"
        const val CATEGORY_ERROR = "error"
    }
}
