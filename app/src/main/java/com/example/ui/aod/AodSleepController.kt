package com.example.ui.aod

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ImageView
import android.widget.LinearLayout
import com.example.data.AodRepository
import com.example.data.GlassNotificationListenerService
import com.example.data.LauncherPreferences
import com.example.databinding.ViewAodSleepOverlayBinding
import com.example.model.AodBrightnessMode
import com.example.model.AodClockLayoutType
import com.example.model.AodClockPresets
import com.example.model.AodConfig
import com.example.model.AodFingerprintStyle
import com.example.model.AodOrientationMode
import com.example.model.AodSleepPhase
import com.example.model.GlassNotificationItem
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure-black Sleep Mode -> Always-On Display (AOD) -> Lock Screen / Fingerprint Unlock controller.
 *
 * State machine:
 * - AWAKE -> enterSleepMode() -> SLEEP_BLACK (pure #000000)
 * - SLEEP_BLACK -> after aodDelayAfterSleepSeconds (default 3s, if within schedule) -> AOD_VISIBLE
 * - AOD_VISIBLE -> after aodDurationSeconds (default 6s, 5–7s range) -> SLEEP_BLACK
 * - Double-tap on Sleep/AOD (outside fingerprint zone) -> onOpenLockScreen()
 * - Swipe up on Sleep/AOD (outside fingerprint zone) -> onOpenLockScreen()
 * - Single tap on Sleep/AOD (outside fingerprint zone) -> FINGERPRINT_WAKE_CUE
 *   (shows ONLY the fake in-display fingerprint circle cue on pure #000000 black)
 * - Press-and-hold on fingerprint circle (or touching saved spot directly) -> glow/ring/wave +
 *   light haptic feedback -> unlock directly to Home Screen (onUnlocked())
 *
 * Zero memory leaks: call cancelAllTimers() from onPause(), onStop(), and onDestroy().
 */
class AodSleepController(
    private val context: Context,
    private val binding: ViewAodSleepOverlayBinding,
    private val aodRepo: AodRepository,
    private val prefs: LauncherPreferences,
    private val onVisibilityChanged: (Boolean) -> Unit,
    private val onUnlocked: () -> Unit,
    private val onOpenLockScreen: () -> Unit = onUnlocked
) {

    private val handler = Handler(Looper.getMainLooper())
    private val dateOnlyFormat = SimpleDateFormat("MMM d", Locale.getDefault())
    private val dayOnlyFormat = SimpleDateFormat("EEE", Locale.getDefault())
    private val dayAndDateFormat = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
    private val touchSlopPx = try {
        ViewConfiguration.get(context).scaledTouchSlop.toFloat().coerceAtLeast(12f)
    } catch (_: Throwable) {
        24f
    }
    private val swipeUpThresholdPx = 96f * context.resources.displayMetrics.density

    var phase: AodSleepPhase = AodSleepPhase.AWAKE
        private set

    private var cachedGraphicPath: String? = null
    private var cachedGraphicBitmap: Bitmap? = null

    private var isShowAodScheduled = false
    private var isDimScheduled = false
    private var isClockTickScheduled = false
    private var isSingleTapPending = false

    private var gestureDownX = 0f
    private var gestureDownY = 0f
    private var gestureHandled = false
    private var lastTapUpTimeMs = 0L

    private val showAodRunnable = Runnable {
        isShowAodScheduled = false
        if (phase == AodSleepPhase.SLEEP_BLACK) {
            transitionToAodVisible()
        }
    }

    private val dimToBlackRunnable = Runnable {
        isDimScheduled = false
        if (phase == AodSleepPhase.AOD_VISIBLE || phase == AodSleepPhase.FINGERPRINT_WAKE_CUE) {
            transitionToSleepBlack(scheduleNextAod = false)
        }
    }

    private val clockTickRunnable = object : Runnable {
        override fun run() {
            isClockTickScheduled = false
            if (phase == AodSleepPhase.AOD_VISIBLE) {
                refreshAodDynamicContent()
                isClockTickScheduled = true
                handler.postDelayed(this, CLOCK_TICK_INTERVAL_MS)
            }
        }
    }

    private val singleTapConfirmRunnable = Runnable {
        isSingleTapPending = false
        if (phase == AodSleepPhase.SLEEP_BLACK || phase == AodSleepPhase.AOD_VISIBLE) {
            showFingerprintCueOnly(keepVisibleForScan = false)
        }
    }

    init {
        setupInteractions()
        applyConfigToViews(aodRepo.currentConfig)
    }

    fun isOverlayVisible(): Boolean = binding.aodSleepRoot.visibility == View.VISIBLE

    /** Exposed for deterministic unit testing of pending timer cleanup. */
    fun hasPendingTimers(): Boolean =
        isShowAodScheduled || isDimScheduled || isClockTickScheduled || isSingleTapPending

    private fun setupInteractions() {
        binding.aodFingerprintScanner.setOnScanStateListener { scanPhase, _ ->
            if (scanPhase == com.example.ui.fingerprint.VirtualFingerprintView.ScanPhase.SCANNING) {
                performLightHaptic(binding.aodFingerprintContainer, HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        binding.aodFingerprintScanner.setOnUnlockCompleteListener {
            if (phase != AodSleepPhase.AWAKE && phase != AodSleepPhase.UNLOCKING) {
                performLightHaptic(binding.aodFingerprintContainer, HapticFeedbackConstants.LONG_PRESS)
                completeUnlock(openLockInstead = false)
            }
        }

        // Unified touch handler supporting:
        // - Direct touch/hold inside fingerprint zone -> scan + unlock to Home
        // - Swipe up outside fingerprint zone -> open Lock Screen
        // - Double-tap outside fingerprint zone -> open Lock Screen
        // - Single tap outside fingerprint zone -> fingerprint-only cue on pure black
        binding.aodSleepRoot.setOnTouchListener { _, event ->
            if (phase == AodSleepPhase.AWAKE || phase == AodSleepPhase.UNLOCKING) {
                return@setOnTouchListener false
            }

            if (isTouchInsideFingerprintZone(event.rawX, event.rawY) && event.actionMasked == MotionEvent.ACTION_DOWN) {
                gestureHandled = true
                cancelPendingSingleTap()
                showFingerprintCueOnly(keepVisibleForScan = true)
                forwardTouchToFingerprint(event)
                return@setOnTouchListener true
            }

            if (gestureHandled) {
                forwardTouchToFingerprint(event)
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    gestureHandled = false
                }
                return@setOnTouchListener true
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gestureDownX = event.rawX
                    gestureDownY = event.rawY
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.rawX - gestureDownX
                    val dy = event.rawY - gestureDownY
                    if (dy < -swipeUpThresholdPx && abs(dy) > abs(dx) * 1.2f) {
                        cancelPendingSingleTap()
                        performLightHaptic(binding.aodSleepRoot, HapticFeedbackConstants.VIRTUAL_KEY)
                        completeUnlock(openLockInstead = true)
                    } else if (abs(dx) <= touchSlopPx * 2f && abs(dy) <= touchSlopPx * 2f) {
                        val now = event.eventTime
                        if (isSingleTapPending && (now - lastTapUpTimeMs) in 1..DOUBLE_TAP_TIMEOUT_MS) {
                            cancelPendingSingleTap()
                            lastTapUpTimeMs = 0L
                            performLightHaptic(binding.aodSleepRoot, HapticFeedbackConstants.VIRTUAL_KEY)
                            completeUnlock(openLockInstead = true)
                        } else {
                            lastTapUpTimeMs = now
                            cancelPendingSingleTap()
                            isSingleTapPending = true
                            handler.postDelayed(singleTapConfirmRunnable, DOUBLE_TAP_TIMEOUT_MS)
                        }
                        binding.aodSleepRoot.performClick()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    gestureHandled = false
                }
            }
            true
        }

        binding.aodFingerprintContainer.setOnTouchListener { _, event ->
            if (phase == AodSleepPhase.AWAKE || phase == AodSleepPhase.UNLOCKING) {
                return@setOnTouchListener false
            }
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                cancelPendingSingleTap()
                showFingerprintCueOnly(keepVisibleForScan = true)
            }
            forwardTouchToFingerprint(event)
            true
        }

        binding.aodSleepRoot.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (isOverlayVisible()) {
                applyClockOffset(aodRepo.currentConfig)
                applyFingerprintPlacement(aodRepo.currentConfig)
            }
        }
    }

    private fun performLightHaptic(view: View, constant: Int) {
        try {
            view.performHapticFeedback(constant)
        } catch (_: Throwable) {
        }
    }

    private fun cancelPendingSingleTap() {
        if (isSingleTapPending) {
            handler.removeCallbacks(singleTapConfirmRunnable)
            isSingleTapPending = false
        }
    }

    private fun forwardTouchToFingerprint(event: MotionEvent) {
        try {
            val loc = IntArray(2)
            binding.aodFingerprintScanner.getLocationOnScreen(loc)
            val localEvent = MotionEvent.obtain(event)
            localEvent.setLocation(event.rawX - loc[0], event.rawY - loc[1])
            binding.aodFingerprintScanner.dispatchTouchEvent(localEvent)
            localEvent.recycle()
        } catch (_: Throwable) {
        }
    }

    private fun isTouchInsideFingerprintZone(rawX: Float, rawY: Float): Boolean {
        return try {
            val view = binding.aodFingerprintContainer
            val loc = IntArray(2)
            view.getLocationOnScreen(loc)
            val density = context.resources.displayMetrics.density
            val pad = 16f * density
            val scaledW = view.width * view.scaleX
            val scaledH = view.height * view.scaleY
            val cx = loc[0] + view.width * 0.5f
            val cy = loc[1] + view.height * 0.5f
            val left = cx - scaledW * 0.5f - pad
            val right = cx + scaledW * 0.5f + pad
            val top = cy - scaledH * 0.5f - pad
            val bottom = cy + scaledH * 0.5f + pad
            rawX in left..right && rawY in top..bottom
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Enter Sleep Mode (pure #000000 black).
     * After aodDelayAfterSleepSeconds (default 3s), AOD fades in for aodDurationSeconds (default 6s),
     * respecting aodEnabled and the configured schedule window.
     */
    fun enterSleepMode(showAodImmediately: Boolean = false) {
        cancelAllTimers()
        gestureHandled = false
        lastTapUpTimeMs = 0L
        val cfg = aodRepo.currentConfig
        applyConfigToViews(cfg)
        binding.aodFingerprintScanner.resetState()
        binding.aodFingerprintScanner.setPreset(cfg.fingerprintAnimationType)

        binding.aodSleepRoot.alpha = 1f
        binding.aodSleepRoot.visibility = View.VISIBLE
        onVisibilityChanged(true)

        val cal = Calendar.getInstance()
        val allowedBySchedule = cfg.isWithinSchedule(
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE)
        )

        if (showAodImmediately) {
            transitionToAodVisible()
        } else {
            transitionToSleepBlack(scheduleNextAod = cfg.aodEnabled && allowedBySchedule)
        }
    }

    fun exitSleepModeImmediate() {
        cancelAllTimers()
        phase = AodSleepPhase.AWAKE
        gestureHandled = false
        lastTapUpTimeMs = 0L
        binding.aodContentContainer.visibility = View.GONE
        binding.aodContentContainer.alpha = 0f
        binding.aodFingerprintContainer.visibility = View.INVISIBLE
        binding.aodFingerprintContainer.alpha = 0f
        binding.aodSleepRoot.visibility = View.GONE
        binding.aodFingerprintScanner.resetState()
        onVisibilityChanged(false)
    }

    fun handleBackPressed(): Boolean {
        if (!isOverlayVisible()) return false
        showFingerprintCueOnly(keepVisibleForScan = false)
        return true
    }

    fun refreshConfigIfActive() {
        if (isOverlayVisible()) {
            applyConfigToViews(aodRepo.currentConfig)
        }
    }

    fun refreshMediaIfActive() {
        if (phase == AodSleepPhase.AOD_VISIBLE) {
            refreshMusicWidget(aodRepo.currentConfig)
        }
    }

    /**
     * Cancels every pending Handler timer and running animation to guarantee zero memory leaks.
     * MUST be invoked in Activity onPause(), onStop(), and onDestroy().
     */
    fun cancelAllTimers() {
        handler.removeCallbacks(showAodRunnable)
        handler.removeCallbacks(dimToBlackRunnable)
        handler.removeCallbacks(clockTickRunnable)
        handler.removeCallbacks(singleTapConfirmRunnable)
        isShowAodScheduled = false
        isDimScheduled = false
        isClockTickScheduled = false
        isSingleTapPending = false
        try {
            binding.aodContentContainer.animate().cancel()
            binding.aodFingerprintContainer.animate().cancel()
            binding.aodSleepRoot.animate().cancel()
        } catch (_: Throwable) {
        }
        try {
            binding.aodFingerprintScanner.resetState()
        } catch (_: Throwable) {
        }
    }

    fun release() {
        cancelAllTimers()
        try {
            cachedGraphicBitmap?.recycle()
        } catch (_: Throwable) {
        }
        cachedGraphicBitmap = null
        cachedGraphicPath = null
    }

    private fun transitionToSleepBlack(scheduleNextAod: Boolean) {
        cancelAllTimers()
        phase = AodSleepPhase.SLEEP_BLACK
        binding.aodContentContainer.animate()
            .alpha(0f)
            .setDuration(FADE_OUT_MS)
            .withEndAction {
                if (phase == AodSleepPhase.SLEEP_BLACK) {
                    binding.aodContentContainer.visibility = View.GONE
                }
            }
            .start()
        binding.aodFingerprintContainer.visibility = View.INVISIBLE
        binding.aodFingerprintContainer.alpha = 0f

        if (scheduleNextAod) {
            val delayMs = aodRepo.currentConfig.aodDelayAfterSleepSeconds * 1000L
            isShowAodScheduled = true
            handler.postDelayed(showAodRunnable, delayMs)
        }
    }

    private fun transitionToAodVisible() {
        cancelAllTimers()
        phase = AodSleepPhase.AOD_VISIBLE
        val cfg = aodRepo.currentConfig
        applyConfigToViews(cfg)
        refreshAodDynamicContent()

        binding.aodFingerprintContainer.visibility = View.INVISIBLE
        binding.aodFingerprintContainer.alpha = 0f
        binding.aodContentContainer.visibility = View.VISIBLE
        binding.aodContentContainer.alpha = 0f
        binding.aodContentContainer.animate()
            .alpha(1f)
            .setDuration(FADE_IN_MS)
            .start()

        val durationMs = cfg.aodDurationSeconds * 1000L
        isDimScheduled = true
        handler.postDelayed(dimToBlackRunnable, durationMs)
        isClockTickScheduled = true
        handler.postDelayed(clockTickRunnable, CLOCK_TICK_INTERVAL_MS)
    }

    private fun showFingerprintCueOnly(keepVisibleForScan: Boolean) {
        handler.removeCallbacks(showAodRunnable)
        handler.removeCallbacks(dimToBlackRunnable)
        handler.removeCallbacks(clockTickRunnable)
        isShowAodScheduled = false
        isDimScheduled = false
        isClockTickScheduled = false

        val cfg = aodRepo.currentConfig
        phase = AodSleepPhase.FINGERPRINT_WAKE_CUE
        applyFingerprintPlacement(cfg)
        applyFingerprintCueVisual(
            innerRing = binding.aodFingerprintRing,
            outerRing = binding.aodFingerprintRingOuter,
            style = cfg.fingerprintStyle,
            colorHex = cfg.fingerprintColorHex,
            density = context.resources.displayMetrics.density
        )

        binding.aodContentContainer.animate().cancel()
        binding.aodContentContainer.alpha = 0f
        binding.aodContentContainer.visibility = View.GONE

        val showCue = cfg.showFingerprintCue || keepVisibleForScan
        binding.aodFingerprintContainer.visibility = if (showCue) View.VISIBLE else View.INVISIBLE
        binding.aodFingerprintContainer.animate().cancel()
        binding.aodFingerprintContainer.alpha = if (showCue) 1f else 0f

        if (!keepVisibleForScan) {
            val durationMs = cfg.aodDurationSeconds * 1000L
            isDimScheduled = true
            handler.postDelayed(dimToBlackRunnable, durationMs)
        }
    }

    private fun completeUnlock(openLockInstead: Boolean) {
        cancelAllTimers()
        phase = AodSleepPhase.UNLOCKING
        binding.aodSleepRoot.animate()
            .alpha(0f)
            .setDuration(UNLOCK_FADE_MS)
            .withEndAction {
                exitSleepModeImmediate()
                if (openLockInstead) {
                    onOpenLockScreen()
                } else {
                    onUnlocked()
                }
            }
            .start()
    }

    private fun applyConfigToViews(cfg: AodConfig) {
        val preset = AodClockPresets.byId(cfg.aodStylePresetId)
        binding.aodClockView.setCompactCardMode(false)
        binding.aodClockView.setPreset(preset)
        binding.aodClockView.setCustomFont(cfg.aodFontId)
        binding.aodClockView.setCustomColorHex(cfg.aodColorHex)
        binding.aodClockView.setClockSizeSp(cfg.aodClockSizeSp)
        binding.aodClockView.setSubInfo(null, showCloud = false)

        val clockHeightDp = when (preset.layoutType) {
            AodClockLayoutType.STACKED_DUAL -> 210
            AodClockLayoutType.MINIMAL_SLIM -> 104
            else -> 128
        }
        val lp = binding.aodClockView.layoutParams
        val targetH = (clockHeightDp * context.resources.displayMetrics.density).roundToInt()
        if (lp.height != targetH) {
            lp.height = targetH
            binding.aodClockView.layoutParams = lp
        }

        binding.aodDateText.visibility = if (cfg.aodShowDate || cfg.aodShowDay) View.VISIBLE else View.GONE
        binding.aodInfoRow.visibility = if (cfg.aodShowWeatherAndBattery) View.VISIBLE else View.GONE
        binding.aodContentContainer.rotation =
            if (cfg.aodOrientationMode == AodOrientationMode.LANDSCAPE) 90f else 0f

        binding.aodBrightnessDimScrim.alpha = when (cfg.aodBrightnessMode) {
            AodBrightnessMode.AUTO -> 0.16f
            AodBrightnessMode.CUSTOM -> (1f - cfg.aodCustomBrightness).coerceIn(0f, 0.85f)
        }

        binding.aodFingerprintScanner.setPreset(cfg.fingerprintAnimationType)
        applyFingerprintCueVisual(
            innerRing = binding.aodFingerprintRing,
            outerRing = binding.aodFingerprintRingOuter,
            style = cfg.fingerprintStyle,
            colorHex = cfg.fingerprintColorHex,
            density = context.resources.displayMetrics.density
        )

        applyClockOffset(cfg)
        applyTopGraphic(cfg)
        applyFingerprintPlacement(cfg)
        refreshAodDynamicContent()
    }

    private fun applyClockOffset(cfg: AodConfig) {
        val rootW = binding.aodSleepRoot.width.toFloat()
        val rootH = binding.aodSleepRoot.height.toFloat()
        if (rootW > 0f && rootH > 0f) {
            binding.aodContentContainer.translationX = cfg.aodOffsetX * rootW
            binding.aodContentContainer.translationY = cfg.aodOffsetY * rootH
        } else {
            binding.aodContentContainer.translationX = 0f
            binding.aodContentContainer.translationY = 0f
        }
    }

    private fun applyTopGraphic(cfg: AodConfig) {
        val path = cfg.aodGraphicUri
        if (!cfg.aodShowTopGraphic || path.isNullOrBlank()) {
            binding.aodGraphicImage.setImageDrawable(null)
            binding.aodGraphicImage.visibility = View.GONE
            return
        }
        if (cachedGraphicPath != path || cachedGraphicBitmap == null || cachedGraphicBitmap?.isRecycled == true) {
            try {
                cachedGraphicBitmap?.recycle()
            } catch (_: Throwable) {
            }
            cachedGraphicBitmap = aodRepo.loadCustomGraphicBitmap(maxDimPx = 512)
            cachedGraphicPath = path
        }
        val bmp = cachedGraphicBitmap
        if (bmp != null && !bmp.isRecycled) {
            binding.aodGraphicImage.setImageBitmap(bmp)
            binding.aodGraphicImage.visibility = View.VISIBLE
        } else {
            binding.aodGraphicImage.visibility = View.GONE
        }
    }

    private fun applyFingerprintPlacement(cfg: AodConfig) {
        val rootW = binding.aodSleepRoot.width.toFloat()
        val rootH = binding.aodSleepRoot.height.toFloat()
        val fp = binding.aodFingerprintContainer
        fp.scaleX = cfg.fingerprintScale
        fp.scaleY = cfg.fingerprintScale
        if (rootW > 0f && rootH > 0f) {
            fp.translationX = cfg.fingerprintOffsetX * rootW
            fp.translationY = cfg.fingerprintOffsetY * rootH
        } else {
            fp.translationX = 0f
            fp.translationY = 0f
        }
    }

    private fun refreshAodDynamicContent() {
        val cfg = aodRepo.currentConfig
        val now = Date()
        binding.aodClockView.setCurrentTime(DateFormat.is24HourFormat(context))

        val dateLabel = when {
            cfg.aodShowDay && cfg.aodShowDate -> dayAndDateFormat.format(now)
            cfg.aodShowDay -> dayOnlyFormat.format(now)
            cfg.aodShowDate -> dateOnlyFormat.format(now)
            else -> ""
        }
        binding.aodDateText.text = dateLabel
        binding.aodDateText.visibility = if (dateLabel.isNotBlank()) View.VISIBLE else View.GONE

        if (cfg.aodShowWeatherAndBattery) {
            val tempC = try {
                prefs.fingerprintLockConfig.value.weatherTempC
            } catch (_: Throwable) {
                25
            }
            binding.aodTempText.text = "$tempC°"
            val batteryPct = readBatteryPercent()
            binding.aodBatteryText.text = "$batteryPct%"
            binding.aodInfoRow.visibility = View.VISIBLE
        } else {
            binding.aodInfoRow.visibility = View.GONE
        }

        refreshMusicWidget(cfg)

        if (cfg.aodShowNotificationIcons) {
            renderNotificationIcons(GlassNotificationListenerService.notifications.value)
        } else {
            binding.aodNotifIconsRow.removeAllViews()
            binding.aodNotifIconsRow.visibility = View.GONE
        }
    }

    private fun refreshMusicWidget(cfg: AodConfig) {
        val media = aodRepo.activeMedia.value
        if (cfg.showMiniMusicWidgetWhenPlaying && media?.isPlaying == true && media.title.isNotBlank()) {
            val text = if (media.artist.isNotBlank()) {
                "${media.title} • ${media.artist}"
            } else {
                media.title
            }
            binding.aodMusicTrackText.text = text
            binding.aodMusicWidgetRow.visibility = View.VISIBLE
        } else {
            binding.aodMusicWidgetRow.visibility = View.GONE
        }
    }

    fun onLiveNotificationsUpdated(items: List<GlassNotificationItem>) {
        try {
            val cfg = aodRepo.config.value
            if (!cfg.aodShowNotificationIcons) {
                clearNotificationIcons()
                return
            }
            if (isOverlayVisible()) {
                renderNotificationIcons(items)
            }
        } catch (_: Throwable) {
        }
    }

    private fun clearNotificationIcons() {
        val row = binding.aodNotifIconsRow
        for (i in 0 until row.childCount) {
            (row.getChildAt(i) as? ImageView)?.setImageDrawable(null)
        }
        row.removeAllViews()
        row.visibility = View.GONE
    }

    private fun renderNotificationIcons(items: List<GlassNotificationItem>) {
        val row = binding.aodNotifIconsRow
        clearNotificationIcons()
        val distinct = items.distinctBy { it.packageName }.take(MAX_NOTIF_ICONS)
        if (distinct.isEmpty()) {
            return
        }
        val density = context.resources.displayMetrics.density
        val sizePx = (22f * density).roundToInt()
        val marginPx = (5f * density).roundToInt()
        distinct.forEach { item ->
            val icon = item.iconDrawable ?: return@forEach
            val iv = ImageView(context).apply {
                layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                    marginStart = marginPx
                    marginEnd = marginPx
                }
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(icon.constantState?.newDrawable()?.mutate() ?: icon)
                contentDescription = item.appName
            }
            row.addView(iv)
        }
        row.visibility = if (row.childCount > 0) View.VISIBLE else View.GONE
    }

    private fun readBatteryPercent(): Int {
        return try {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val prop = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            if (prop in 1..100) {
                prop
            } else {
                val sticky = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val lvl = sticky?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = sticky?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                if (lvl >= 0 && scale > 0) ((lvl * 100f) / scale).roundToInt().coerceIn(1, 100) else 98
            }
        } catch (_: Throwable) {
            98
        }
    }

    companion object {
        private const val FADE_IN_MS = 380L
        private const val FADE_OUT_MS = 280L
        private const val UNLOCK_FADE_MS = 180L
        private const val CLOCK_TICK_INTERVAL_MS = 15_000L
        private const val DOUBLE_TAP_TIMEOUT_MS = 280L
        private const val MAX_NOTIF_ICONS = 5

        fun applyFingerprintCueVisual(
            innerRing: View,
            outerRing: View,
            style: AodFingerprintStyle,
            colorHex: String,
            density: Float
        ) {
            val tint = AodConfig.parseHexColorSafe(colorHex, Color.WHITE)
            val fillLow = Color.argb(26, Color.red(tint), Color.green(tint), Color.blue(tint))
            val fillGlow = Color.argb(72, Color.red(tint), Color.green(tint), Color.blue(tint))
            val strokeSoft = Color.argb(110, Color.red(tint), Color.green(tint), Color.blue(tint))

            when (style) {
                AodFingerprintStyle.RING -> {
                    innerRing.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(fillLow)
                        setStroke((2f * density).roundToInt().coerceAtLeast(1), tint)
                    }
                    outerRing.visibility = View.GONE
                }
                AodFingerprintStyle.DOT_GLOW -> {
                    innerRing.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(fillGlow)
                        setStroke((1.5f * density).roundToInt().coerceAtLeast(1), strokeSoft)
                    }
                    outerRing.visibility = View.GONE
                }
                AodFingerprintStyle.DOUBLE_RING -> {
                    innerRing.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(fillLow)
                        setStroke((2f * density).roundToInt().coerceAtLeast(1), tint)
                    }
                    outerRing.background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.TRANSPARENT)
                        setStroke((1.2f * density).roundToInt().coerceAtLeast(1), strokeSoft)
                    }
                    outerRing.visibility = View.VISIBLE
                }
            }
        }
    }
}
