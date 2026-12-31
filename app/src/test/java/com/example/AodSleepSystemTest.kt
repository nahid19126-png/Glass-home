package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.example.data.AodRepository
import com.example.data.LauncherPreferences
import com.example.databinding.ViewAodSleepOverlayBinding
import com.example.model.AodBrightnessMode
import com.example.model.AodClockPresets
import com.example.model.AodConfig
import com.example.model.AodFingerprintStyle
import com.example.model.AodFontFamily
import com.example.model.AodMediaSnapshot
import com.example.model.AodOrientationMode
import com.example.model.AodScheduleMode
import com.example.model.AodSleepPhase
import com.example.ui.aod.AodClockDisplayView
import com.example.ui.aod.AodSleepController
import com.example.ui.aod.FloatingLockButtonController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AodSleepSystemTest {

    private lateinit var context: Context
    private lateinit var themedContext: Context
    private lateinit var aodRepo: AodRepository
    private lateinit var prefs: LauncherPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        themedContext = ContextThemeWrapper(context, R.style.Theme_GlassHome_Launcher)
        context.getSharedPreferences(AodRepository.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        aodRepo = AodRepository.getInstance(context)
        aodRepo.update { AodConfig() }
        aodRepo.updateActiveMedia(null)
        prefs = LauncherPreferences.getInstance(context)
    }

    @Test
    fun repository_persistsApplyAndSanitizesRanges_withoutTouchingHomeClockPrefs() {
        val homeClockBefore = prefs.layoutConfig.value.homeClockScale
        val homeOffsetBefore = prefs.layoutConfig.value.homeClockOffsetY

        aodRepo.applyClockPreset(AodClockPresets.ID_SCRIPT_GREEN_LIME)
        aodRepo.update {
            it.copy(
                aodFontId = AodFontFamily.SERIF_ITALIC,
                aodColorHex = "#34D399",
                aodClockSizeSp = 120f,
                aodOffsetX = -0.8f,
                aodOffsetY = 0.9f,
                aodShowDay = false,
                showMiniMusicWidgetWhenPlaying = true,
                showFingerprintCue = false,
                fingerprintStyle = AodFingerprintStyle.DOUBLE_RING,
                fingerprintColorHex = "#38BDF8",
                aodBrightnessMode = AodBrightnessMode.CUSTOM,
                aodCustomBrightness = 0.01f,
                aodScheduleMode = AodScheduleMode.SCHEDULED,
                aodScheduleStartHour = 22,
                aodScheduleStartMinute = 30,
                aodScheduleEndHour = 7,
                aodScheduleEndMinute = 0,
                aodDelayAfterSleepSeconds = 99,
                aodDurationSeconds = 1,
                aodOrientationMode = AodOrientationMode.LANDSCAPE,
                fingerprintScale = 3.5f,
                fingerprintOffsetX = -1.5f,
                fingerprintOffsetY = 2.0f,
                floatingLockEnabled = true,
                floatingLockSizeDp = 120,
                floatingLockColorHex = "#A78BFA",
                floatingLockAlpha = 0.1f,
                floatingLockSnapRight = false,
                floatingLockNormalizedY = 1.5f,
                doubleTapToSleepEnabled = false,
                lockShowSeconds = true,
                lockDateScale = 2.5f
            )
        }

        val saved = aodRepo.currentConfig
        assertEquals(AodClockPresets.ID_SCRIPT_GREEN_LIME, saved.aodStylePresetId)
        assertEquals(AodFontFamily.SERIF_ITALIC, saved.aodFontId)
        assertEquals("#34D399", saved.aodColorHex)
        assertEquals(AodConfig.MAX_CLOCK_SIZE_SP, saved.aodClockSizeSp, 0.001f)
        assertEquals(AodConfig.MIN_AOD_OFFSET, saved.aodOffsetX, 0.001f)
        assertEquals(AodConfig.MAX_AOD_OFFSET, saved.aodOffsetY, 0.001f)
        assertFalse(saved.aodShowDay)
        assertTrue(saved.showMiniMusicWidgetWhenPlaying)
        assertFalse(saved.showFingerprintCue)
        assertEquals(AodFingerprintStyle.DOUBLE_RING, saved.fingerprintStyle)
        assertEquals("#38BDF8", saved.fingerprintColorHex)
        assertEquals(AodBrightnessMode.CUSTOM, saved.aodBrightnessMode)
        assertEquals(AodConfig.MIN_CUSTOM_BRIGHTNESS, saved.aodCustomBrightness, 0.001f)
        assertEquals(AodScheduleMode.SCHEDULED, saved.aodScheduleMode)
        assertEquals(22, saved.aodScheduleStartHour)
        assertEquals(30, saved.aodScheduleStartMinute)
        assertEquals(7, saved.aodScheduleEndHour)
        assertEquals(0, saved.aodScheduleEndMinute)
        assertEquals(AodConfig.MAX_AOD_DELAY_SECONDS, saved.aodDelayAfterSleepSeconds)
        assertEquals(AodConfig.MIN_AOD_DURATION_SECONDS, saved.aodDurationSeconds)
        assertEquals(AodOrientationMode.LANDSCAPE, saved.aodOrientationMode)
        assertEquals(AodConfig.MAX_FP_SCALE, saved.fingerprintScale, 0.001f)
        assertEquals(AodConfig.MIN_FP_OFFSET_X, saved.fingerprintOffsetX, 0.001f)
        assertEquals(AodConfig.MAX_FP_OFFSET_Y, saved.fingerprintOffsetY, 0.001f)
        assertEquals(AodConfig.MAX_FLOATING_LOCK_SIZE_DP, saved.floatingLockSizeDp)
        assertEquals("#A78BFA", saved.floatingLockColorHex)
        assertEquals(AodConfig.MIN_FLOATING_LOCK_ALPHA, saved.floatingLockAlpha, 0.001f)
        assertFalse(saved.floatingLockSnapRight)
        assertEquals(AodConfig.MAX_FLOATING_LOCK_NORM_Y, saved.floatingLockNormalizedY, 0.001f)
        assertFalse(saved.doubleTapToSleepEnabled)
        assertTrue(saved.lockShowSeconds)
        assertEquals(AodConfig.MAX_LOCK_DATE_SCALE, saved.lockDateScale, 0.001f)

        // Home Screen clock settings remain completely untouched
        assertEquals(homeClockBefore, prefs.layoutConfig.value.homeClockScale, 0.0001f)
        assertEquals(homeOffsetBefore, prefs.layoutConfig.value.homeClockOffsetY, 0.0001f)
    }

    @Test
    fun scheduleWindow_handlesSameDayAndOvernightRanges() {
        val always = AodConfig(aodScheduleMode = AodScheduleMode.ALWAYS)
        assertTrue(always.isWithinSchedule(3, 15))
        assertTrue(always.isWithinSchedule(14, 0))

        val overnight = AodConfig(
            aodScheduleMode = AodScheduleMode.SCHEDULED,
            aodScheduleStartHour = 22,
            aodScheduleStartMinute = 0,
            aodScheduleEndHour = 7,
            aodScheduleEndMinute = 0
        )
        assertTrue(overnight.isWithinSchedule(22, 0))
        assertTrue(overnight.isWithinSchedule(23, 45))
        assertTrue(overnight.isWithinSchedule(2, 30))
        assertFalse(overnight.isWithinSchedule(7, 0))
        assertFalse(overnight.isWithinSchedule(14, 0))

        val daytime = AodConfig(
            aodScheduleMode = AodScheduleMode.SCHEDULED,
            aodScheduleStartHour = 8,
            aodScheduleStartMinute = 30,
            aodScheduleEndHour = 18,
            aodScheduleEndMinute = 0
        )
        assertTrue(daytime.isWithinSchedule(9, 0))
        assertFalse(daytime.isWithinSchedule(8, 29))
        assertFalse(daytime.isWithinSchedule(18, 0))
    }

    @Test
    fun floatingLockButton_computeEdgeSnap_snapsToNearestSide() {
        val (snapLeft, leftX) = FloatingLockButtonController.computeEdgeSnap(
            centerX = 200f,
            parentWidth = 1080f,
            buttonSize = 140f,
            edgeMarginPx = 28f
        )
        assertFalse(snapLeft)
        assertEquals(28f, leftX, 0.01f)

        val (snapRight, rightX) = FloatingLockButtonController.computeEdgeSnap(
            centerX = 760f,
            parentWidth = 1080f,
            buttonSize = 140f,
            edgeMarginPx = 28f
        )
        assertTrue(snapRight)
        assertEquals(912f, rightX, 0.01f)
    }

    @Test
    fun clockDisplayView_rendersAllPresetsWithoutThrowing() {
        val view = AodClockDisplayView(themedContext)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 480, 220)
        val canvas = Canvas(Bitmap.createBitmap(480, 220, Bitmap.Config.ARGB_8888))

        AodClockPresets.ALL.forEach { preset ->
            view.setCompactCardMode(false)
            view.setPreset(preset)
            view.setTime(3, 18, is24Hour = false)
            view.setSubInfo("Sun, Dec 27   25°", showCloud = true)
            view.draw(canvas)

            view.setCompactCardMode(true)
            view.draw(canvas)
        }
        assertEquals(9, AodClockPresets.ALL.size)
    }

    @Test
    fun stateMachine_sleep3sToAod6sToBlack_andSingleTapShowsFingerprintOnly() {
        aodRepo.update {
            it.copy(
                aodEnabled = true,
                aodDelayAfterSleepSeconds = 3,
                aodDurationSeconds = 6,
                aodScheduleMode = AodScheduleMode.ALWAYS
            )
        }
        val binding = ViewAodSleepOverlayBinding.inflate(LayoutInflater.from(themedContext))
        binding.root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
        )
        binding.root.layout(0, 0, 1080, 2400)

        var unlocked = false
        var openedLock = false
        val controller = AodSleepController(
            context = themedContext,
            binding = binding,
            aodRepo = aodRepo,
            prefs = prefs,
            onVisibilityChanged = {},
            onUnlocked = { unlocked = true },
            onOpenLockScreen = { openedLock = true }
        )

        // 1. Enter Sleep Mode -> pure black immediately, 3s timer pending
        controller.enterSleepMode(showAodImmediately = false)
        assertEquals(AodSleepPhase.SLEEP_BLACK, controller.phase)
        assertEquals(View.VISIBLE, binding.aodSleepRoot.visibility)
        assertTrue(controller.hasPendingTimers())

        // 2. Advance 3s -> AOD fades in
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(3, TimeUnit.SECONDS)
        assertEquals(AodSleepPhase.AOD_VISIBLE, controller.phase)
        assertEquals(View.VISIBLE, binding.aodContentContainer.visibility)
        assertEquals(View.INVISIBLE, binding.aodFingerprintContainer.visibility)

        // 3. Advance 6s -> dims back to pure black Sleep Mode
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(6, TimeUnit.SECONDS)
        assertEquals(AodSleepPhase.SLEEP_BLACK, controller.phase)

        // 4. Single tap outside fingerprint circle -> after 280ms disambiguation shows ONLY fingerprint indicator
        val now = SystemClock.uptimeMillis()
        dispatchTap(binding.aodSleepRoot, 200f, 300f, now)
        assertTrue(controller.hasPendingTimers())
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS)

        assertEquals(AodSleepPhase.FINGERPRINT_WAKE_CUE, controller.phase)
        assertEquals(View.GONE, binding.aodContentContainer.visibility)
        assertEquals(View.VISIBLE, binding.aodFingerprintContainer.visibility)
        assertFalse(unlocked)
        assertFalse(openedLock)

        // 5. Lifecycle timer cleanup cancels all pending runnables cleanly
        controller.cancelAllTimers()
        assertFalse(controller.hasPendingTimers())
        controller.release()
    }

    @Test
    fun gestures_doubleTapAndSwipeUp_openLockScreen() {
        aodRepo.update {
            it.copy(
                aodEnabled = true,
                aodDelayAfterSleepSeconds = 3,
                aodDurationSeconds = 6,
                aodScheduleMode = AodScheduleMode.ALWAYS
            )
        }
        val binding = inflateOverlayBinding()

        var unlocked = false
        var lockOpenedCount = 0
        val controller = AodSleepController(
            context = themedContext,
            binding = binding,
            aodRepo = aodRepo,
            prefs = prefs,
            onVisibilityChanged = {},
            onUnlocked = { unlocked = true },
            onOpenLockScreen = { lockOpenedCount++ }
        )

        // Double-tap outside FP zone -> opens Lock Screen
        controller.enterSleepMode(showAodImmediately = true)
        val t1 = SystemClock.uptimeMillis()
        dispatchTap(binding.aodSleepRoot, 220f, 340f, t1)
        dispatchTap(binding.aodSleepRoot, 220f, 340f, t1 + 120L)
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
        assertEquals(1, lockOpenedCount)
        assertFalse(unlocked)
        assertEquals(AodSleepPhase.AWAKE, controller.phase)

        // Swipe-up outside FP zone -> opens Lock Screen
        controller.enterSleepMode(showAodImmediately = true)
        val t2 = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t2, t2, MotionEvent.ACTION_DOWN, 300f, 900f, 0)
        val up = MotionEvent.obtain(t2, t2 + 120L, MotionEvent.ACTION_UP, 300f, 300f, 0)
        binding.aodSleepRoot.dispatchTouchEvent(down)
        binding.aodSleepRoot.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(400, TimeUnit.MILLISECONDS)
        assertEquals(2, lockOpenedCount)
        assertFalse(unlocked)
        assertEquals(AodSleepPhase.AWAKE, controller.phase)

        controller.release()
    }

    @Test
    fun musicWidget_autoHidesWhenIdleAndShowsWhenPlaying() {
        aodRepo.update {
            it.copy(
                aodEnabled = true,
                showMiniMusicWidgetWhenPlaying = true,
                aodScheduleMode = AodScheduleMode.ALWAYS
            )
        }
        val binding = inflateOverlayBinding()
        val controller = AodSleepController(
            context = themedContext,
            binding = binding,
            aodRepo = aodRepo,
            prefs = prefs,
            onVisibilityChanged = {},
            onUnlocked = {}
        )

        // Idle -> hidden
        controller.enterSleepMode(showAodImmediately = true)
        assertEquals(View.GONE, binding.aodMusicWidgetRow.visibility)

        // Playing -> visible with title & artist
        aodRepo.updateActiveMedia(AodMediaSnapshot(title = "Midnight City", artist = "M83", isPlaying = true))
        controller.refreshMediaIfActive()
        assertEquals(View.VISIBLE, binding.aodMusicWidgetRow.visibility)
        assertTrue(binding.aodMusicTrackText.text.toString().contains("Midnight City"))

        // Paused/cleared -> hidden again
        aodRepo.updateActiveMedia(AodMediaSnapshot(title = "Midnight City", artist = "M83", isPlaying = false))
        controller.refreshMediaIfActive()
        assertEquals(View.GONE, binding.aodMusicWidgetRow.visibility)

        controller.release()
    }

    private fun inflateOverlayBinding(): ViewAodSleepOverlayBinding {
        return ViewAodSleepOverlayBinding.inflate(LayoutInflater.from(themedContext)).also { b ->
            b.root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY)
            )
            b.root.layout(0, 0, 1080, 2400)
        }
    }

    private fun dispatchTap(target: View, x: Float, y: Float, timeMs: Long) {
        val down = MotionEvent.obtain(timeMs, timeMs, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(timeMs, timeMs + 40L, MotionEvent.ACTION_UP, x, y, 0)
        target.dispatchTouchEvent(down)
        target.dispatchTouchEvent(up)
        down.recycle()
        up.recycle()
    }
}
