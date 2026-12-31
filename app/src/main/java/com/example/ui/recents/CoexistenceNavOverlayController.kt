package com.example.ui.recents

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import com.example.R
import com.example.data.GlassRecentsAccessibilityService
import com.example.databinding.ViewCoexistenceNavOverlayBinding
import com.example.model.RecentsConfig
import com.example.model.RecentsNavMode
import kotlin.math.abs

/**
 * Coexistence bottom floating navigation overlay for Glass Home:
 * - Never replaces or breaks native system gesture navigation.
 * - Supports 3-Button Mode (Back • Home • Recent) and Gesture Line Mode (offset cleanly above system bar).
 * - Uses TYPE_APPLICATION_OVERLAY when granted so controls work over other apps (with silent capture),
 *   and cleanly falls back to an in-launcher bottom overlay inside MainActivity when overlay permission is off.
 */
class CoexistenceNavOverlayController(
    private val context: Context,
    private val inAppBinding: ViewCoexistenceNavOverlayBinding,
    private val onInAppBack: () -> Unit,
    private val onInAppHome: () -> Unit,
    private val onInAppRecent: () -> Unit
) {

    private val density = context.resources.displayMetrics.density
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private var systemOverlayBinding: ViewCoexistenceNavOverlayBinding? = null
    private var isSystemOverlayAttached = false
    private var bottomInsetPx = 0
    private var externallySuppressed = false
    private var currentConfig = RecentsConfig()

    private var downX = 0f
    private var downY = 0f

    init {
        setupControls(inAppBinding, isSystemOverlay = false)
        styleOverlayChrome(inAppBinding)
    }

    fun setBottomInset(px: Int) {
        bottomInsetPx = px.coerceAtLeast(0)
        applyConfig(currentConfig)
    }

    fun setSuppressed(suppressed: Boolean) {
        externallySuppressed = suppressed
        applyConfig(currentConfig)
    }

    fun applyConfig(config: RecentsConfig) {
        currentConfig = config.sanitized()
        val enabled = currentConfig.coexistenceOverlayEnabled
        val canDrawOverlay = canDrawSystemOverlays(context)

        if (!enabled || externallySuppressed) {
            inAppBinding.coexistNavRoot.visibility = View.GONE
            detachSystemOverlay()
            return
        }

        if (canDrawOverlay && windowManager != null) {
            // System-wide overlay active — hide duplicate in-app bar
            inAppBinding.coexistNavRoot.visibility = View.GONE
            ensureSystemOverlayAttached()
            systemOverlayBinding?.let { b ->
                applyModeAndOffset(b, currentConfig, isSystemOverlay = true)
            }
        } else {
            // Graceful in-launcher fallback when SYSTEM_ALERT_WINDOW is not granted
            detachSystemOverlay()
            inAppBinding.coexistNavRoot.visibility = View.VISIBLE
            applyModeAndOffset(inAppBinding, currentConfig, isSystemOverlay = false)
        }
    }

    private fun styleOverlayChrome(b: ViewCoexistenceNavOverlayBinding) {
        b.coexistThreeButtonBar.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * density
            setColor(0xB80E1626.toInt())
            setStroke((1f * density).toInt().coerceAtLeast(1), 0x45FFFFFF)
        }
        b.coexistGestureLinePill.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * density
            setColor(Color.argb(230, 240, 248, 255))
            setStroke((0.8f * density).toInt().coerceAtLeast(1), 0x55000000)
        }
    }

    private fun applyModeAndOffset(
        b: ViewCoexistenceNavOverlayBinding,
        cfg: RecentsConfig,
        isSystemOverlay: Boolean
    ) {
        val isGesture = cfg.navMode == RecentsNavMode.GESTURE_LINE
        b.coexistThreeButtonBar.visibility = if (isGesture) View.GONE else View.VISIBLE
        b.coexistGestureLineHitArea.visibility = if (isGesture) View.VISIBLE else View.GONE

        val offsetPx = if (isGesture) {
            (cfg.gestureLineOffsetBottomDp * density).toInt()
        } else {
            (10f * density).toInt()
        }
        val targetBottom = bottomInsetPx + offsetPx

        if (isSystemOverlay) {
            try {
                val root = b.coexistNavRoot
                val lp = root.layoutParams as? WindowManager.LayoutParams ?: return
                lp.y = targetBottom
                windowManager?.updateViewLayout(root, lp)
            } catch (_: Throwable) {
            }
        } else {
            val lp = b.coexistNavRoot.layoutParams as? FrameLayout.LayoutParams
            if (lp != null) {
                lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                lp.bottomMargin = targetBottom
                b.coexistNavRoot.layoutParams = lp
            }
        }
    }

    private fun setupControls(b: ViewCoexistenceNavOverlayBinding, isSystemOverlay: Boolean) {
        b.btnCoexistBack.setOnClickListener {
            haptic(it)
            dispatchBack(isSystemOverlay)
        }
        b.btnCoexistHome.setOnClickListener {
            haptic(it)
            dispatchHomeOrRecent(openRecents = false, isSystemOverlay = isSystemOverlay)
        }
        b.btnCoexistRecent.setOnClickListener {
            haptic(it)
            dispatchHomeOrRecent(openRecents = true, isSystemOverlay = isSystemOverlay)
        }

        // Gesture Line Mode: tap = Home, swipe up = Recent, swipe sideways = Back
        b.coexistGestureLineHitArea.setOnTouchListener { v, event ->
            val swipeThreshold = 26f * density
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    b.coexistGestureLinePill.animate().scaleX(1.08f).scaleY(1.22f).setDuration(90L).start()
                    true
                }
                MotionEvent.ACTION_UP -> {
                    b.coexistGestureLinePill.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    haptic(v)
                    when {
                        dy < -swipeThreshold && abs(dy) >= abs(dx) ->
                            dispatchHomeOrRecent(openRecents = true, isSystemOverlay = isSystemOverlay)
                        abs(dx) > swipeThreshold && abs(dx) > abs(dy) ->
                            dispatchBack(isSystemOverlay)
                        else -> {
                            v.performClick()
                            dispatchHomeOrRecent(openRecents = false, isSystemOverlay = isSystemOverlay)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    b.coexistGestureLinePill.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                    true
                }
                else -> false
            }
        }
    }

    private fun dispatchBack(isSystemOverlay: Boolean) {
        val service = GlassRecentsAccessibilityService.getInstance()
        if (service != null && service.performBackGlobalAction()) {
            return
        }
        if (isSystemOverlay) {
            try {
                Toast.makeText(context, R.string.recents_back_needs_access_toast, Toast.LENGTH_SHORT).show()
            } catch (_: Throwable) {
            }
        } else {
            onInAppBack()
        }
    }

    private fun dispatchHomeOrRecent(openRecents: Boolean, isSystemOverlay: Boolean) {
        val service = GlassRecentsAccessibilityService.getInstance()
        if (service != null && isSystemOverlay) {
            val targetView = systemOverlayBinding?.coexistNavRoot
            service.captureForegroundAndNavigate(
                openRecents = openRecents,
                prepareBeforeCapture = {
                    targetView?.alpha = 0f
                },
                restoreAfterCapture = {
                    targetView?.alpha = 1f
                }
            )
            return
        }
        if (openRecents) onInAppRecent() else onInAppHome()
    }

    private fun ensureSystemOverlayAttached() {
        if (isSystemOverlayAttached || windowManager == null) return
        try {
            val b = systemOverlayBinding ?: ViewCoexistenceNavOverlayBinding.inflate(
                LayoutInflater.from(context.applicationContext)
            ).also {
                styleOverlayChrome(it)
                setupControls(it, isSystemOverlay = true)
                systemOverlayBinding = it
            }
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = bottomInsetPx + (currentConfig.gestureLineOffsetBottomDp * density).toInt()
            }
            b.coexistNavRoot.visibility = View.VISIBLE
            windowManager.addView(b.coexistNavRoot, lp)
            isSystemOverlayAttached = true
        } catch (_: Throwable) {
            isSystemOverlayAttached = false
        }
    }

    private fun detachSystemOverlay() {
        if (!isSystemOverlayAttached) return
        try {
            val root = systemOverlayBinding?.coexistNavRoot
            if (root != null) {
                windowManager?.removeView(root)
            }
        } catch (_: Throwable) {
        } finally {
            isSystemOverlayAttached = false
        }
    }

    private fun haptic(view: View) {
        try {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        } catch (_: Throwable) {
        }
    }

    fun release() {
        detachSystemOverlay()
        systemOverlayBinding = null
    }

    companion object {
        fun canDrawSystemOverlays(context: Context): Boolean {
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    Settings.canDrawOverlays(context)
                } else {
                    true
                }
            } catch (_: Throwable) {
                false
            }
        }
    }
}
