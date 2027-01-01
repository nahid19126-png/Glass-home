package com.example.data

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.LruCache
import com.example.model.GlassNotificationItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Mirrors active OS notifications when the user grants Notification Access in Android Settings.
 * Includes throttled exponential-backoff rebind, bounded LRU icon caching for 4GB RAM devices,
 * and fail-safe guards around all binder/PackageManager/PendingIntent operations.
 */
class GlassNotificationListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
        rebindAttemptCount = 0
        cancelPendingRebind()
        refreshActiveNotifications()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isConnected.value = false
        try {
            requestRebindIfNeeded(applicationContext)
        } catch (_: Throwable) {
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        refreshActiveNotifications()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshActiveNotifications()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) {
            clearIconCache()
        } else {
            trimIconCache()
        }
    }

    fun refreshActiveNotifications() {
        val rawList = try {
            activeNotifications?.toList().orEmpty()
        } catch (_: Throwable) {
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
        cancelPendingRebind()
        clearIconCache()
        _isConnected.value = false
        super.onDestroy()
    }

    companion object {
        const val MAX_LIVE_NOTIFICATIONS = 24
        const val MAX_ICON_CACHE_SIZE = 20
        const val TRIM_ICON_CACHE_SIZE = 8
        const val BASE_REBIND_COOLDOWN_MS = 10_000L
        const val MAX_REBIND_COOLDOWN_MS = 60_000L

        @Volatile
        private var activeInstance: GlassNotificationListenerService? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _notifications = MutableStateFlow<List<GlassNotificationItem>>(emptyList())
        val notifications: StateFlow<List<GlassNotificationItem>> = _notifications.asStateFlow()

        private val iconCache = object : LruCache<String, Drawable>(MAX_ICON_CACHE_SIZE) {}

        private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
        private var pendingRebindRunnable: Runnable? = null
        private var lastRebindAttemptMs = 0L
        private var rebindAttemptCount = 0

        /**
         * Pure exponential backoff calculation capped at [MAX_REBIND_COOLDOWN_MS].
         * 0 -> 10s, 1 -> 20s, 2 -> 40s, 3+ -> 60s.
         */
        fun computeRebindDelayMs(attempt: Int): Long {
            val safeAttempt = attempt.coerceIn(0, 6)
            val delay = BASE_REBIND_COOLDOWN_MS * (1L shl safeAttempt)
            return delay.coerceIn(BASE_REBIND_COOLDOWN_MS, MAX_REBIND_COOLDOWN_MS)
        }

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
            } catch (_: Throwable) {
                false
            }
        }

        fun openNotificationAccessSettings(context: Context) {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: Throwable) {
                val fallback = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    context.startActivity(fallback)
                } catch (_: Throwable) {
                }
            }
        }

        /**
         * Attempts to open a notification using its PendingIntent first, falling back to the
         * app's launcher Intent when unavailable or canceled.
         */
        fun openNotificationItem(context: Context, item: GlassNotificationItem): Boolean {
            val pending = item.contentIntent
            if (pending != null) {
                try {
                    pending.send()
                    return true
                } catch (_: Throwable) {
                }
            }
            return try {
                val launch = context.packageManager.getLaunchIntentForPackage(item.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launch)
                    true
                } else {
                    false
                }
            } catch (_: Throwable) {
                false
            }
        }

        fun requestRebindIfNeeded(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
            if (!isNotificationAccessEnabled(context)) {
                cancelPendingRebind()
                return false
            }
            if (_isConnected.value) {
                rebindAttemptCount = 0
                cancelPendingRebind()
                activeInstance?.refreshActiveNotifications()
                return false
            }
            val appCtx = context.applicationContext ?: context
            val cooldownMs = computeRebindDelayMs(rebindAttemptCount)
            val elapsedMs = nowMs - lastRebindAttemptMs
            if (lastRebindAttemptMs == 0L || elapsedMs >= cooldownMs) {
                cancelPendingRebind()
                lastRebindAttemptMs = nowMs
                rebindAttemptCount = (rebindAttemptCount + 1).coerceAtMost(6)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    try {
                        requestRebind(ComponentName(appCtx, GlassNotificationListenerService::class.java))
                    } catch (_: Throwable) {
                    }
                }
                activeInstance?.refreshActiveNotifications()
                return true
            }
            // Schedule a single deduplicated delayed attempt for the remaining backoff window.
            if (pendingRebindRunnable == null) {
                val remainingMs = (cooldownMs - elapsedMs).coerceAtLeast(1_000L)
                val runnable = Runnable {
                    pendingRebindRunnable = null
                    requestRebindIfNeeded(appCtx)
                }
                pendingRebindRunnable = runnable
                try {
                    mainHandler.postDelayed(runnable, remainingMs)
                } catch (_: Throwable) {
                    pendingRebindRunnable = null
                }
            }
            return false
        }

        fun cancelPendingRebind() {
            val runnable = pendingRebindRunnable ?: return
            pendingRebindRunnable = null
            try {
                mainHandler.removeCallbacks(runnable)
            } catch (_: Throwable) {
            }
        }

        fun trimIconCache(maxSize: Int = TRIM_ICON_CACHE_SIZE) {
            try {
                iconCache.trimToSize(maxSize.coerceAtLeast(0))
            } catch (_: Throwable) {
            }
        }

        fun clearIconCache() {
            try {
                iconCache.evictAll()
            } catch (_: Throwable) {
            }
        }

        internal fun iconCacheSize(): Int = try {
            iconCache.size()
        } catch (_: Throwable) {
            0
        }

        internal fun hasPendingRebind(): Boolean = pendingRebindRunnable != null

        internal fun currentRebindAttemptCount(): Int = rebindAttemptCount

        internal fun resetRebindStateForTesting() {
            cancelPendingRebind()
            lastRebindAttemptMs = 0L
            rebindAttemptCount = 0
            _isConnected.value = false
        }

        internal fun setNotificationsForTesting(items: List<GlassNotificationItem>) {
            _notifications.value = items.take(MAX_LIVE_NOTIFICATIONS)
        }

        fun dismissLiveNotification(key: String, packageName: String? = null) {
            val svc = activeInstance
            if (svc != null) {
                try {
                    val activeKeys = if (!packageName.isNullOrBlank()) {
                        svc.activeNotifications
                            ?.filter {
                                it.packageName == packageName &&
                                    (it.notification.flags and Notification.FLAG_NO_CLEAR) == 0
                            }
                            ?.map { it.key }
                            .orEmpty()
                    } else {
                        emptyList()
                    }
                    if (activeKeys.isNotEmpty()) {
                        activeKeys.forEach { k -> svc.cancelNotification(k) }
                    } else {
                        val target = svc.activeNotifications?.firstOrNull { it.key == key }
                        if (target == null || (target.notification.flags and Notification.FLAG_NO_CLEAR) == 0) {
                            svc.cancelNotification(key)
                        }
                    }
                    _notifications.value = _notifications.value.filterNot {
                        it.isDismissible && (it.key == key || (!packageName.isNullOrBlank() && it.packageName == packageName))
                    }
                    svc.refreshActiveNotifications()
                    return
                } catch (_: Throwable) {
                }
            }
            _notifications.value = _notifications.value.filterNot {
                it.isDismissible && (it.key == key || (!packageName.isNullOrBlank() && it.packageName == packageName))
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
                } catch (_: Throwable) {
                }
            }
            _notifications.value = _notifications.value.filterNot { it.isDismissible }
        }

        internal fun getCachedAppIcon(pm: PackageManager, pkg: String): Drawable? {
            try {
                iconCache.get(pkg)?.let { return it }
            } catch (_: Throwable) {
            }
            val loaded = try {
                pm.getApplicationIcon(pkg)
            } catch (_: Throwable) {
                null
            }
            if (loaded != null) {
                try {
                    iconCache.put(pkg, loaded)
                } catch (_: Throwable) {
                }
            }
            return loaded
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
                } catch (_: Throwable) {
                    pkg
                }
                val appIcon = getCachedAppIcon(pm, pkg)
                val titleExtra = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
                val textExtra = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
                val convTitle = extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
                val subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()

                val textLines = try {
                    val lines = extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                    lines?.mapNotNull { it?.toString()?.trim() }?.filter { it.isNotBlank() }?.lastOrNull()
                } catch (_: Throwable) {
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
            }
                .sortedByDescending { it.timestampMs }
                .take(MAX_LIVE_NOTIFICATIONS)
        }
    }
}
