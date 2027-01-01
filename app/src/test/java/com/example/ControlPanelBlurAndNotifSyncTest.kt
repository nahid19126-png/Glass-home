package com.example

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.example.data.GlassNotificationListenerService
import com.example.data.LauncherPreferences
import com.example.data.SystemControlRepository
import com.example.data.ToggleActionResult
import com.example.model.GlassNotificationItem
import com.example.ui.launcher.MainActivity
import com.example.ui.vault.AppVaultController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ControlPanelBlurAndNotifSyncTest {

    private lateinit var context: Context
    private lateinit var prefs: LauncherPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()
        GlassNotificationListenerService.resetRebindStateForTesting()
        GlassNotificationListenerService.setNotificationsForTesting(emptyList())
        GlassNotificationListenerService.clearIconCache()
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "")
    }

    @After
    fun tearDown() {
        GlassNotificationListenerService.resetRebindStateForTesting()
        GlassNotificationListenerService.setNotificationsForTesting(emptyList())
        GlassNotificationListenerService.clearIconCache()
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", "")
    }

    @Test
    fun notificationRebind_usesExponentialBackoffAndCancelsCleanly() {
        assertEquals(10_000L, GlassNotificationListenerService.computeRebindDelayMs(0))
        assertEquals(20_000L, GlassNotificationListenerService.computeRebindDelayMs(1))
        assertEquals(40_000L, GlassNotificationListenerService.computeRebindDelayMs(2))
        assertEquals(60_000L, GlassNotificationListenerService.computeRebindDelayMs(3))
        assertEquals(60_000L, GlassNotificationListenerService.computeRebindDelayMs(10))

        // Permission off -> never attempts rebind.
        assertFalse(GlassNotificationListenerService.requestRebindIfNeeded(context, nowMs = 100_000L))
        assertFalse(GlassNotificationListenerService.hasPendingRebind())

        // Grant Notification Access.
        val cn = ComponentName(context, GlassNotificationListenerService::class.java).flattenToString()
        Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners", cn)

        // First call fires immediately, subsequent call within cooldown is throttled & deduplicated.
        assertTrue(GlassNotificationListenerService.requestRebindIfNeeded(context, nowMs = 100_000L))
        assertEquals(1, GlassNotificationListenerService.currentRebindAttemptCount())
        assertFalse(GlassNotificationListenerService.requestRebindIfNeeded(context, nowMs = 102_000L))
        assertTrue(GlassNotificationListenerService.hasPendingRebind())

        // Calling again still inside cooldown keeps a single pending rebind.
        assertFalse(GlassNotificationListenerService.requestRebindIfNeeded(context, nowMs = 105_000L))
        assertEquals(1, GlassNotificationListenerService.currentRebindAttemptCount())

        // cancelPendingRebind clears it immediately.
        GlassNotificationListenerService.cancelPendingRebind()
        assertFalse(GlassNotificationListenerService.hasPendingRebind())

        // After 20s (attempt 1 backoff), next call is allowed.
        assertTrue(GlassNotificationListenerService.requestRebindIfNeeded(context, nowMs = 121_000L))
        assertEquals(2, GlassNotificationListenerService.currentRebindAttemptCount())
    }

    @Test
    fun notificationCache_capsItemsAndRespectsNonDismissibleEntries() {
        val sample = (1..40).map { idx ->
            GlassNotificationItem(
                key = "k_$idx",
                packageName = "com.test.app$idx",
                appName = "App $idx",
                title = "Title $idx",
                summary = "Body $idx",
                timestampMs = 1_000L + idx,
                isLiveSystemNotification = true,
                isDismissible = idx != 1,
                iconDrawable = ColorDrawable(0xFF38BDF8.toInt())
            )
        }
        GlassNotificationListenerService.setNotificationsForTesting(sample)
        assertEquals(
            GlassNotificationListenerService.MAX_LIVE_NOTIFICATIONS,
            GlassNotificationListenerService.notifications.value.size
        )

        // Dismissing non-dismissible item must keep it.
        GlassNotificationListenerService.dismissLiveNotification("k_1", "com.test.app1")
        assertTrue(GlassNotificationListenerService.notifications.value.any { it.key == "k_1" })

        // Dismissing dismissible item removes it.
        GlassNotificationListenerService.dismissLiveNotification("k_2", "com.test.app2")
        assertFalse(GlassNotificationListenerService.notifications.value.any { it.key == "k_2" })

        // LruCache icon bound test.
        val pm = context.packageManager
        repeat(25) { idx ->
            GlassNotificationListenerService.getCachedAppIcon(pm, context.packageName)
        }
        assertTrue(GlassNotificationListenerService.iconCacheSize() <= GlassNotificationListenerService.MAX_ICON_CACHE_SIZE)
        GlassNotificationListenerService.trimIconCache(0)
        assertEquals(0, GlassNotificationListenerService.iconCacheSize())
    }

    @Test
    fun scrimResolver_returnsStrongerFallbackWhenRenderEffectUnavailable() {
        assertEquals(
            MainActivity.CP_FALLBACK_SCRIM_COLOR,
            MainActivity.resolveControlPanelScrimColor(isLockOrOverlay = true, renderEffectActive = false)
        )
        assertEquals(
            MainActivity.CP_FALLBACK_SCRIM_COLOR,
            MainActivity.resolveControlPanelScrimColor(isLockOrOverlay = false, renderEffectActive = false)
        )
        assertEquals(
            MainActivity.CP_BLUR_SCRIM_LOCK,
            MainActivity.resolveControlPanelScrimColor(isLockOrOverlay = true, renderEffectActive = true)
        )
        assertEquals(
            MainActivity.CP_BLUR_SCRIM_HOME,
            MainActivity.resolveControlPanelScrimColor(isLockOrOverlay = false, renderEffectActive = true)
        )
    }

    @Test
    fun lockScreenAndVault_syncNotificationsAndShowPermissionFallback() {
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_SHOW_LOCK_SCREEN, true)
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        val activity = controller.get()
        shadowOf(Looper.getMainLooper()).idle()

        // Lock screen shows permission-needed prompt when access is off and zero live notifications exist.
        val lockTitle = activity.findViewById<TextView>(R.id.lockNotificationTitle)
        assertEquals(activity.getString(R.string.notif_access_needed_title), lockTitle.text.toString())

        // Vault shows permission banner when access is off.
        val vaultNotifContainer = activity.findViewById<View>(R.id.appVaultLiveNotifContainer)
        val vaultPermCard = activity.findViewById<View>(R.id.appVaultNotifPermissionCard)
        assertEquals(View.VISIBLE, vaultNotifContainer.visibility)
        assertEquals(View.VISIBLE, vaultPermCard.visibility)

        // Post 5 live notifications; Lock Screen updates, Vault caps at MAX_VAULT_NOTIFICATIONS (3).
        val live = (1..5).map { idx ->
            GlassNotificationItem(
                key = "live_$idx",
                packageName = "com.example.msg$idx",
                appName = "Msg $idx",
                title = "Hello $idx",
                summary = "Message body $idx",
                timestampMs = 10_000L + idx,
                isLiveSystemNotification = true,
                isDismissible = true
            )
        }
        GlassNotificationListenerService.setNotificationsForTesting(live)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Hello 1", lockTitle.text.toString())
        val vaultList = activity.findViewById<LinearLayout>(R.id.appVaultNotifList)
        assertEquals(AppVaultController.MAX_VAULT_NOTIFICATIONS, vaultList.childCount)
        assertEquals(View.GONE, vaultPermCard.visibility)

        controller.pause().stop().destroy()
    }

    @Test
    fun systemToggles_neverFakeDirectOsStateOnAndroid16() {
        val repo = SystemControlRepository(context)
        val wifiRes = repo.toggleWifiDirect()
        assertFalse(wifiRes is ToggleActionResult.Applied)

        val btRes = repo.toggleBluetoothDirect()
        assertFalse(btRes is ToggleActionResult.Applied)

        // Flashlight safely returns Boolean or null without throwing even on Robolectric.
        repo.toggleFlashlight()
    }

    @Test
    fun controlPanelOverLockScreen_keepsBackdropScrimVisibleAndElevatedBetweenLockAndPanel() {
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_SHOW_LOCK_SCREEN, true)
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        val activity = controller.get()
        shadowOf(Looper.getMainLooper()).idle()

        val scrim = activity.findViewById<View>(R.id.backdropScrim)
        val lockRoot = activity.findViewById<View>(R.id.lockScreenInclude)
        val cpRoot = activity.findViewById<View>(R.id.controlPanelInclude)

        // Before Control Panel opens over Lock Screen, scrim is gone.
        assertEquals(View.GONE, scrim.visibility)

        // Open Control Panel over Lock Screen via public hit zone / internal method reflection-free trigger.
        val openMethod = activity.javaClass.getDeclaredField("controlPanelController").apply {
            isAccessible = true
        }.get(activity) as com.example.ui.controlpanel.ControlPanelController
        openMethod.open()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, scrim.visibility)
        assertTrue(
            "Expected scrim elevation (${scrim.elevation}) > lockRoot (${lockRoot.elevation})",
            scrim.elevation > lockRoot.elevation
        )
        assertTrue(
            "Expected controlPanelRoot elevation (${cpRoot.elevation}) > scrim (${scrim.elevation})",
            cpRoot.elevation > scrim.elevation
        )

        openMethod.close()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, scrim.visibility)

        controller.pause().stop().destroy()
    }
}
