package com.example.ui.components

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object SmsTimeFormatter {
    fun formatCompact(timestamp: Long): String {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply { timeInMillis = timestamp }
        val sameYear = now.get(Calendar.YEAR) == target.get(Calendar.YEAR)
        val sameDay = sameYear && now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)

        val pattern = when {
            sameDay -> "h:mm a"
            sameYear -> "MMM d, h:mm a"
            else -> "MMM d, yyyy"
        }
        return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(timestamp))
    }

    fun formatFull(timestamp: Long): String {
        return SimpleDateFormat("EEE, MMM d, yyyy · h:mm:ss a", Locale.getDefault())
            .format(Date(timestamp))
    }
}
