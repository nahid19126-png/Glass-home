package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.example.data.AutoDepthWallpaperRepository
import com.example.model.AutoDepthWallpaperState
import com.example.model.DepthSegmentationResult
import com.example.model.DepthWallpaperMeta
import com.example.model.LockDepthGeometryMath
import com.example.ui.depth.MlKitSubjectSegmenter
import com.example.ui.depth.SubjectSegmentationEngine
import com.example.ui.glass.WallpaperParallaxController
import kotlinx.coroutines.test.runTest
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutoDepthWallpaperTest {

    private lateinit var context: Context
    private lateinit var tempCacheDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempCacheDir = File(context.cacheDir, "test_depth_wallpapers_${System.nanoTime()}").apply {
            mkdirs()
        }
        context.getSharedPreferences("test_auto_depth_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun createSolidBitmap(w: Int, h: Int, color: Int): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun createCenteredSubjectBitmap(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.TRANSPARENT)
        for (y in h / 4 until (h * 3) / 4) {
            for (x in w / 4 until (w * 3) / 4) {
                bmp.setPixel(x, y, Color.argb(255, 220, 120, 80))
            }
        }
        return bmp
    }

    @Test
    fun generateAndCache_writesOriginalSubjectAndMeta_andNeverReSegmentsOnLoad() = runTest {
        var segmentationCalls = 0
        val fakeEngine = object : SubjectSegmentationEngine {
            override suspend fun segment(source: Bitmap, onStatus: (String) -> Unit): DepthSegmentationResult {
                segmentationCalls++
                onStatus("Separating subject cutout…")
                return DepthSegmentationResult.Success(
                    subjectBitmap = createCenteredSubjectBitmap(source.width, source.height),
                    coverageFraction = 0.25f
                )
            }
        }

        val repo = AutoDepthWallpaperRepository(
            context = context,
            prefsName = "test_auto_depth_prefs",
            rootDirOverride = tempCacheDir,
            segmentationEngine = fakeEngine
        )

        val source = createSolidBitmap(120, 160, Color.rgb(30, 80, 150))
        val saved = repo.generateAndSaveFromBitmap(source, targetLock = true, targetHome = true)

        assertEquals(1, segmentationCalls)
        assertTrue(saved.depthEnabled)
        assertTrue(saved.hasSubject)
        assertTrue(saved.applyToLockScreen)
        assertTrue(saved.applyToHomeScreen)
        assertNotNull(saved.wallpaperId)

        val dir = repo.getWallpaperDir(saved.wallpaperId!!)
        assertTrue(File(dir, saved.originalFileName).exists())
        assertTrue(File(dir, AutoDepthWallpaperRepository.SUBJECT_FILE_NAME).exists())
        val metaFile = File(dir, AutoDepthWallpaperRepository.META_FILE_NAME)
        assertTrue(metaFile.exists())

        val parsedMeta = DepthWallpaperMeta.fromJsonString(metaFile.readText())
        assertNotNull(parsedMeta)
        assertTrue(parsedMeta!!.hasSubject)
        assertTrue(parsedMeta.depthEnabled)
        assertTrue(parsedMeta.parallaxEnabled)
        assertTrue(parsedMeta.applyToLockScreen)
        assertTrue(parsedMeta.applyToHomeScreen)

        // Loading cached bitmaps repeatedly (unlock / page swipe) MUST never call segmenter again.
        repeat(4) {
            val cached = repo.loadCachedBitmaps(saved.wallpaperId)
            assertNotNull(cached?.original)
            assertNotNull(cached?.subject)
        }
        assertEquals(1, segmentationCalls)
    }

    @Test
    fun noSubjectFallback_disablesDepthAndEmitsConciseNotice() = runTest {
        val noSubjectEngine = object : SubjectSegmentationEngine {
            override suspend fun segment(source: Bitmap, onStatus: (String) -> Unit): DepthSegmentationResult {
                return DepthSegmentationResult.NoSubject("No clear subject detected", 0.0f)
            }
        }

        val repo = AutoDepthWallpaperRepository(
            context = context,
            prefsName = "test_auto_depth_prefs",
            rootDirOverride = tempCacheDir,
            segmentationEngine = noSubjectEngine
        )

        val state = repo.generateAndSaveFromBitmap(createSolidBitmap(80, 120, Color.GRAY))
        assertNotNull(state.wallpaperId)
        assertFalse(state.hasSubject)
        assertFalse(state.depthEnabled)
        assertEquals(AutoDepthWallpaperRepository.MSG_NO_SUBJECT_FALLBACK, repo.lastNotice.value)
        assertFalse(File(repo.getWallpaperDir(state.wallpaperId!!), AutoDepthWallpaperRepository.SUBJECT_FILE_NAME).exists())
    }

    @Test
    fun segmenterErrorFallback_disablesDepthAndEmitsNotice() = runTest {
        val errorEngine = object : SubjectSegmentationEngine {
            override suspend fun segment(source: Bitmap, onStatus: (String) -> Unit): DepthSegmentationResult {
                return DepthSegmentationResult.Error("On-device subject model unavailable")
            }
        }

        val repo = AutoDepthWallpaperRepository(
            context = context,
            prefsName = "test_auto_depth_prefs",
            rootDirOverride = tempCacheDir,
            segmentationEngine = errorEngine
        )

        val state = repo.generateAndSaveFromBitmap(createSolidBitmap(80, 120, Color.BLACK))
        assertNotNull(state.wallpaperId)
        assertFalse(state.hasSubject)
        assertFalse(state.depthEnabled)
        assertEquals("On-device subject model unavailable", repo.lastNotice.value)
    }

    @Test
    fun removeDepthAndRevert_cleanupCacheAndMeta() = runTest {
        val fakeEngine = object : SubjectSegmentationEngine {
            override suspend fun segment(source: Bitmap, onStatus: (String) -> Unit): DepthSegmentationResult {
                return DepthSegmentationResult.Success(createCenteredSubjectBitmap(source.width, source.height), 0.25f)
            }
        }
        val repo = AutoDepthWallpaperRepository(
            context = context,
            prefsName = "test_auto_depth_prefs",
            rootDirOverride = tempCacheDir,
            segmentationEngine = fakeEngine
        )

        val first = repo.generateAndSaveFromBitmap(createSolidBitmap(80, 120, Color.BLUE))
        val firstDir = repo.getWallpaperDir(first.wallpaperId!!)
        assertTrue(firstDir.exists())

        val second = repo.generateAndSaveFromBitmap(createSolidBitmap(80, 120, Color.GREEN))
        val secondDir = repo.getWallpaperDir(second.wallpaperId!!)
        assertTrue(secondDir.exists())
        // Stale first cache directory must be automatically cleaned up.
        assertFalse(firstDir.exists())

        val withoutDepth = repo.removeDepth()
        assertFalse(withoutDepth.depthEnabled)
        assertFalse(withoutDepth.hasSubject)
        assertNotNull(withoutDepth.wallpaperId)
        assertFalse(File(secondDir, AutoDepthWallpaperRepository.SUBJECT_FILE_NAME).exists())
        assertTrue(File(secondDir, withoutDepth.originalFileName).exists())

        val reverted = repo.revertToNormalWallpaper()
        assertNull(reverted.wallpaperId)
        assertFalse(reverted.depthEnabled)
        assertFalse(secondDir.exists())
    }

    @Test
    fun twoWayLiveDraftSync_updatesPreviewBeforeApply_andPersistsOnApply() = runTest {
        val fakeEngine = object : SubjectSegmentationEngine {
            override suspend fun segment(source: Bitmap, onStatus: (String) -> Unit): DepthSegmentationResult {
                return DepthSegmentationResult.Success(createCenteredSubjectBitmap(source.width, source.height), 0.25f)
            }
        }
        val repo = AutoDepthWallpaperRepository(
            context = context,
            prefsName = "test_auto_depth_prefs",
            rootDirOverride = tempCacheDir,
            segmentationEngine = fakeEngine
        )
        val saved = repo.generateAndSaveFromBitmap(createSolidBitmap(80, 120, Color.CYAN))

        // Simulate edit from Settings UI
        repo.updateLiveDraft {
            it.copy(clockScale = 1.25f, clockOffsetY = 0.08f, parallaxEnabled = false, applyToHomeScreen = false)
        }
        assertEquals(1.25f, repo.livePreviewState.value.clockScale, 0.001f)
        assertEquals(0.08f, repo.livePreviewState.value.clockOffsetY, 0.001f)
        assertFalse(repo.livePreviewState.value.parallaxEnabled)
        // Committed state not overwritten until Apply
        assertEquals(1.0f, repo.state.value.clockScale, 0.001f)

        // Apply commits & writes meta.json
        val committed = repo.applyLiveDraft()
        assertEquals(1.25f, committed.clockScale, 0.001f)
        assertEquals(0.08f, committed.clockOffsetY, 0.001f)
        assertFalse(committed.parallaxEnabled)
        assertFalse(committed.applyToHomeScreen)

        val meta = repo.readMeta(saved.wallpaperId!!)
        assertNotNull(meta)
        assertEquals(1.25f, meta!!.clockScale, 0.001f)
        assertFalse(meta.parallaxEnabled)
        assertFalse(meta.applyToHomeScreen)

        // Discard restores committed state
        repo.updateLiveDraft { it.copy(clockScale = 0.70f) }
        repo.discardLiveDraft()
        assertEquals(1.25f, repo.livePreviewState.value.clockScale, 0.001f)
    }

    @Test
    fun alphaCoverage_rejectsEmptyAndFullOpaque_acceptsCenteredSubject() {
        val empty = createSolidBitmap(64, 64, Color.TRANSPARENT)
        val full = createSolidBitmap(64, 64, Color.RED)
        val subject = createCenteredSubjectBitmap(64, 64)

        assertTrue(MlKitSubjectSegmenter.evaluateAlphaCoverage(empty) < MlKitSubjectSegmenter.MIN_SUBJECT_COVERAGE)
        assertTrue(MlKitSubjectSegmenter.evaluateAlphaCoverage(full) > MlKitSubjectSegmenter.MAX_SUBJECT_COVERAGE)
        val mid = MlKitSubjectSegmenter.evaluateAlphaCoverage(subject)
        assertTrue(mid in MlKitSubjectSegmenter.MIN_SUBJECT_COVERAGE..MlKitSubjectSegmenter.MAX_SUBJECT_COVERAGE)
    }

    @Test
    fun parallaxPageScrollAndZOrderInvariants_arePreserved() {
        assertEquals(1f, WallpaperParallaxController.computePageScrollNorm(0, 2), 0.001f)
        assertEquals(0f, WallpaperParallaxController.computePageScrollNorm(1, 2), 0.001f)
        assertEquals(-1f, WallpaperParallaxController.computePageScrollNorm(2, 2), 0.001f)
        assertEquals(0f, WallpaperParallaxController.computePageScrollNorm(0, 0), 0.001f)

        val offsets = WallpaperParallaxController.computeLayerOffsetsPx(1f, 0f, 1f, 2f)
        assertTrue(offsets.farX < offsets.midX && offsets.midX < offsets.foreX)

        // Verify Lock Screen Z-order constants: Background < Clock < Subject < UI < Dock/FP
        assertTrue(LockDepthGeometryMath.Z_WALLPAPER_BACKGROUND_DP < LockDepthGeometryMath.Z_MINUTE_CLOCK_OR_COMBINED_DP)
        assertTrue(LockDepthGeometryMath.Z_MINUTE_CLOCK_OR_COMBINED_DP < LockDepthGeometryMath.Z_FOREGROUND_SUBJECT_DP)
        assertTrue(LockDepthGeometryMath.Z_FOREGROUND_SUBJECT_DP < LockDepthGeometryMath.Z_LOCK_FOREGROUND_UI_DP)
        assertTrue(LockDepthGeometryMath.Z_LOCK_FOREGROUND_UI_DP < LockDepthGeometryMath.Z_LOCK_BOTTOM_DOCK_AND_FP_DP)

        // Verify Home Screen XML layout keeps foreground subject non-interactive below Home workspace
        val themedContext = android.view.ContextThemeWrapper(context, R.style.Theme_GlassHome_Launcher)
        val layoutInflater = android.view.LayoutInflater.from(themedContext)
        val homeRoot = layoutInflater.inflate(R.layout.activity_main, null)
        val bg = homeRoot.findViewById<View>(R.id.wallpaperParallaxContainer)
        val clock = homeRoot.findViewById<View>(R.id.homeTopBar)
        val subject = homeRoot.findViewById<View>(R.id.wallpaperForeDepthContainer)
        val workspace = homeRoot.findViewById<View>(R.id.homeWorkspace)
        assertTrue(bg.elevation < clock.elevation)
        assertTrue(clock.elevation < subject.elevation)
        assertTrue(subject.elevation < workspace.elevation)
        assertFalse(subject.isClickable)
        assertFalse(subject.isFocusable)
    }

    @Test
    fun stateHelper_flagsActiveTargetsCorrectly() {
        val state = AutoDepthWallpaperState(
            depthEnabled = true,
            applyToLockScreen = true,
            applyToHomeScreen = false,
            wallpaperId = "dw_123",
            hasSubject = true
        )
        assertTrue(state.isDepthActiveForLock)
        assertFalse(state.isDepthActiveForHome)
        assertTrue(state.isCustomWallpaperActiveForLock)
        assertFalse(state.isCustomWallpaperActiveForHome)
    }
}
