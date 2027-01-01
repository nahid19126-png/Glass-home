package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import androidx.test.core.app.ApplicationProvider
import com.example.data.AodRepository
import com.example.data.LauncherPreferences
import com.example.model.LockClockToneMath
import com.example.model.LockClockTonePreset
import com.example.model.LockScreenCollectionPreset
import com.example.model.LockWidgetStripVariant
import com.example.ui.launcher.MainActivity
import com.example.ui.lockscreen.GlassmorphicDepthClockView
import com.google.android.material.materialswitch.MaterialSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HyperOsDepthLockScreenTest {

    private lateinit var context: Context
    private lateinit var prefs: LauncherPreferences
    private lateinit var aodRepo: AodRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()
        aodRepo = AodRepository.getInstance(context)
        aodRepo.update { it.copy(lockWidgetStripEnabled = true) }
    }

    @Test
    fun toneMath_resolvesLightMidDarkAndAutoLuminance() {
        val selected = 0xFF60A5FA.toInt()
        assertEquals(
            LockClockToneMath.TINT_LIGHT,
            LockClockToneMath.resolveTintColor(LockClockTonePreset.LIGHT, selected, 0.9f)
        )
        assertEquals(
            selected,
            LockClockToneMath.resolveTintColor(LockClockTonePreset.MID, selected, 0.1f)
        )
        assertEquals(
            LockClockToneMath.TINT_DARK,
            LockClockToneMath.resolveTintColor(LockClockTonePreset.DARK, selected, 0.1f)
        )
        assertEquals(
            LockClockToneMath.TINT_DARK,
            LockClockToneMath.resolveTintColor(LockClockTonePreset.AUTO, selected, 0.85f)
        )
        assertEquals(
            LockClockToneMath.TINT_LIGHT,
            LockClockToneMath.resolveTintColor(LockClockTonePreset.AUTO, selected, 0.15f)
        )
        assertEquals(
            selected,
            LockClockToneMath.resolveTintColor(LockClockTonePreset.AUTO, selected, 0.50f)
        )

        val brightBmp = Bitmap.createBitmap(64, 128, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
        }
        val darkBmp = Bitmap.createBitmap(64, 128, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.BLACK)
        }
        assertTrue(LockClockToneMath.sampleUpperBandLuminance(brightBmp) > 0.85f)
        assertTrue(LockClockToneMath.sampleUpperBandLuminance(darkBmp) < 0.15f)
        brightBmp.recycle()
        darkBmp.recycle()
    }

    @Test
    fun preset_clampsAndPersistsHyperOsFieldsAcrossReload() {
        val active = prefs.getActiveLockCollection()
        val updated = active.copy(
            clockHeightStretch = 2.4f, // clamped to 1.65f
            clockTonePreset = LockClockTonePreset.DARK,
            clockOutlineEnabled = false,
            shortcutsSwapped = true,
            shortcutScale = 0.2f, // clamped to 0.82f
            widgetStripVariant = LockWidgetStripVariant.WEATHER_AND_BATTERY
        )
        prefs.updateLockCollectionPreset(updated)

        val saved = prefs.getActiveLockCollection()
        assertEquals(LockScreenCollectionPreset.MAX_CLOCK_HEIGHT_STRETCH, saved.clockHeightStretch, 0.001f)
        assertEquals(LockClockTonePreset.DARK, saved.clockTonePreset)
        assertFalse(saved.clockOutlineEnabled)
        assertTrue(saved.shortcutsSwapped)
        assertEquals(LockScreenCollectionPreset.MIN_SHORTCUT_SCALE, saved.shortcutScale, 0.001f)
        assertEquals(LockWidgetStripVariant.WEATHER_AND_BATTERY, saved.widgetStripVariant)
    }

    @Test
    fun lockScreenEditor_livePreview_quickEditBar_gravitySync_shortcutsAndCancelRollback() {
        val intent = android.content.Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_SHOW_LOCK_SCREEN, true)
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
        val activity = controller.get()
        shadowOf(Looper.getMainLooper()).idle()

        val quickEditBar = activity.findViewById<View>(R.id.btnLockQuickEditBar)
        val sheet = activity.findViewById<View>(R.id.lockFontColorSheet)
        assertEquals(View.VISIBLE, quickEditBar.visibility)
        assertEquals(View.GONE, sheet.visibility)

        // Open editor via bottom quick edit bar
        quickEditBar.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, sheet.visibility)
        assertEquals(View.GONE, quickEditBar.visibility)

        // Tone preset + outline toggle live preview
        val clockView = activity.findViewById<GlassmorphicDepthClockView>(R.id.lockDepthClockView)
        activity.findViewById<View>(R.id.tabLockToneDark).performClick()
        val outlineSwitch = activity.findViewById<MaterialSwitch>(R.id.switchLockClockOutline)
        outlineSwitch.isChecked = false
        assertFalse(clockView.isOutlineEnabled())

        // Shortcut swap live reorders children in bottom bar
        val bar = activity.findViewById<LinearLayout>(R.id.lockBottomShortcutsBar)
        val firstBefore = bar.getChildAt(0).id
        activity.findViewById<View>(R.id.btnLockSwapShortcuts).performClick()
        val firstAfter = bar.getChildAt(0).id
        assertNotEquals(firstBefore, firstAfter)

        // Widget strip swap cycles to WEATHER_AND_BATTERY
        val weatherCard = activity.findViewById<View>(R.id.lockWeatherWidgetCard)
        assertEquals(View.GONE, weatherCard.visibility)
        activity.findViewById<View>(R.id.btnLockSwapWidgetStrip).performClick()
        assertEquals(View.VISIBLE, weatherCard.visibility)

        // 3D Gravity / Parallax two-way sync with LauncherPreferences.layoutConfig
        val gravitySwitch = activity.findViewById<MaterialSwitch>(R.id.switchLockGravityParallax)
        gravitySwitch.isChecked = false
        assertFalse(prefs.layoutConfig.value.wallpaperParallaxEnabled)

        // Widget strip toggle syncs live with AodRepository, Cancel rolls back draft
        val widgetSwitch = activity.findViewById<MaterialSwitch>(R.id.switchLockWidgetStrip)
        widgetSwitch.isChecked = false
        assertFalse(aodRepo.currentConfig.lockWidgetStripEnabled)

        activity.findViewById<View>(R.id.btnLockEditCancel).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, sheet.visibility)
        assertEquals(View.VISIBLE, quickEditBar.visibility)
        assertTrue(aodRepo.currentConfig.lockWidgetStripEnabled)
        assertEquals(firstBefore, bar.getChildAt(0).id)

        // Re-open, apply changes, tap Done -> persisted
        quickEditBar.performClick()
        activity.findViewById<View>(R.id.tabLockToneLight).performClick()
        activity.findViewById<View>(R.id.btnLockSwapShortcuts).performClick()
        activity.findViewById<View>(R.id.btnLockSwapWidgetStrip).performClick()
        activity.findViewById<View>(R.id.btnLockEditDone).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val saved = prefs.getActiveLockCollection()
        assertEquals(LockClockTonePreset.LIGHT, saved.clockTonePreset)
        assertTrue(saved.shortcutsSwapped)
        assertEquals(LockWidgetStripVariant.WEATHER_AND_BATTERY, saved.widgetStripVariant)

        // Pause & Destroy complete cleanly without crashes
        controller.pause().destroy()
    }
}
