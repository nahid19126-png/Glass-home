package com.example.data

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.model.GlassNotificationItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Mirrors active OS notifications when the user grants Notification Access in Android Settings.
 * Fails gracefully when permission is not granted without throwing SecurityException.
 */
class GlassNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
        refreshActiveNotifications()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isConnected.value = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshActiveNotifications()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshActiveNotifications()
    }

    fun refreshActiveNotifications() {
        val rawList = try {
            activeNotifications?.toList().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        val mapped = mapStatusBarNotifications(this, rawList)
        _notifications.value = mapped
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        _isConnected.value = false
        super.onDestroy()
    }

    companion object {
        @Volatile
        private var activeInstance: GlassNotificationListenerService? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _notifications = MutableStateFlow<List<GlassNotificationItem>>(emptyList())
        val notifications: StateFlow<List<GlassNotificationItem>> = _notifications.asStateFlow()

        fun isNotificationAccessEnabled(context: Context): Boolean {
            if (_isConnected.value) return true
            return try {
                val cn = ComponentName(context, GlassNotificationListenerService::class.java)
                val flat = Settings.Secure.getString(
                    context.contentResolver,
                    "enabled_notification_listeners"
                ).orEmpty()
                flat.split(':').any { entry ->
                    val parsed = ComponentName.unflattenFromString(entry.trim())
                    parsed == cn
                }
            } catch (_: Exception) {
                false
            }
        }

        fun openNotificationAccessSettings(context: Context) {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                val fallback = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    context.startActivity(fallback)
                } catch (_: Exception) {
                }
            }
        }

        private var lastRebindAttemptMs = 0L

        fun requestRebindIfNeeded(context: Context) {
            if (!isNotificationAccessEnabled(context)) return
            val now = System.currentTimeMillis()
            if (_isConnected.value) {
                activeInstance?.refreshActiveNotifications()
                return
            }
            if (now - lastRebindAttemptMs > 1500L) {
                lastRebindAttemptMs = now
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    try {
                        requestRebind(ComponentName(context, GlassNotificationListenerService::class.java))
                    } catch (_: Exception) {
                    }
                }
            }
            activeInstance?.refreshActiveNotifications()
        }

        fun dismissLiveNotification(key: String, packageName: String? = null) {
            val svc = activeInstance
            if (svc != null) {
                try {
                    val activeKeys = if (!packageName.isNullOrBlank()) {
                        svc.activeNotifications
                            ?.filter { it.packageName == packageName && (it.notification.flags and Notification.FLAG_NO_CLEAR) == 0 }
                            ?.map { it.key }
                            .orEmpty()
                    } else {
                        emptyList()
                    }
                    if (activeKeys.isNotEmpty()) {
                        activeKeys.forEach { k -> svc.cancelNotification(k) }
                    } else {
                        svc.cancelNotification(key)
                    }
                    _notifications.value = _notifications.value.filterNot {
                        it.key == key || (!packageName.isNullOrBlank() && it.packageName == packageName && it.isDismissible)
                    }
                    svc.refreshActiveNotifications()
                    return
                } catch (_: Exception) {
                }
            }
            _notifications.value = _notifications.value.filterNot {
                it.key == key || (!packageName.isNullOrBlank() && it.packageName == packageName && it.isDismissible)
            }
        }

        fun clearAllLiveNotifications() {
            val svc = activeInstance
            if (svc != null) {
                try {
                    svc.cancelAllNotifications()
                    _notifications.value = _notifications.value.filterNot { it.isDismissible }
                    svc.refreshActiveNotifications()
                    return
                } catch (_: Exception) {
                }
            }
            _notifications.value = _notifications.value.filterNot { it.isDismissible }
        }

        internal fun mapStatusBarNotifications(
            context: Context,
            sbns: List<StatusBarNotification>
        ): List<GlassNotificationItem> {
            if (sbns.isEmpty()) return emptyList()
            val pm = context.packageManager
            val groupedByPkg = sbns.groupBy { it.packageName }

            val filtered = mutableListOf<StatusBarNotification>()
            groupedByPkg.forEach { (_, entries) ->
                val nonSummaries = entries.filter { (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
                if (nonSummaries.isNotEmpty()) {
                    filtered.addAll(nonSummaries)
                } else {
                    filtered.addAll(entries)
                }
            }

            val grouped = filtered.groupBy { it.packageName }
            return grouped.entries.mapNotNull { (pkg, entries) ->
                val latest = entries.maxByOrNull { it.postTime } ?: return@mapNotNull null
                val extras = latest.notification.extras
                val appName = try {
                    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getApplicationInfo(pkg, 0)
                    }
                    pm.getApplicationLabel(info)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                } catch (_: Exception) {
                    pkg
                }
                val appIcon = try {
                    pm.getApplicationIcon(pkg)
                } catch (_: Exception) {
                    null
                }
                val titleExtra = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
                val textExtra = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                val convTitle = extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
                val subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()

                val textLines = try {
                    val lines = extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                    lines?.mapNotNull { it?.toString()?.trim() }?.filter { it.isNotBlank() }?.lastOrNull()
                } catch (_: Exception) {
                    null
                }

                val title = convTitle.ifBlank { titleExtra.ifBlank { appName } }
                val text = textLines ?: bigText.ifBlank { textExtra.ifBlank { subText } }
                val count = entries.size.coerceAtLeast(1)
                val summary = when {
                    text.isNotBlank() -> text
                    count > 1 && title.isNotBlank() -> "$count Notifications • $title"
                    count > 1 -> "$count Notifications"
                    else -> "Notification"
                }

                GlassNotificationItem(
                    key = latest.key,
                    packageName = pkg,
                    appName = appName,
                    title = title,
                    summary = summary,
                    timestampMs = latest.postTime,
                    badgeCount = count,
                    isLiveSystemNotification = true,
                    isDismissible = (latest.notification.flags and Notification.FLAG_NO_CLEAR) == 0,
                    contentIntent = latest.notification.contentIntent,
                    iconDrawable = appIcon,
                    accentColor = 0xFF38BDF8.toInt()
                )
            }.sortedByDescending { it.timestampMs }
        }
    }
}
