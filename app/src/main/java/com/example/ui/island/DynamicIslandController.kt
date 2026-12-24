package com.example.ui.island

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.transition.ChangeBounds
import android.transition.Fade
import android.transition.TransitionManager
import android.transition.TransitionSet
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.TouchDelegate
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.example.R
import com.example.data.DynamicIslandEventBus
import com.example.data.LauncherPreferences
import com.example.data.SystemControlRepository
import com.example.databinding.ViewDynamicIslandBinding
import com.example.model.DynamicIslandAlertKind
import com.example.model.DynamicIslandConfig
import com.example.model.DynamicIslandDisplayMode
import com.example.model.DynamicIslandEvent
import com.example.model.DynamicIslandQueueManager
import com.example.model.GlassNotificationItem
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 60/120 FPS morphing Dynamic Island overlay controller anchored around the device's
 * front camera cutout with live OS observers, priority queueing, and interactive controls.
 */
class DynamicIslandController(
    private val context: Context,
    private val binding: ViewDynamicIslandBinding,
    private val prefs: LauncherPreferences,
    private val systemControl: SystemControlRepository,
    private val onRequestOpenApp: (String?) -> Unit = {},
    private val onStateChanged: () -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val queue = DynamicIslandQueueManager()
    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var config: DynamicIslandConfig = prefs.dynamicIslandConfig.value
    private var displayMode: DynamicIslandDisplayMode = DynamicIslandDisplayMode.DORMANT
    private var isHostFullscreenContentVisible = false
    private var lastStatusBarTopPx = 0
    private var lastCutoutRect: Rect? = null
    private var lastRenderedPillRadiusDp = -1f

    private var dotPulseAnimator: ObjectAnimator? = null
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var touchDownTime = 0L
    private var longPressTriggered = false
    private var swipeConsumed = false

    private val systemObserver = DynamicIslandSystemObserver(
        context = context,
        systemControl = systemControl,
        configProvider = { config },
        onEvent = { event, makeCurrent -> postEvent(event, makeCurrent) },
        onRemoveEvent = { id -> removeEvent(id) }
    )

    private val longPressRunnable = Runnable {
        longPressTriggered = true
        binding.dynamicIslandPill.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        if (!config.tapToExpand) {
            toggleExpandCollapse()
        } else if (queue.eventCount() > 1) {
            cycleNextEvent()
        } else {
            toggleExpandCollapse()
        }
    }

    private val tickerRunnable = object : Runnable {
        override fun run() {
            val result = queue.tickOneSecond()
            if (result.finishedTimerTitle != null && config.enabled) {
                Toast.makeText(
                    context,
                    context.getString(R.string.di_timer_finished_fmt, result.finishedTimerTitle),
                    Toast.LENGTH_SHORT
                ).show()
            }
            if (result.changed) {
                if (queue.activeEvent() == null && displayMode == DynamicIslandDisplayMode.EXPANDED) {
                    displayMode = if (config.showIdleCutoutPill) DynamicIslandDisplayMode.DORMANT else DynamicIslandDisplayMode.HIDDEN
                }
                render(animateTransition = result.finishedTimerTitle != null || queue.activeEvent()?.isTransient == true)
            }
            if (config.enabled) {
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    init {
        styleStaticSubViews()
        setupGestureHandling()
        setupInteractiveControls()
        binding.dynamicIslandPill.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            syncIslandHitDelegate()
        }
        render(animateTransition = false)
    }

    fun start() {
        systemObserver.start()
        mainHandler.removeCallbacks(tickerRunnable)
        if (config.enabled) {
            mainHandler.postDelayed(tickerRunnable, 1000L)
        }
        systemObserver.syncMusicStateFromSystem()
    }

    fun stop() {
        mainHandler.removeCallbacks(tickerRunnable)
        mainHandler.removeCallbacks(longPressRunnable)
        stopDotPulse()
        systemObserver.stop()
    }

    fun release() {
        stop()
    }

    fun isExpanded(): Boolean = displayMode == DynamicIslandDisplayMode.EXPANDED

    fun isPointInsideIslandHitArea(rawX: Float, rawY: Float): Boolean {
        if (!config.enabled || displayMode == DynamicIslandDisplayMode.HIDDEN) return false
        if (binding.dynamicIslandRoot.visibility != View.VISIBLE) return false
        val pill = binding.dynamicIslandPill
        if (pill.visibility != View.VISIBLE) return false
        val pillW = pill.width.takeIf { it > 0 } ?: pill.measuredWidth
        val pillH = pill.height.takeIf { it > 0 } ?: pill.measuredHeight
        if (pillW <= 0 || pillH <= 0) return false
        val loc = IntArray(2)
        pill.getLocationOnScreen(loc)
        val left = loc[0].toFloat()
        val top = loc[1].toFloat()
        val minHitPx = 48f * density
        val extraX = ((minHitPx - pillW) * 0.5f).coerceAtLeast(if (isExpanded()) 0f else 6f * density)
        val extraY = ((minHitPx - pillH) * 0.5f).coerceAtLeast(if (isExpanded()) 0f else 6f * density)
        return rawX >= left - extraX &&
            rawX <= left + pillW + extraX &&
            rawY >= top - extraY &&
            rawY <= top + pillH + extraY
    }

    fun collapseIfExpanded(): Boolean {
        if (displayMode != DynamicIslandDisplayMode.EXPANDED) return false
        displayMode = if (queue.activeEvent() != null) {
            DynamicIslandDisplayMode.COMPACT
        } else if (config.showIdleCutoutPill && !isHostFullscreenContentVisible) {
            DynamicIslandDisplayMode.DORMANT
        } else {
            DynamicIslandDisplayMode.HIDDEN
        }
        render(animateTransition = true)
        springBouncePill(1.03f, 0.96f)
        return true
    }

    fun updateConfig(nextConfig: DynamicIslandConfig) {
        config = nextConfig
        if (!nextConfig.enabled) {
            displayMode = DynamicIslandDisplayMode.HIDDEN
            mainHandler.removeCallbacks(tickerRunnable)
        } else {
            mainHandler.removeCallbacks(tickerRunnable)
            mainHandler.postDelayed(tickerRunnable, 1000L)
            if (queue.activeEvent() == null) {
                displayMode = if (nextConfig.showIdleCutoutPill && !isHostFullscreenContentVisible) {
                    DynamicIslandDisplayMode.DORMANT
                } else {
                    DynamicIslandDisplayMode.HIDDEN
                }
            }
        }
        applyCutoutAlignment()
        render(animateTransition = true)
    }

    fun updatePositionAndInsets(statusBarTopPx: Int, cutoutRect: Rect?, hostFullscreenActive: Boolean) {
        lastStatusBarTopPx = statusBarTopPx
        lastCutoutRect = cutoutRect
        isHostFullscreenContentVisible = hostFullscreenActive
        applyCutoutAlignment()
        if (queue.activeEvent() == null && displayMode != DynamicIslandDisplayMode.EXPANDED) {
            displayMode = if (config.enabled && config.showIdleCutoutPill && !hostFullscreenActive) {
                DynamicIslandDisplayMode.DORMANT
            } else {
                DynamicIslandDisplayMode.HIDDEN
            }
            render(animateTransition = false)
        }
    }

    fun onLiveNotificationsUpdated(items: List<GlassNotificationItem>) {
        systemObserver.inspectLiveNotifications(items)
    }

    fun handleCommand(command: DynamicIslandEventBus.Command) {
        if (!config.enabled) return
        when (command) {
            is DynamicIslandEventBus.Command.PostEvent -> {
                if (isEventCategoryEnabled(command.event)) {
                    postEvent(command.event, command.makeCurrent)
                }
            }
            is DynamicIslandEventBus.Command.RemoveEvent -> removeEvent(command.id)
            is DynamicIslandEventBus.Command.StartSampleTimer -> {
                if (config.triggerLiveActivities) {
                    postEvent(
                        DynamicIslandEvent.Timer(
                            id = DynamicIslandEvent.ID_TIMER,
                            title = command.title,
                            totalSeconds = command.durationSeconds,
                            remainingSeconds = command.durationSeconds,
                            isPaused = false
                        ),
                        makeCurrent = true
                    )
                }
            }
            is DynamicIslandEventBus.Command.StartRecording -> {
                if (config.triggerLiveActivities) {
                    val recId = if (command.isVideoMode) {
                        DynamicIslandEvent.ID_VIDEO_REC
                    } else {
                        DynamicIslandEvent.ID_VOICE_REC
                    }
                    postEvent(
                        DynamicIslandEvent.Recording(
                            id = recId,
                            isVideoMode = command.isVideoMode,
                            title = command.title,
                            elapsedSeconds = 0,
                            isPaused = false
                        ),
                        makeCurrent = true
                    )
                }
            }
            is DynamicIslandEventBus.Command.PostSystemToggle -> {
                val allowed = when (command.kind) {
                    DynamicIslandAlertKind.BLUETOOTH_AUDIO,
                    DynamicIslandAlertKind.WIFI,
                    DynamicIslandAlertKind.HOTSPOT,
                    DynamicIslandAlertKind.AIRPLANE -> config.triggerConnectivity
                    DynamicIslandAlertKind.FLASHLIGHT,
                    DynamicIslandAlertKind.DND_FOCUS,
                    DynamicIslandAlertKind.SLEEP_TIMER -> config.triggerTorchDnd
                    DynamicIslandAlertKind.LOW_BATTERY,
                    DynamicIslandAlertKind.CHARGING,
                    DynamicIslandAlertKind.BATTERY_SAVER -> config.triggerBattery
                }
                if (allowed) {
                    postEvent(
                        DynamicIslandEvent.SystemAlert(
                            id = "alert_${command.kind.name.lowercase()}",
                            kind = command.kind,
                            title = command.title,
                            badgeText = command.badgeText,
                            progressFraction = command.progressFraction,
                            accentColor = command.accentColor,
                            isActive = command.isActive,
                            isLowBattery = command.kind == DynamicIslandAlertKind.LOW_BATTERY,
                            batteryPercent = command.batteryPercent
                        ),
                        makeCurrent = true
                    )
                }
            }
        }
    }

    fun postEvent(event: DynamicIslandEvent, makeCurrent: Boolean = true) {
        if (!config.enabled || !isEventCategoryEnabled(event)) return
        val wasEmpty = queue.activeEvent() == null
        queue.upsertEvent(event, makeCurrent)
        if (displayMode == DynamicIslandDisplayMode.HIDDEN || displayMode == DynamicIslandDisplayMode.DORMANT || wasEmpty) {
            displayMode = DynamicIslandDisplayMode.COMPACT
        }
        render(animateTransition = true)
        if (wasEmpty || makeCurrent) {
            springBouncePill(1.06f, 0.96f)
        }
    }

    fun removeEvent(id: String) {
        val removed = queue.removeEvent(id)
        if (!removed) return
        if (queue.activeEvent() == null) {
            displayMode = if (config.enabled && config.showIdleCutoutPill && !isHostFullscreenContentVisible) {
                DynamicIslandDisplayMode.DORMANT
            } else {
                DynamicIslandDisplayMode.HIDDEN
            }
        }
        render(animateTransition = true)
    }

    fun getQueueSnapshot(): List<DynamicIslandEvent> = queue.allEvents()

    fun getDisplayMode(): DynamicIslandDisplayMode = displayMode

    private fun isEventCategoryEnabled(event: DynamicIslandEvent): Boolean {
        return when (event) {
            is DynamicIslandEvent.Music -> config.triggerMusic
            is DynamicIslandEvent.Timer,
            is DynamicIslandEvent.Recording -> config.triggerLiveActivities
            is DynamicIslandEvent.SystemAlert -> when (event.kind) {
                DynamicIslandAlertKind.BLUETOOTH_AUDIO,
                DynamicIslandAlertKind.WIFI,
                DynamicIslandAlertKind.HOTSPOT,
                DynamicIslandAlertKind.AIRPLANE -> config.triggerConnectivity
                DynamicIslandAlertKind.FLASHLIGHT,
                DynamicIslandAlertKind.DND_FOCUS,
                DynamicIslandAlertKind.SLEEP_TIMER -> config.triggerTorchDnd
                DynamicIslandAlertKind.LOW_BATTERY,
                DynamicIslandAlertKind.CHARGING,
                DynamicIslandAlertKind.BATTERY_SAVER -> config.triggerBattery
            }
        }
    }

    private fun toggleExpandCollapse() {
        if (!config.enabled) return
        displayMode = when (displayMode) {
            DynamicIslandDisplayMode.EXPANDED -> {
                if (queue.activeEvent() != null) DynamicIslandDisplayMode.COMPACT
                else if (config.showIdleCutoutPill && !isHostFullscreenContentVisible) DynamicIslandDisplayMode.DORMANT
                else DynamicIslandDisplayMode.HIDDEN
            }
            DynamicIslandDisplayMode.COMPACT,
            DynamicIslandDisplayMode.DORMANT -> DynamicIslandDisplayMode.EXPANDED
            DynamicIslandDisplayMode.HIDDEN -> return
        }
        render(animateTransition = true)
        springBouncePill(
            targetScaleX = if (displayMode == DynamicIslandDisplayMode.EXPANDED) 1.02f else 0.97f,
            targetScaleY = if (displayMode == DynamicIslandDisplayMode.EXPANDED) 1.03f else 0.96f
        )
        onStateChanged()
    }

    private fun cycleNextEvent(reverse: Boolean = false) {
        if (queue.eventCount() <= 1) return
        if (reverse) queue.cyclePrev() else queue.cycleNext()
        render(animateTransition = true)
        SpringAnimation(binding.dynamicIslandPill, DynamicAnimation.TRANSLATION_X, 0f).apply {
            setStartVelocity(if (reverse) -900f else 900f)
            spring = SpringForce(0f).apply {
                dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY
                stiffness = SpringForce.STIFFNESS_MEDIUM
            }
            start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupGestureHandling() {
        binding.dynamicIslandPill.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touchDownX = event.rawX
                    touchDownY = event.rawY
                    touchDownTime = System.currentTimeMillis()
                    longPressTriggered = false
                    swipeConsumed = false
                    mainHandler.removeCallbacks(longPressRunnable)
                    mainHandler.postDelayed(longPressRunnable, 420L)
                    binding.dynamicIslandPill.animate()
                        .scaleX(0.96f)
                        .scaleY(0.96f)
                        .setDuration(90L)
                        .start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchDownX
                    val dy = event.rawY - touchDownY
                    if (!swipeConsumed && (abs(dx) > touchSlop * 1.4f || abs(dy) > touchSlop * 1.4f)) {
                        mainHandler.removeCallbacks(longPressRunnable)
                        if (abs(dx) > abs(dy) * 1.2f && abs(dx) > 34f * density) {
                            swipeConsumed = true
                            if (queue.eventCount() > 1) {
                                cycleNextEvent(reverse = dx < 0f)
                            } else {
                                springBouncePill(1.03f, 0.98f)
                            }
                        } else if (dy < -28f * density && abs(dy) > abs(dx)) {
                            swipeConsumed = true
                            handleSwipeUpDismissOrCollapse()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    binding.dynamicIslandPill.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
                    if (!swipeConsumed && !longPressTriggered) {
                        val elapsed = System.currentTimeMillis() - touchDownTime
                        if (elapsed < 420L) {
                            handleSingleTap()
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    binding.dynamicIslandPill.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
                    true
                }
                else -> false
            }
        }
    }

    private fun handleSingleTap() {
        if (config.tapToExpand) {
            toggleExpandCollapse()
        } else {
            val active = queue.activeEvent()
            if (active is DynamicIslandEvent.Music) {
                toggleMusicPlayback(active)
            } else if (queue.eventCount() > 1) {
                cycleNextEvent()
            } else {
                toggleExpandCollapse()
            }
        }
    }

    private fun handleSwipeUpDismissOrCollapse() {
        if (displayMode == DynamicIslandDisplayMode.EXPANDED) {
            collapseIfExpanded()
            return
        }
        val active = queue.activeEvent()
        if (active != null && active.isTransient) {
            removeEvent(active.id)
        } else if (active != null) {
            removeEvent(active.id)
        } else {
            displayMode = DynamicIslandDisplayMode.HIDDEN
            render(animateTransition = true)
        }
    }

    private fun setupInteractiveControls() {
        binding.btnExpandedMusicPlayPause.setOnClickListener {
            val music = queue.activeEvent() as? DynamicIslandEvent.Music ?: return@setOnClickListener
            toggleMusicPlayback(music)
        }
        binding.btnExpandedMusicSource.setOnClickListener {
            val music = queue.activeEvent() as? DynamicIslandEvent.Music
            if (music?.sourcePackage != null) {
                onRequestOpenApp(music.sourcePackage)
            } else {
                systemControl.openMediaOutputSettings()
            }
            collapseIfExpanded()
        }

        binding.expandedVideoZoomRuler.setOnClickListener {
            val rec = queue.activeEvent() as? DynamicIslandEvent.Recording ?: return@setOnClickListener
            val nextZoom = when (rec.zoomLabel) {
                "0.5×" -> "1×"
                "1×" -> "2×"
                else -> "0.5×"
            }
            queue.upsertEvent(rec.copy(zoomLabel = nextZoom), makeCurrent = false)
            render(animateTransition = false)
        }
        binding.btnExpandedVideoPause.setOnClickListener {
            val rec = queue.activeEvent() as? DynamicIslandEvent.Recording ?: return@setOnClickListener
            queue.upsertEvent(rec.copy(isPaused = !rec.isPaused), makeCurrent = false)
            render(animateTransition = false)
        }
        binding.btnExpandedVideoStop.setOnClickListener {
            val rec = queue.activeEvent() as? DynamicIslandEvent.Recording ?: return@setOnClickListener
            removeEvent(rec.id)
            Toast.makeText(context, R.string.di_recording_saved, Toast.LENGTH_SHORT).show()
        }

        binding.btnExpandedTimerPause.setOnClickListener {
            val timer = queue.activeEvent() as? DynamicIslandEvent.Timer ?: return@setOnClickListener
            queue.upsertEvent(timer.copy(isPaused = !timer.isPaused), makeCurrent = false)
            render(animateTransition = false)
        }
        binding.btnExpandedTimerCancel.setOnClickListener {
            val timer = queue.activeEvent() as? DynamicIslandEvent.Timer ?: return@setOnClickListener
            removeEvent(timer.id)
        }
        binding.btnExpandedTimerOpenApp.setOnClickListener {
            val timer = queue.activeEvent() as? DynamicIslandEvent.Timer
            if (timer?.targetPackage != null) {
                onRequestOpenApp(timer.targetPackage)
            } else {
                systemControl.openAlarmClock()
            }
            collapseIfExpanded()
        }

        binding.btnExpandedVoiceStop.setOnClickListener {
            val rec = queue.activeEvent() as? DynamicIslandEvent.Recording ?: return@setOnClickListener
            removeEvent(rec.id)
            Toast.makeText(context, R.string.di_recording_saved, Toast.LENGTH_SHORT).show()
        }
        binding.btnExpandedVoicePause.setOnClickListener {
            val rec = queue.activeEvent() as? DynamicIslandEvent.Recording ?: return@setOnClickListener
            queue.upsertEvent(rec.copy(isPaused = !rec.isPaused), makeCurrent = false)
            render(animateTransition = false)
        }
        binding.btnExpandedVoiceMic.setOnClickListener {
            val rec = queue.activeEvent() as? DynamicIslandEvent.Recording ?: return@setOnClickListener
            queue.upsertEvent(rec.copy(isMicMuted = !rec.isMicMuted), makeCurrent = false)
            render(animateTransition = false)
        }
        binding.btnExpandedVoiceCam.setOnClickListener {
            val rec = queue.activeEvent() as? DynamicIslandEvent.Recording ?: return@setOnClickListener
            queue.upsertEvent(rec.copy(isVideoMode = !rec.isVideoMode, isCameraOn = !rec.isCameraOn), makeCurrent = true)
            render(animateTransition = true)
        }

        binding.btnExpandedAlertDismiss.setOnClickListener {
            val alert = queue.activeEvent() as? DynamicIslandEvent.SystemAlert
            if (alert != null) {
                removeEvent(alert.id)
            } else {
                collapseIfExpanded()
            }
        }
        binding.btnExpandedAlertPrimary.setOnClickListener { handleExpandedAlertPrimary() }
        binding.btnExpandedAlertSecondary.setOnClickListener { handleExpandedAlertSecondary() }
        binding.btnIslandCycleNext.setOnClickListener { cycleNextEvent() }
    }

    private fun toggleMusicPlayback(music: DynamicIslandEvent.Music) {
        systemControl.dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        queue.upsertEvent(music.copy(isPlaying = !music.isPlaying), makeCurrent = false)
        render(animateTransition = false)
    }

    private fun handleExpandedAlertPrimary() {
        val alert = queue.activeEvent() as? DynamicIslandEvent.SystemAlert
        if (alert == null) {
            postEvent(
                DynamicIslandEvent.Timer(
                    id = DynamicIslandEvent.ID_TIMER,
                    title = context.getString(R.string.di_focus_timer_default),
                    totalSeconds = 300,
                    remainingSeconds = 300
                ),
                makeCurrent = true
            )
            displayMode = DynamicIslandDisplayMode.EXPANDED
            render(animateTransition = true)
            return
        }
        when (alert.kind) {
            DynamicIslandAlertKind.LOW_BATTERY,
            DynamicIslandAlertKind.BATTERY_SAVER -> {
                val mode = systemControl.toggleBatterySaverCycle()
                postEvent(
                    alert.copy(
                        badgeText = context.getString(mode.labelRes),
                        accentColor = 0xFFF59E0B.toInt(),
                        isLowBattery = false
                    ),
                    makeCurrent = true
                )
            }
            DynamicIslandAlertKind.FLASHLIGHT -> {
                val on = systemControl.toggleFlashlight()
                if (on != null) {
                    postEvent(alert.copy(badgeText = if (on) "On" else "Off", isActive = on), true)
                }
            }
            DynamicIslandAlertKind.DND_FOCUS -> {
                if (!systemControl.toggleDnd()) systemControl.openDndAccessSettings()
            }
            DynamicIslandAlertKind.BLUETOOTH_AUDIO -> systemControl.openBluetoothSettings()
            DynamicIslandAlertKind.WIFI -> systemControl.openWifiSystemSettings()
            else -> collapseIfExpanded()
        }
    }

    private fun handleExpandedAlertSecondary() {
        val alert = queue.activeEvent() as? DynamicIslandEvent.SystemAlert
        if (alert == null) {
            postEvent(
                DynamicIslandEvent.Recording(
                    id = DynamicIslandEvent.ID_VIDEO_REC,
                    isVideoMode = true,
                    title = context.getString(R.string.di_video_record_title)
                ),
                makeCurrent = true
            )
            displayMode = DynamicIslandDisplayMode.EXPANDED
            render(animateTransition = true)
            return
        }
        when (alert.kind) {
            DynamicIslandAlertKind.LOW_BATTERY,
            DynamicIslandAlertKind.CHARGING,
            DynamicIslandAlertKind.BATTERY_SAVER -> {
                systemControl.openBatterySettings()
                collapseIfExpanded()
            }
            else -> {
                postEvent(
                    DynamicIslandEvent.Timer(
                        id = DynamicIslandEvent.ID_TIMER,
                        title = context.getString(R.string.di_focus_timer_default),
                        totalSeconds = 300,
                        remainingSeconds = 300
                    ),
                    makeCurrent = true
                )
                collapseIfExpanded()
            }
        }
    }

    private fun render(animateTransition: Boolean) {
        if (!config.enabled || displayMode == DynamicIslandDisplayMode.HIDDEN) {
            stopDotPulse()
            binding.dynamicIslandRoot.visibility = View.GONE
            syncIslandHitDelegate()
            return
        }

        if (animateTransition) {
            val transition = TransitionSet().apply {
                ordering = TransitionSet.ORDERING_TOGETHER
                addTransition(ChangeBounds().apply {
                    duration = 280L
                    interpolator = OvershootInterpolator(0.55f)
                })
                addTransition(Fade(Fade.IN).apply { duration = 180L })
                addTransition(Fade(Fade.OUT).apply { duration = 120L })
            }
            try {
                TransitionManager.beginDelayedTransition(binding.dynamicIslandRoot, transition)
            } catch (_: Exception) {
            }
        }

        binding.dynamicIslandRoot.visibility = View.VISIBLE
        hideAllInnerGroups()

        val active = queue.activeEvent()
        val isExpanded = displayMode == DynamicIslandDisplayMode.EXPANDED
        val targetCornerDp = when {
            !isExpanded -> 99f
            active is DynamicIslandEvent.Music || (active is DynamicIslandEvent.Recording && active.isVideoMode) -> 37f
            else -> 32f
        }
        updatePillBackground(targetCornerDp)

        when {
            active == null && !isExpanded -> {
                binding.dormantGroup.visibility = View.VISIBLE
                stopDotPulse()
            }
            active == null && isExpanded -> {
                bindExpandedQuickHub()
                stopDotPulse()
            }
            active is DynamicIslandEvent.Music && !isExpanded -> {
                binding.compactMusicGroup.visibility = View.VISIBLE
                binding.compactMusicEq.setBarColor(active.accentColor)
                binding.compactMusicEq.setPlaying(active.isPlaying)
                binding.compactMusicTime.text = formatMmSs(active.elapsedSeconds)
                stopDotPulse()
            }
            active is DynamicIslandEvent.Music && isExpanded -> {
                binding.expandedMusicGroup.visibility = View.VISIBLE
                binding.expandedMusicEq.setBarColor(active.accentColor)
                binding.expandedMusicEq.setPlaying(active.isPlaying)
                binding.expandedMusicTime.text = formatMmSs(active.elapsedSeconds)
                binding.expandedMusicTitle.text = active.title
                binding.expandedMusicArtist.text = active.artist
                binding.btnExpandedMusicPlayPause.setImageResource(
                    if (active.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                )
                if (active.albumArt != null) {
                    binding.expandedMusicArtImage.setImageBitmap(active.albumArt)
                    binding.expandedMusicArtImage.setPadding(0, 0, 0, 0)
                } else {
                    binding.expandedMusicArtImage.setImageResource(R.drawable.ic_music_note)
                    val pad = (10 * density).roundToInt()
                    binding.expandedMusicArtImage.setPadding(pad, pad, pad, pad)
                }
                stopDotPulse()
            }
            active is DynamicIslandEvent.Recording && active.isVideoMode && !isExpanded -> {
                binding.compactVideoRecGroup.visibility = View.VISIBLE
                startDotPulse(binding.compactVideoDot, active.isPaused)
            }
            active is DynamicIslandEvent.Recording && active.isVideoMode && isExpanded -> {
                binding.expandedVideoRecGroup.visibility = View.VISIBLE
                binding.expandedVideoElapsed.text = formatHhMmSs(active.elapsedSeconds)
                binding.expandedVideoZoomRuler.setZoomLabel(active.zoomLabel)
                binding.btnExpandedVideoPause.setImageResource(
                    if (active.isPaused) R.drawable.ic_play else R.drawable.ic_pause
                )
                startDotPulse(binding.expandedVideoDot, active.isPaused)
            }
            active is DynamicIslandEvent.Recording && !active.isVideoMode && !isExpanded -> {
                binding.compactVoiceRecGroup.visibility = View.VISIBLE
                binding.compactVoiceTime.text = formatMmSs(active.elapsedSeconds)
                binding.compactVoiceMicIcon.setImageResource(
                    if (active.isMicMuted) R.drawable.ic_mic_off else R.drawable.ic_mic
                )
                startDotPulse(binding.compactVoiceDot, active.isPaused)
            }
            active is DynamicIslandEvent.Recording && !active.isVideoMode && isExpanded -> {
                binding.expandedVoiceRecGroup.visibility = View.VISIBLE
                binding.expandedVoiceElapsed.text = formatMmSs(active.elapsedSeconds)
                binding.expandedVoiceTitle.text = active.title
                binding.btnExpandedVoicePause.setImageResource(
                    if (active.isPaused) R.drawable.ic_play else R.drawable.ic_pause
                )
                binding.btnExpandedVoiceMic.setImageResource(
                    if (active.isMicMuted) R.drawable.ic_mic_off else R.drawable.ic_mic
                )
                binding.btnExpandedVoiceMic.background = circleFill(
                    if (active.isMicMuted) 0xFF7F1D1D.toInt() else 0xFF262A30.toInt()
                )
                binding.btnExpandedVoiceCam.background = circleFill(
                    if (active.isCameraOn) 0xFF1D4ED8.toInt() else 0xFF262A30.toInt()
                )
                startDotPulse(binding.expandedVoiceDot, active.isPaused)
            }
            active is DynamicIslandEvent.Timer && !isExpanded -> {
                binding.compactTimerGroup.visibility = View.VISIBLE
                binding.compactTimerTitle.text = active.title
                binding.compactTimerCountdown.text = formatMmSs(active.remainingSeconds)
                binding.compactTimerRing.configure(active.progressFraction, active.accentColor)
                stopDotPulse()
            }
            active is DynamicIslandEvent.Timer && isExpanded -> {
                binding.expandedTimerGroup.visibility = View.VISIBLE
                binding.expandedTimerTitle.text = active.title
                binding.expandedTimerCountdown.text = formatMmSs(active.remainingSeconds)
                binding.expandedTimerRing.configure(active.progressFraction, active.accentColor)
                binding.btnExpandedTimerPause.setImageResource(
                    if (active.isPaused) R.drawable.ic_play else R.drawable.ic_pause
                )
                stopDotPulse()
            }
            active is DynamicIslandEvent.SystemAlert && !isExpanded -> {
                bindCompactAlert(active)
                stopDotPulse()
            }
            active is DynamicIslandEvent.SystemAlert && isExpanded -> {
                bindExpandedAlert(active)
                stopDotPulse()
            }
        }

        val count = queue.eventCount()
        if (isExpanded && count > 1) {
            binding.islandMultiEventBar.visibility = View.VISIBLE
            binding.btnIslandCycleNext.text = context.getString(
                R.string.di_multi_event_fmt,
                queue.currentIndex() + 1,
                count
            )
        } else {
            binding.islandMultiEventBar.visibility = View.GONE
        }
        syncIslandHitDelegate()
        binding.dynamicIslandPill.post { syncIslandHitDelegate() }
    }

    private fun bindCompactAlert(alert: DynamicIslandEvent.SystemAlert) {
        binding.compactAlertGroup.visibility = View.VISIBLE
        binding.compactAlertIcon.setImageResource(resolveAlertIcon(alert.kind))
        binding.compactAlertIcon.setColorFilter(
            if (alert.kind == DynamicIslandAlertKind.BLUETOOTH_AUDIO) Color.WHITE else alert.accentColor
        )
        binding.compactAlertTitle.text = alert.title
        binding.compactAlertBadge.text = alert.badgeText
        binding.compactAlertBadge.setTextColor(alert.accentColor)

        if (alert.batteryPercent != null) {
            binding.compactAlertBattery.visibility = View.VISIBLE
            binding.compactAlertBattery.setBatteryState(alert.batteryPercent, alert.accentColor)
            binding.compactAlertRing.visibility = View.GONE
        } else if (alert.progressFraction != null) {
            binding.compactAlertBattery.visibility = View.GONE
            binding.compactAlertRing.visibility = View.VISIBLE
            binding.compactAlertRing.configure(alert.progressFraction, alert.accentColor)
        } else {
            binding.compactAlertBattery.visibility = View.GONE
            binding.compactAlertRing.visibility = View.GONE
        }
    }

    private fun bindExpandedAlert(alert: DynamicIslandEvent.SystemAlert) {
        binding.expandedAlertGroup.visibility = View.VISIBLE
        binding.expandedAlertIcon.setImageResource(resolveAlertIcon(alert.kind))
        binding.expandedAlertIconBadge.background = circleFill((alert.accentColor and 0x00FFFFFF) or 0x33000000)
        binding.expandedAlertTitle.text = "${alert.title} • ${alert.badgeText}"
        binding.expandedAlertSubtitle.text = when (alert.kind) {
            DynamicIslandAlertKind.LOW_BATTERY -> context.getString(R.string.di_alert_low_battery_sub)
            DynamicIslandAlertKind.BLUETOOTH_AUDIO -> context.getString(R.string.di_alert_bt_sub)
            DynamicIslandAlertKind.DND_FOCUS -> context.getString(R.string.di_alert_dnd_sub)
            else -> context.getString(R.string.di_alert_generic_sub)
        }
        binding.btnExpandedAlertPrimary.text = when (alert.kind) {
            DynamicIslandAlertKind.LOW_BATTERY,
            DynamicIslandAlertKind.BATTERY_SAVER -> context.getString(R.string.cp_tile_battery_saver)
            DynamicIslandAlertKind.FLASHLIGHT -> context.getString(R.string.cp_flashlight)
            DynamicIslandAlertKind.DND_FOCUS -> context.getString(R.string.cp_dnd)
            DynamicIslandAlertKind.BLUETOOTH_AUDIO -> context.getString(R.string.cp_bluetooth)
            DynamicIslandAlertKind.WIFI -> context.getString(R.string.cp_wifi)
            else -> context.getString(R.string.action_done)
        }
        binding.btnExpandedAlertSecondary.text = context.getString(R.string.di_start_timer_short)
    }

    private fun bindExpandedQuickHub() {
        binding.expandedAlertGroup.visibility = View.VISIBLE
        binding.expandedAlertIcon.setImageResource(R.drawable.ic_dynamic_island)
        binding.expandedAlertIconBadge.background = circleFill(0x3322C55E)
        binding.expandedAlertTitle.setText(R.string.di_hub_title)
        binding.expandedAlertSubtitle.setText(R.string.di_hub_sub)
        binding.btnExpandedAlertPrimary.setText(R.string.di_start_timer_short)
        binding.btnExpandedAlertSecondary.setText(R.string.di_start_rec_short)
    }

    private fun applyCutoutAlignment() {
        val lp = binding.dynamicIslandPill.layoutParams as? FrameLayout.LayoutParams ?: return
        val baseTopPx = lastCutoutRect?.let { rect ->
            when {
                rect.top > 0 -> rect.top
                rect.bottom > 0 -> ((rect.bottom - (34 * density).roundToInt()) / 2)
                    .coerceAtLeast((4 * density).roundToInt())
                else -> null
            }
        } ?: (lastStatusBarTopPx * 0.22f).roundToInt().coerceAtLeast((8 * density).roundToInt())
        val finalTop = (baseTopPx + (config.offsetYDp * density).roundToInt()).coerceAtLeast((4 * density).roundToInt())

        val rootW = binding.dynamicIslandRoot.width.takeIf { it > 0 }
            ?: context.resources.displayMetrics.widthPixels
        val cutoutShiftPx = lastCutoutRect?.let { rect ->
            if (rect.left > 0 && rect.right < rootW) {
                rect.centerX() - (rootW / 2)
            } else 0
        } ?: 0
        val targetTransX = cutoutShiftPx + (config.offsetXDp * density)

        if (lp.topMargin != finalTop) {
            lp.topMargin = finalTop
            binding.dynamicIslandPill.layoutParams = lp
        }
        binding.dynamicIslandPill.translationX = targetTransX
        syncIslandHitDelegate()
        binding.dynamicIslandPill.post { syncIslandHitDelegate() }
    }

    private fun syncIslandHitDelegate() {
        val root = binding.dynamicIslandRoot
        val pill = binding.dynamicIslandPill
        if (!config.enabled ||
            displayMode == DynamicIslandDisplayMode.HIDDEN ||
            root.visibility != View.VISIBLE ||
            pill.visibility != View.VISIBLE
        ) {
            root.touchDelegate = null
            ViewCompat.setSystemGestureExclusionRects(root, emptyList())
            return
        }
        val pillW = pill.width
        val pillH = pill.height
        if (pillW <= 0 || pillH <= 0) return

        val left = (pill.left + pill.translationX).roundToInt()
        val top = (pill.top + pill.translationY).roundToInt()
        val minHitPx = (48f * density).roundToInt()
        val padX = ((minHitPx - pillW) / 2).coerceAtLeast(if (isExpanded()) 0 else (6f * density).roundToInt())
        val padY = ((minHitPx - pillH) / 2).coerceAtLeast(if (isExpanded()) 0 else (6f * density).roundToInt())
        val hitRect = Rect(
            (left - padX).coerceAtLeast(0),
            (top - padY).coerceAtLeast(0),
            left + pillW + padX,
            top + pillH + padY
        )
        root.touchDelegate = if (isExpanded()) null else TouchDelegate(hitRect, pill)
        ViewCompat.setSystemGestureExclusionRects(root, listOf(hitRect))
    }

    private fun hideAllInnerGroups() {
        binding.dormantGroup.visibility = View.GONE
        binding.compactMusicGroup.visibility = View.GONE
        binding.compactVideoRecGroup.visibility = View.GONE
        binding.compactVoiceRecGroup.visibility = View.GONE
        binding.compactTimerGroup.visibility = View.GONE
        binding.compactAlertGroup.visibility = View.GONE
        binding.expandedMusicGroup.visibility = View.GONE
        binding.expandedVideoRecGroup.visibility = View.GONE
        binding.expandedTimerGroup.visibility = View.GONE
        binding.expandedVoiceRecGroup.visibility = View.GONE
        binding.expandedAlertGroup.visibility = View.GONE
    }

    private fun styleStaticSubViews() {
        updatePillBackground(99f)
        binding.dormantCameraRing.background = circleFill(0xFF141820.toInt(), 0x44FFFFFF)
        binding.dormantStatusDot.background = circleFill(0xFF22C55E.toInt())
        binding.compactMusicSourceBadge.background = circleFill(0xFF22C55E.toInt())
        binding.compactVideoDot.background = circleFill(0xFFEF4444.toInt())
        binding.compactVoiceDot.background = circleFill(0xFFEF4444.toInt())
        binding.compactVoiceBadge.background = circleFill(0xFF2563EB.toInt())
        binding.compactTimerIconBadge.background = circleFill(0xFFEA580C.toInt())

        binding.expandedMusicArtFrame.background = roundedRect(12f, 0xFF1E293B.toInt())
        binding.btnExpandedMusicPlayPause.background = circleFill(0xFF262A30.toInt())
        binding.btnExpandedMusicSource.background = circleFill(0xFF22C55E.toInt())

        binding.expandedVideoDot.background = circleFill(0xFFEF4444.toInt())
        binding.btnExpandedVideoPause.background = circleFill(0xFF262A30.toInt())
        binding.btnExpandedVideoStop.background = circleFill(0xFF3B1114.toInt())

        binding.btnExpandedTimerPause.background = circleFill(0xFF5C3C12.toInt())
        binding.btnExpandedTimerCancel.background = circleFill(0xFF383B40.toInt())

        binding.expandedVoiceDot.background = circleFill(0xFFEF4444.toInt())
        binding.btnExpandedVoiceStop.background = circleFill(0xFF3B1114.toInt())
        binding.btnExpandedVoicePause.background = circleFill(0xFF262A30.toInt())
        binding.btnExpandedVoiceMic.background = circleFill(0xFF262A30.toInt())
        binding.btnExpandedVoiceCam.background = circleFill(0xFF262A30.toInt())
        binding.expandedVoicePreviewTile.background = roundedRect(20f, 0xFF1F2937.toInt(), 0x33FFFFFF)

        binding.btnExpandedAlertDismiss.background = circleFill(0xFF262A30.toInt())
        binding.btnExpandedAlertPrimary.background = roundedRect(99f, 0xFF1D4ED8.toInt())
        binding.btnExpandedAlertSecondary.background = roundedRect(99f, 0xFF262A30.toInt())
        binding.btnIslandCycleNext.background = roundedRect(99f, 0x2238BDF8)
    }

    private fun updatePillBackground(cornerDp: Float) {
        if (lastRenderedPillRadiusDp == cornerDp) return
        lastRenderedPillRadiusDp = cornerDp
        binding.dynamicIslandPill.background = roundedRect(
            cornerDp = cornerDp,
            fillColor = 0xFF050608.toInt(),
            strokeColor = 0x33FFFFFF
        )
    }

    private fun startDotPulse(dotView: View, paused: Boolean) {
        stopDotPulse()
        if (paused) {
            dotView.alpha = 0.45f
            return
        }
        dotView.alpha = 1f
        dotPulseAnimator = ObjectAnimator.ofFloat(dotView, View.ALPHA, 1f, 0.35f).apply {
            duration = 680L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }
    }

    private fun stopDotPulse() {
        dotPulseAnimator?.cancel()
        dotPulseAnimator = null
    }

    private fun springBouncePill(targetScaleX: Float, targetScaleY: Float) {
        binding.dynamicIslandPill.scaleX = targetScaleX
        binding.dynamicIslandPill.scaleY = targetScaleY
        SpringAnimation(binding.dynamicIslandPill, DynamicAnimation.SCALE_X, 1f).apply {
            spring = SpringForce(1f).apply {
                dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY
                stiffness = SpringForce.STIFFNESS_MEDIUM
            }
            start()
        }
        SpringAnimation(binding.dynamicIslandPill, DynamicAnimation.SCALE_Y, 1f).apply {
            spring = SpringForce(1f).apply {
                dampingRatio = SpringForce.DAMPING_RATIO_MEDIUM_BOUNCY
                stiffness = SpringForce.STIFFNESS_MEDIUM
            }
            start()
        }
    }

    private fun circleFill(fillColor: Int, strokeColor: Int = Color.TRANSPARENT): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            if (strokeColor != Color.TRANSPARENT) {
                setStroke((1f * density).roundToInt().coerceAtLeast(1), strokeColor)
            }
        }
    }

    private fun roundedRect(cornerDp: Float, fillColor: Int, strokeColor: Int = Color.TRANSPARENT): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = cornerDp * density
            setColor(fillColor)
            if (strokeColor != Color.TRANSPARENT) {
                setStroke((1f * density).roundToInt().coerceAtLeast(1), strokeColor)
            }
        }
    }

    private fun resolveAlertIcon(kind: DynamicIslandAlertKind): Int = when (kind) {
        DynamicIslandAlertKind.BLUETOOTH_AUDIO -> R.drawable.ic_earbuds
        DynamicIslandAlertKind.WIFI -> R.drawable.ic_wifi
        DynamicIslandAlertKind.FLASHLIGHT -> R.drawable.ic_flashlight
        DynamicIslandAlertKind.DND_FOCUS -> R.drawable.ic_dnd
        DynamicIslandAlertKind.LOW_BATTERY,
        DynamicIslandAlertKind.CHARGING,
        DynamicIslandAlertKind.BATTERY_SAVER -> R.drawable.ic_battery
        DynamicIslandAlertKind.HOTSPOT -> R.drawable.ic_hotspot
        DynamicIslandAlertKind.AIRPLANE -> R.drawable.ic_airplane
        DynamicIslandAlertKind.SLEEP_TIMER -> R.drawable.ic_timeout
    }

    companion object {
        fun formatMmSs(totalSeconds: Int): String {
            val safe = totalSeconds.coerceAtLeast(0)
            val mins = safe / 60
            val secs = safe % 60
            return "%02d:%02d".format(mins, secs)
        }

        fun formatHhMmSs(totalSeconds: Int): String {
            val safe = totalSeconds.coerceAtLeast(0)
            val hrs = safe / 3600
            val mins = (safe % 3600) / 60
            val secs = safe % 60
            return "%02d:%02d:%02d".format(hrs, mins, secs)
        }
    }
}
