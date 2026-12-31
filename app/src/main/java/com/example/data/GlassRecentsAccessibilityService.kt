package com.example.data

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.example.ui.launcher.MainActivity
import com.example.ui.recents.RecentsSnapshotStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/**
 * Optional coexistence AccessibilityService for Glass Home's Custom Recent App System.
 * - Never intercepts or alters native system navigation gestures.
 * - Tracks the foreground app package name strictly for silent, allowlisted thumbnail capture.
 * - Executes GLOBAL_ACTION_BACK for the floating 3-Button / Gesture Line overlay.
 * - Uses API 30+ silent takeScreenshot() -> downscale -> filesDir/recents_cache/ -> recycle.
 * - Automatically rejects blank/black (FLAG_SECURE) captures so cards fall back to Blur Cards.
 */
class GlassRecentsAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val captureExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var lastForegroundPackage: String = ""

    @Volatile
    private var lastForegroundLabel: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceRef = WeakReference(this)
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isBlank()) return
        if (pkg == packageName || isIgnoredSystemPackage(pkg)) return
        lastForegroundPackage = pkg
        lastForegroundLabel = resolveAppLabel(pkg)
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onUnbind(intent: Intent?): Boolean {
        _isConnected.value = false
        serviceRef = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _isConnected.value = false
        serviceRef = null
        try {
            captureExecutor.shutdownNow()
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    fun performBackGlobalAction(): Boolean {
        return try {
            performGlobalAction(GLOBAL_ACTION_BACK)
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Silent capture pipeline triggered strictly when the user presses Home or Recent
     * on Glass Home's floating coexistence overlay.
     */
    fun captureForegroundAndNavigate(
        openRecents: Boolean,
        prepareBeforeCapture: (() -> Unit)? = null,
        restoreAfterCapture: (() -> Unit)? = null
    ) {
        val prefs = LauncherPreferences.getInstance(applicationContext)
        val cfg = prefs.recentsConfig.value
        val targetPkg = lastForegroundPackage
        val targetLabel = lastForegroundLabel

        if (targetPkg.isNotBlank()) {
            try {
                prefs.recordExternalRecentApp(targetPkg, targetLabel)
            } catch (_: Throwable) {
            }
        }

        val shouldCapture = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            targetPkg.isNotBlank() &&
            targetPkg != packageName &&
            cfg.canCapturePackage(targetPkg)

        if (!shouldCapture) {
            navigateToGlassHome(openRecents)
            return
        }

        try {
            prepareBeforeCapture?.invoke()
        } catch (_: Throwable) {
        }

        // Wait one frame (~24ms) so the overlay hides cleanly from the captured frame
        mainHandler.postDelayed({
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        captureExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(screenshot: ScreenshotResult) {
                                var wrapped: Bitmap? = null
                                var softCopy: Bitmap? = null
                                try {
                                    val buffer = screenshot.hardwareBuffer
                                    val colorSpace = screenshot.colorSpace
                                    wrapped = Bitmap.wrapHardwareBuffer(buffer, colorSpace)
                                    buffer.close()
                                    if (wrapped != null && !wrapped.isRecycled) {
                                        softCopy = wrapped.copy(Bitmap.Config.ARGB_8888, false)
                                        if (softCopy != null && !softCopy.isRecycled) {
                                            RecentsSnapshotStore.putThumbnail(
                                                context = applicationContext,
                                                packageName = targetPkg,
                                                sourceBitmap = softCopy,
                                                maxRealThumbnails = cfg.realThumbnailLimit
                                            )
                                        }
                                    }
                                } catch (_: Throwable) {
                                    // Graceful fallback to Blur Card
                                } finally {
                                    try {
                                        if (softCopy != null && !softCopy.isRecycled) softCopy.recycle()
                                    } catch (_: Throwable) {
                                    }
                                    try {
                                        if (wrapped != null && !wrapped.isRecycled) wrapped.recycle()
                                    } catch (_: Throwable) {
                                    }
                                    mainHandler.post {
                                        try {
                                            restoreAfterCapture?.invoke()
                                        } catch (_: Throwable) {
                                        }
                                        navigateToGlassHome(openRecents)
                                    }
                                }
                            }

                            override fun onFailure(errorCode: Int) {
                                mainHandler.post {
                                    try {
                                        restoreAfterCapture?.invoke()
                                    } catch (_: Throwable) {
                                    }
                                    navigateToGlassHome(openRecents)
                                }
                            }
                        }
                    )
                } else {
                    restoreAfterCapture?.invoke()
                    navigateToGlassHome(openRecents)
                }
            } catch (_: Throwable) {
                try {
                    restoreAfterCapture?.invoke()
                } catch (_: Throwable) {
                }
                navigateToGlassHome(openRecents)
            }
        }, 24L)
    }

    private fun navigateToGlassHome(openRecents: Boolean) {
        try {
            val intent = Intent(applicationContext, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                putExtra(MainActivity.EXTRA_SHOW_RECENTS, openRecents)
            }
            startActivity(intent)
        } catch (_: Throwable) {
        }
    }

    private fun resolveAppLabel(pkg: String): String {
        return try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info)?.toString().orEmpty()
        } catch (_: Throwable) {
            pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }

    private fun isIgnoredSystemPackage(pkg: String): Boolean {
        return pkg == "com.android.systemui" ||
            pkg.contains("inputmethod", ignoreCase = true) ||
            pkg.contains("keyboard", ignoreCase = true) ||
            pkg == "android"
    }

    companion object {
        @Volatile
        private var serviceRef: WeakReference<GlassRecentsAccessibilityService>? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun getInstance(): GlassRecentsAccessibilityService? = serviceRef?.get()

        fun isEnabledInSettings(context: Context): Boolean {
            return try {
                val expected = ComponentName(context, GlassRecentsAccessibilityService::class.java).flattenToString()
                val enabledServices = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: return false
                enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
            } catch (_: Throwable) {
                false
            }
        }
    }
}
