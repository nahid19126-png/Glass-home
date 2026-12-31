package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.data.LauncherPreferences
import com.example.model.RecentsAnimationSpeed
import com.example.model.RecentsConfig
import com.example.model.RecentsLayoutMode
import com.example.model.RecentsNavMode
import com.example.model.RecentsPreviewMode
import com.example.ui.recents.RecentsBlurCardDrawable
import com.example.ui.recents.RecentsSnapshotStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoexistenceRecentsTest {

    private lateinit var context: Context
    private lateinit var prefs: LauncherPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        RecentsSnapshotStore.clear(context)
        prefs = LauncherPreferences.getInstance(context)
        prefs.updateRecentsConfig { RecentsConfig() }
        prefs.clearRecentApps()
    }

    @Test
    fun config_privacyByDefault_andSanitizesLimitsAndSpeed() {
        val def = RecentsConfig()
        assertFalse(def.coexistenceOverlayEnabled)
        assertEquals(RecentsNavMode.THREE_BUTTON, def.navMode)
        assertEquals(3, def.realThumbnailLimit)
        assertFalse(def.canCapturePackage("com.whatsapp"))

        val allowed = def.copy(captureAllowedPackages = setOf("com.example.allowed"))
        assertTrue(allowed.canCapturePackage("com.example.allowed"))
        assertFalse(allowed.canCapturePackage("com.example.blocked"))

        val allBlur = allowed.copy(previewMode = RecentsPreviewMode.ALL_BLURRED)
        assertFalse(allBlur.canCapturePackage("com.example.allowed"))

        val clamped = def.copy(realThumbnailLimit = 99, gestureLineOffsetBottomDp = 2).sanitized()
        assertEquals(5, clamped.realThumbnailLimit)
        assertEquals(16, clamped.gestureLineOffsetBottomDp)

        val fast = def.copy(animationSpeed = RecentsAnimationSpeed.FAST)
        val smooth = def.copy(animationSpeed = RecentsAnimationSpeed.SMOOTH)
        assertTrue(fast.durationMs(200L) < smooth.durationMs(200L))
    }

    @Test
    fun preferences_persistsCoexistenceSettingsAndExternalRecentApp() {
        prefs.updateRecentsConfig {
            it.copy(
                layoutMode = RecentsLayoutMode.SLIDE,
                coexistenceOverlayEnabled = true,
                navMode = RecentsNavMode.GESTURE_LINE,
                realThumbnailLimit = 5,
                animationSpeed = RecentsAnimationSpeed.FAST,
                gestureLineOffsetBottomDp = 42,
                captureAllowedPackages = setOf("com.google.android.youtube")
            )
        }
        val saved = prefs.recentsConfig.value
        assertEquals(RecentsLayoutMode.SLIDE, saved.layoutMode)
        assertTrue(saved.coexistenceOverlayEnabled)
        assertEquals(RecentsNavMode.GESTURE_LINE, saved.navMode)
        assertEquals(5, saved.realThumbnailLimit)
        assertEquals(RecentsAnimationSpeed.FAST, saved.animationSpeed)
        assertEquals(42, saved.gestureLineOffsetBottomDp)
        assertTrue("com.google.android.youtube" in saved.captureAllowedPackages)

        prefs.toggleCaptureAllowedPackage("com.facebook.katana", true)
        assertTrue("com.facebook.katana" in prefs.recentsConfig.value.captureAllowedPackages)
        prefs.toggleCaptureAllowedPackage("com.facebook.katana", false)
        assertFalse("com.facebook.katana" in prefs.recentsConfig.value.captureAllowedPackages)

        prefs.recordExternalRecentApp("com.google.android.youtube", "YouTube")
        assertEquals("com.google.android.youtube", prefs.recentApps.value.first().packageName)
    }

    @Test
    fun snapshotStore_enforces3To5EvictionAndDeletesOldestFiles() {
        val sample = createColoredBitmap(Color.rgb(40, 120, 220))
        listOf("pkg.one", "pkg.two", "pkg.three", "pkg.four", "pkg.five").forEach { pkg ->
            assertTrue(RecentsSnapshotStore.putThumbnail(context, pkg, sample, maxRealThumbnails = 3))
        }
        sample.recycle()

        // Only 3 newest remain on disk
        assertEquals(3, RecentsSnapshotStore.getCachedFileCount(context))
        assertFalse(RecentsSnapshotStore.hasDiskThumbnail(context, "pkg.one"))
        assertFalse(RecentsSnapshotStore.hasDiskThumbnail(context, "pkg.two"))
        assertTrue(RecentsSnapshotStore.hasDiskThumbnail(context, "pkg.three"))
        assertTrue(RecentsSnapshotStore.hasDiskThumbnail(context, "pkg.four"))
        assertTrue(RecentsSnapshotStore.hasDiskThumbnail(context, "pkg.five"))

        // Lazy decode works for retained package
        assertNotNull(RecentsSnapshotStore.get(context, "pkg.five"))
        assertNull(RecentsSnapshotStore.get(context, "pkg.one"))

        // Expanding to 5 and shrinking to 3 evicts oldest cleanly
        val extra = createColoredBitmap(Color.rgb(20, 180, 90))
        assertTrue(RecentsSnapshotStore.putThumbnail(context, "pkg.a", extra, maxRealThumbnails = 5))
        assertTrue(RecentsSnapshotStore.putThumbnail(context, "pkg.b", extra, maxRealThumbnails = 5))
        extra.recycle()
        assertEquals(5, RecentsSnapshotStore.getCachedFileCount(context))

        RecentsSnapshotStore.enforceLimit(context, 3)
        assertEquals(3, RecentsSnapshotStore.getCachedFileCount(context))
    }

    @Test
    fun snapshotStore_rejectsBlankBlackSecureBitmap_andClearWipesDisk() {
        val black = createColoredBitmap(Color.BLACK)
        assertTrue(RecentsSnapshotStore.isBlankOrSecureBitmap(black))
        assertFalse(RecentsSnapshotStore.putThumbnail(context, "com.bank.secure", black, maxRealThumbnails = 3))
        assertEquals(0, RecentsSnapshotStore.getCachedFileCount(context))
        black.recycle()

        val real = createColoredBitmap(Color.rgb(220, 60, 60))
        assertFalse(RecentsSnapshotStore.isBlankOrSecureBitmap(real))
        assertTrue(RecentsSnapshotStore.putThumbnail(context, "com.google.android.youtube", real, maxRealThumbnails = 3))
        real.recycle()
        assertEquals(1, RecentsSnapshotStore.getCachedFileCount(context))

        // Clear All deletes all saved files from filesDir/recents_cache/
        RecentsSnapshotStore.clear(context)
        assertEquals(0, RecentsSnapshotStore.getCachedFileCount(context))
        assertNull(RecentsSnapshotStore.get(context, "com.google.android.youtube"))
    }

    @Test
    fun blurCardDrawable_assignsDistinctColorPalettes() {
        val fb = RecentsBlurCardDrawable.resolveColorPalette("com.facebook.katana", "Facebook")
        val yt = RecentsBlurCardDrawable.resolveColorPalette("com.google.android.youtube", "YouTube")
        val wa = RecentsBlurCardDrawable.resolveColorPalette("com.whatsapp", "WhatsApp")
        assertTrue(fb.mid != yt.mid)
        assertTrue(yt.mid != wa.mid)
        assertTrue(fb.mid != wa.mid)

        val drawable = RecentsBlurCardDrawable(context, "com.whatsapp", "WhatsApp")
        drawable.setBounds(0, 0, 240, 420)
        val bmp = Bitmap.createBitmap(240, 420, Bitmap.Config.ARGB_8888)
        drawable.draw(Canvas(bmp))
        bmp.recycle()
    }

    private fun createColoredBitmap(color: Int): Bitmap {
        val bmp = Bitmap.createBitmap(200, 320, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        return bmp
    }
}
