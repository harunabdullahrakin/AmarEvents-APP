package com.example.sms

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.api.TicketUpdateItem

/**
 * Posts high-priority local Android notifications whenever new ticket orders arrive
 * for the paired organization's events. Tapping a notification opens Orders -> Pending.
 */
object OrderNotificationHelper {

    const val CHANNEL_ID = "new_ticket_orders_channel"
    const val CHANNEL_NAME = "New Ticket Orders"
    const val EXTRA_OPEN_DESTINATION = "extra_open_destination"
    const val DEST_ORDERS_PENDING = "orders_pending"

    private const val NOTIFICATION_BASE_ID = 6100

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Instant alerts when new ticket orders arrive for your organization's events."
                enableVibration(true)
                setShowBadge(true)
            }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    fun formatTitle(ticket: TicketUpdateItem): String {
        val eventTitle = ticket.eventName.ifBlank { "Event #${ticket.eventId}" }
        return "New Order — $eventTitle"
    }

    fun formatBody(ticket: TicketUpdateItem): String {
        val attendee = ticket.name.ifBlank { "Attendee" }
        val tier = ticket.ticketType.ifBlank { "Ticket" }
        val amt = ticket.amount.ifBlank { "0.00" }
        val status = ticket.status.ifBlank { "Pending" }
        return "$attendee · $tier · BDT $amt ($status)"
    }

    fun notifyNewTickets(context: Context, tickets: List<TicketUpdateItem>) {
        if (tickets.isEmpty()) return
        if (!BatteryOptimizationHelper.hasPostNotificationsPermission(context)) return

        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        // Post individual alerts for up to 5 latest orders to avoid flooding the shade.
        tickets.takeLast(5).forEach { ticket ->
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_DESTINATION, DEST_ORDERS_PENDING)
            }
            val requestCode = (ticket.id % 10_000L).toInt().coerceAtLeast(1)
            val pendingIntent = PendingIntent.getActivity(
                context,
                NOTIFICATION_BASE_ID + requestCode,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            val title = formatTitle(ticket)
            val body = formatBody(ticket)

            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_EVENT)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            val notifId = NOTIFICATION_BASE_ID + (ticket.id % 100_000L).toInt().coerceAtLeast(1)
            manager.notify(notifId, notification)
        }
    }
}
