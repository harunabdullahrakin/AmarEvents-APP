package com.example.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.example.data.local.PendingSmsEntity
import com.example.data.local.SenderFilterEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class InboxSyncWindow(val label: String, val durationMillis: Long) {
    LAST_24_HOURS("24 Hours", 24L * 60L * 60L * 1_000L),
    LAST_3_DAYS("3 Days", 3L * 24L * 60L * 60L * 1_000L),
    LAST_7_DAYS("7 Days", 7L * 24L * 60L * 60L * 1_000L),
}

data class InboxReadResult(
    val scannedCount: Int = 0,
    val matchedItems: List<PendingSmsEntity> = emptyList(),
    val permissionMissing: Boolean = false,
    val noEnabledSenders: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Reads phone SMS inbox messages within a user-selected lookback window and strictly
 * filters them against ONLY the user's currently enabled server sender IDs.
 */
object InboxReader {

    fun hasReadSmsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_SMS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasReceiveSmsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECEIVE_SMS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun readMatchingInboxMessages(
        context: Context,
        enabledSendersNormalized: Set<String>,
        window: InboxSyncWindow,
    ): InboxReadResult = withContext(Dispatchers.IO) {
        if (!hasReadSmsPermission(context)) {
            return@withContext InboxReadResult(permissionMissing = true)
        }
        if (enabledSendersNormalized.isEmpty()) {
            return@withContext InboxReadResult(noEnabledSenders = true)
        }

        val cutoffMillis = System.currentTimeMillis() - window.durationMillis
        val matched = mutableListOf<PendingSmsEntity>()
        var scanned = 0

        try {
            val projection = arrayOf(
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE,
                Telephony.Sms.SUBSCRIPTION_ID,
            )

            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                projection,
                "${Telephony.Sms.DATE} >= ?",
                arrayOf(cutoffMillis.toString()),
                "${Telephony.Sms.DATE} DESC",
            )?.use { cursor ->
                val addressIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                val subIdIdx = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)

                while (cursor.moveToNext()) {
                    val sender = if (addressIdx >= 0) cursor.getString(addressIdx)?.trim().orEmpty() else ""
                    val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                    val timestamp = if (dateIdx >= 0) cursor.getLong(dateIdx) else System.currentTimeMillis()
                    if (sender.isEmpty()) continue

                    scanned++

                    // Strict local filtering: ignore any sender not explicitly enabled by the user.
                    if (!SenderFilterEngine.isSenderAllowed(sender, enabledSendersNormalized)) {
                        continue
                    }

                    val subId = if (subIdIdx >= 0 && !cursor.isNull(subIdIdx)) cursor.getInt(subIdIdx) else -1
                    val simSlot = SimSlotResolver.resolveFromSubscriptionId(context, subId) ?: "1"
                    val dedupeHash = SenderFilterEngine.buildDedupeHash(sender, body, timestamp)

                    matched.add(
                        PendingSmsEntity(
                            dedupeHash = dedupeHash,
                            sender = sender,
                            message = body,
                            simSlot = simSlot,
                            receivedAt = timestamp,
                        ),
                    )
                }
            }

            InboxReadResult(
                scannedCount = scanned,
                matchedItems = matched,
            )
        } catch (se: SecurityException) {
            InboxReadResult(permissionMissing = true, errorMessage = se.localizedMessage)
        } catch (e: Exception) {
            InboxReadResult(errorMessage = e.localizedMessage ?: "Unable to read phone SMS inbox")
        }
    }
}
