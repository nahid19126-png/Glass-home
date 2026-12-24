package com.example.model

import android.app.PendingIntent
import android.graphics.drawable.Drawable

data class GlassNotificationItem(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val summary: String,
    val timestampMs: Long,
    val badgeCount: Int = 1,
    val isLiveSystemNotification: Boolean = false,
    val isDismissible: Boolean = true,
    val contentIntent: PendingIntent? = null,
    val iconDrawable: Drawable? = null,
    val accentColor: Int = 0xFF38BDF8.toInt()
)

object NotificationTimeFormatter {
    fun formatRelative(timestampMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val diffMs = (nowMs - timestampMs).coerceAtLeast(0L)
        val minutes = diffMs / 60_000L
        return when {
            minutes < 1L -> "now"
            minutes < 60L -> "${minutes}m ago"
            minutes < 24L * 60L -> "${minutes / 60L}h ago"
            else -> "${minutes / (24L * 60L)}d ago"
        }
    }
}
