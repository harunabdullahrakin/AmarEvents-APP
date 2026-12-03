package com.example.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.example.data.local.CompanionDatabase
import com.example.data.local.EncryptedTokenStore
import com.example.data.local.PendingSmsEntity
import com.example.data.local.SenderFilterEngine
import com.example.worker.SmsSyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives incoming SMS broadcasts, reassembles multipart messages, resolves SIM slot,
 * applies strict local filtering against ONLY enabled server sender IDs, queues matching
 * messages into Room, and schedules an immediate expedited WorkManager upload.
 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val smsParts = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (smsParts.isNullOrEmpty()) return

        val groupedBodies = LinkedHashMap<String, StringBuilder>()
        val groupedTimestamps = HashMap<String, Long>()
        for (part in smsParts) {
            val sender = part.displayOriginatingAddress ?: part.originatingAddress ?: continue
            val bodyPart = part.displayMessageBody ?: part.messageBody ?: ""
            groupedBodies.getOrPut(sender) { StringBuilder() }.append(bodyPart)
            val timestamp = part.timestampMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
            groupedTimestamps.putIfAbsent(sender, timestamp)
        }
        if (groupedBodies.isEmpty()) return

        val appContext = context.applicationContext
        val simSlot = SimSlotResolver.resolveFromIntent(appContext, intent)
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val tokenStore = EncryptedTokenStore(appContext)
                val prefs = tokenStore.getStateOnce()
                if (!prefs.isPaired || prefs.enabledSendersNormalized.isEmpty()) return@launch

                val pendingDao = CompanionDatabase.getInstance(appContext).pendingSmsDao()
                var queuedAny = false

                for ((sender, bodyBuilder) in groupedBodies) {
                    val trimmedSender = sender.trim()
                    // Strict local allowlist filter: ignore disabled or unlisted senders completely.
                    if (!SenderFilterEngine.isSenderAllowed(trimmedSender, prefs.enabledSendersNormalized)) {
                        continue
                    }

                    val body = bodyBuilder.toString()
                    val timestamp = groupedTimestamps[sender] ?: System.currentTimeMillis()
                    val dedupeHash = SenderFilterEngine.buildDedupeHash(trimmedSender, body, timestamp)

                    val inserted = pendingDao.insertIgnore(
                        PendingSmsEntity(
                            dedupeHash = dedupeHash,
                            sender = trimmedSender,
                            message = body,
                            simSlot = simSlot,
                            receivedAt = timestamp,
                        ),
                    )
                    if (inserted != -1L) {
                        queuedAny = true
                    }
                }

                if (queuedAny) {
                    SmsSyncScheduler.enqueueImmediateSync(appContext)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
