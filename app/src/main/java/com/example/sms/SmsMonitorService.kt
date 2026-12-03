package com.example.sms

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.CompanionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Persistent foreground service keeping SMS alert syncing and 30-second new ticket order
 * polling active 24/7 in the background.
 */
class SmsMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var orderPollerJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
        OrderNotificationHelper.ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            orderPollerJob?.cancel()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val activeChannelCount = intent?.getIntExtra(EXTRA_CHANNEL_COUNT, -1) ?: -1
        val notification = buildNotification(activeChannelCount)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        ensureOrderPollerRunning()
        return START_STICKY
    }

    private fun ensureOrderPollerRunning() {
        if (orderPollerJob?.isActive == true) return
        orderPollerJob = serviceScope.launch {
            val repository = CompanionRepository(applicationContext)
            while (isActive) {
                try {
                    val state = repository.tokenStore.getStateOnce()
                    if (!state.isPaired || !state.backgroundServiceEnabled) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        break
                    }
                    if (repository.remainingCooldownSeconds() == 0L) {
                        repository.pollTicketUpdates(notifyNewOrders = true)
                    }
                } catch (_: Exception) {
                    // Retry silently on the next polling tick.
                }
                delay(ORDER_POLL_INTERVAL_MS)
            }
        }
    }

    override fun onDestroy() {
        orderPollerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "24/7 Companion Sync Monitor",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Displays real-time SMS alert monitoring and ticket order notification status."
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(activeChannelCount: Int): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val smsPermissionGranted = InboxReader.hasReceiveSmsPermission(this)
        val statusText = when {
            !smsPermissionGranted -> "Order alerts active · Grant SMS permission to sync messages."
            activeChannelCount > 0 -> "Active · $activeChannelCount channel(s) & live order alerts running."
            activeChannelCount == 0 -> "Order alerts active · Enable sender channels to sync SMS."
            else -> "24/7 SMS alert syncing & order monitoring active."
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("SMS Companion Active")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "sms_companion_monitor_channel"
        private const val NOTIFICATION_ID = 4201
        private const val ACTION_STOP = "com.example.sms.ACTION_STOP_MONITOR"
        private const val EXTRA_CHANNEL_COUNT = "extra_channel_count"
        private const val ORDER_POLL_INTERVAL_MS = 30_000L

        fun startOrUpdate(context: Context, enabledChannelCount: Int) {
            val intent = Intent(context, SmsMonitorService::class.java).apply {
                putExtra(EXTRA_CHANNEL_COUNT, enabledChannelCount)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                // Gracefully ignore background start restrictions if triggered out of foreground.
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, SmsMonitorService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.stopService(intent)
            } catch (_: Exception) {
                // Ignore if service was not running.
            }
        }
    }
}
