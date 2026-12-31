package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import com.example.model.AutoDepthProcessingState
import com.example.model.AutoDepthWallpaperState
import com.example.model.CachedDepthBitmaps
import com.example.model.DepthSegmentationResult
import com.example.model.DepthWallpaperMeta
import com.example.ui.depth.MlKitSubjectSegmenter
import com.example.ui.depth.SubjectSegmentationEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Single source of truth for offline Auto 3-Layer Depth Wallpapers.
 *
 * - Persists state in SharedPreferences + `filesDir/depth_wallpapers/<wallpaperId>/meta.json`
 * - Caches `original.webp` (or `.jpg` fallback) and `subject.png` under app-internal storage
 * - NEVER re-runs segmentation on unlock, resume, or page swipe
 * - Shares live draft preview state two-way between Launcher Settings and Lock Screen Customize
 */
class AutoDepthWallpaperRepository internal constructor(
    context: Context,
    private val prefsName: String = PREFS_NAME,
    private val rootDirOverride: File? = null,
    private var segmentationEngine: SubjectSegmentationEngine = MlKitSubjectSegmenter()
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(readPersistedState())
    val state: StateFlow<AutoDepthWallpaperState> = _state.asStateFlow()

    private val _livePreviewState = MutableStateFlow(_state.value)
    val livePreviewState: StateFlow<AutoDepthWallpaperState> = _livePreviewState.asStateFlow()

    private val _processingState = MutableStateFlow(AutoDepthProcessingState())
    val processingState: StateFlow<AutoDepthProcessingState> = _processingState.asStateFlow()

    private val _lastNotice = MutableStateFlow<String?>(null)
    val lastNotice: StateFlow<String?> = _lastNotice.asStateFlow()

    // Tiny single-entry in-memory cache so unlock/swipe never even hit disk repeatedly.
    @Volatile
    private var cachedEntry: CachedDepthBitmaps? = null

    private fun cacheRootDir(): File {
        val base = rootDirOverride ?: File(appContext.filesDir, CACHE_FOLDER_NAME)
        if (!base.exists()) {
            try {
                base.mkdirs()
            } catch (_: Throwable) {
            }
        }
        return base
    }

    fun getWallpaperDir(wallpaperId: String): File = File(cacheRootDir(), wallpaperId)

    fun setSegmentationEngineForTesting(engine: SubjectSegmentationEngine) {
        segmentationEngine = engine
    }

    fun consumeNotice() {
        _lastNotice.value = null
    }

    private fun emitNotice(message: String) {
        _lastNotice.value = message
    }

    /**
     * Immediately updates live preview across BOTH Settings and Lock Screen Customize
     * before the user taps Apply.
     */
    fun updateLiveDraft(transform: (AutoDepthWallpaperState) -> AutoDepthWallpaperState) {
        val next = transform(_livePreviewState.value).clamped()
        _livePreviewState.value = next
    }

    /**
     * Commits current live preview draft to SharedPreferences and updates `meta.json`.
     */
    fun applyLiveDraft(): AutoDepthWallpaperState {
        val committed = _livePreviewState.value.clamped()
        persistState(committed)
        _state.value = committed
        _livePreviewState.value = committed
        committed.wallpaperId?.let { id ->
            writeMetaSafe(id, committed.toMeta())
        }
        return committed
    }

    /**
     * Commits an immediate state change (e.g., from a direct switch) so both UIs sync instantly.
     */
    fun updateAndCommit(transform: (AutoDepthWallpaperState) -> AutoDepthWallpaperState): AutoDepthWallpaperState {
        val next = transform(_state.value).clamped()
        persistState(next)
        _state.value = next
        _livePreviewState.value = next
        next.wallpaperId?.let { id ->
            writeMetaSafe(id, next.toMeta())
        }
        return next
    }

    fun discardLiveDraft() {
        _livePreviewState.value = _state.value
    }

    /**
     * Runs offline ML Kit Subject Segmentation once for a newly picked gallery image,
     * caches `original.webp`/`.jpg`, `subject.png` (if detected), and `meta.json`,
     * and cleans up unused stale cache folders.
     *
     * Never called on unlock or page swipe.
     */
    suspend fun generateAndSaveFromUri(
        context: Context,
        uriString: String,
        targetLock: Boolean = _livePreviewState.value.applyToLockScreen,
        targetHome: Boolean = _livePreviewState.value.applyToHomeScreen
    ): AutoDepthWallpaperState = withContext(Dispatchers.IO) {
        _processingState.value = AutoDepthProcessingState(
            isProcessing = true,
            message = MlKitSubjectSegmenter.STATUS_PREPARING_MODEL
        )
        try {
            val sampled = MlKitSubjectSegmenter.sampleBitmapFromUri(context, uriString)
            if (sampled == null) {
                emitNotice(MSG_LOAD_FAILED)
                return@withContext _state.value
            }
            generateAndSaveFromBitmap(
                source = sampled,
                targetLock = targetLock,
                targetHome = targetHome,
                recycleSourceWhenDone = true
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Auto depth generation failed for URI", t)
            emitNotice(MSG_SEGMENT_FALLBACK)
            _state.value
        } finally {
            _processingState.value = AutoDepthProcessingState(isProcessing = false, message = null)
        }
    }

    /**
     * Segments an already-decoded bitmap (also used directly by unit tests).
     */
    suspend fun generateAndSaveFromBitmap(
        source: Bitmap,
        targetLock: Boolean = _livePreviewState.value.applyToLockScreen,
        targetHome: Boolean = _livePreviewState.value.applyToHomeScreen,
        recycleSourceWhenDone: Boolean = false
    ): AutoDepthWallpaperState = withContext(Dispatchers.IO) {
        _processingState.value = AutoDepthProcessingState(
            isProcessing = true,
            message = MlKitSubjectSegmenter.STATUS_PREPARING_MODEL
        )
        try {
            val segResult = segmentationEngine.segment(source) { status ->
                _processingState.value = AutoDepthProcessingState(isProcessing = true, message = status)
            }

            _processingState.value = AutoDepthProcessingState(
                isProcessing = true,
                message = STATUS_SAVING_LAYERS
            )

            val wallpaperId = "dw_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
            val dir = getWallpaperDir(wallpaperId)
            if (!dir.exists()) dir.mkdirs()

            val originalFileName = writeOriginalImageSafe(dir, source)
            if (originalFileName == null) {
                cleanupDirectory(dir)
                emitNotice(MSG_LOAD_FAILED)
                return@withContext _state.value
            }

            var hasSubject = false
            var subjectBitmapToCache: Bitmap? = null
            when (segResult) {
                is DepthSegmentationResult.Success -> {
                    val subjectFile = File(dir, SUBJECT_FILE_NAME)
                    val saved = writePngSafe(subjectFile, segResult.subjectBitmap)
                    if (saved) {
                        hasSubject = true
                        subjectBitmapToCache = segResult.subjectBitmap
                    } else {
                        emitNotice(MSG_SEGMENT_FALLBACK)
                    }
                }
                is DepthSegmentationResult.NoSubject -> {
                    hasSubject = false
                    emitNotice(MSG_NO_SUBJECT_FALLBACK)
                }
                is DepthSegmentationResult.Error -> {
                    hasSubject = false
                    emitNotice(segResult.message.ifBlank { MSG_SEGMENT_FALLBACK })
                }
            }

            val current = _livePreviewState.value
            val nextState = AutoDepthWallpaperState(
                depthEnabled = hasSubject,
                applyToLockScreen = targetLock || !targetHome,
                applyToHomeScreen = targetHome,
                wallpaperId = wallpaperId,
                clockScale = current.clockScale,
                clockOffsetY = current.clockOffsetY,
                parallaxEnabled = current.parallaxEnabled,
                hasSubject = hasSubject,
                originalFileName = originalFileName
            ).clamped()

            writeMetaSafe(wallpaperId, nextState.toMeta())
            persistState(nextState)
            _state.value = nextState
            _livePreviewState.value = nextState

            // Warm single-entry cache for instant rendering without re-decoding immediately
            cachedEntry = CachedDepthBitmaps(
                wallpaperId = wallpaperId,
                original = if (recycleSourceWhenDone) source.copy(Bitmap.Config.ARGB_8888, false) else source,
                subject = subjectBitmapToCache,
                meta = nextState.toMeta()
            )

            cleanupUnusedCache(activeWallpaperId = wallpaperId)
            nextState
        } catch (oom: OutOfMemoryError) {
            Log.w(TAG, "OOM while saving auto depth wallpaper", oom)
            emitNotice(MSG_LOW_MEMORY_FALLBACK)
            _state.value
        } catch (t: Throwable) {
            Log.w(TAG, "Unexpected error saving auto depth wallpaper", t)
            emitNotice(MSG_SEGMENT_FALLBACK)
            _state.value
        } finally {
            if (recycleSourceWhenDone) {
                val cachedOriginal = cachedEntry?.original
                if (cachedOriginal !== source && !source.isRecycled) {
                    try {
                        source.recycle()
                    } catch (_: Throwable) {
                    }
                }
            }
            _processingState.value = AutoDepthProcessingState(isProcessing = false, message = null)
        }
    }

    /**
     * Reads cached `original` + `subject.png` + `meta.json` from memory or disk.
     * STRICTLY NEVER triggers ML Kit segmentation.
     */
    suspend fun loadCachedBitmaps(wallpaperId: String?): CachedDepthBitmaps? = withContext(Dispatchers.IO) {
        if (wallpaperId.isNullOrBlank()) return@withContext null

        val inMem = cachedEntry
        if (inMem != null && inMem.wallpaperId == wallpaperId && inMem.original != null && !inMem.original.isRecycled) {
            val subjectAlive = inMem.subject == null || !inMem.subject.isRecycled
            if (subjectAlive) return@withContext inMem
        }

        try {
            val dir = getWallpaperDir(wallpaperId)
            if (!dir.exists()) return@withContext null

            val meta = readMeta(wallpaperId)
            val originalName = meta?.originalFileName ?: resolveOriginalFileName(dir)
            val originalFile = File(dir, originalName)
            val originalBmp = if (originalFile.exists()) {
                decodeFileSafe(originalFile)
            } else {
                val fallbackFile = listOf(ORIGINAL_WEBP_NAME, ORIGINAL_JPG_NAME)
                    .map { File(dir, it) }
                    .firstOrNull { it.exists() }
                fallbackFile?.let { decodeFileSafe(it) }
            }

            val subjectFile = File(dir, SUBJECT_FILE_NAME)
            val subjectBmp = if (subjectFile.exists()) decodeFileSafe(subjectFile) else null

            val loaded = CachedDepthBitmaps(
                wallpaperId = wallpaperId,
                original = originalBmp,
                subject = subjectBmp,
                meta = meta
            )
            cachedEntry = loaded
            loaded
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to read cached depth wallpaper $wallpaperId", t)
            null
        }
    }

    fun readMeta(wallpaperId: String): DepthWallpaperMeta? {
        return try {
            val file = File(getWallpaperDir(wallpaperId), META_FILE_NAME)
            if (!file.exists()) return null
            DepthWallpaperMeta.fromJsonString(file.readText())
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Disables depth and removes the cutout while keeping the image as a normal wallpaper.
     */
    fun removeDepth(): AutoDepthWallpaperState {
        val current = _state.value
        val activeId = current.wallpaperId
        if (!activeId.isNullOrBlank()) {
            try {
                File(getWallpaperDir(activeId), SUBJECT_FILE_NAME).delete()
            } catch (_: Throwable) {
            }
        }
        val updated = current.copy(depthEnabled = false, hasSubject = false)
        persistState(updated)
        _state.value = updated
        _livePreviewState.value = updated
        if (!activeId.isNullOrBlank()) {
            writeMetaSafe(activeId, updated.toMeta())
        }
        cachedEntry = cachedEntry?.takeIf { it.wallpaperId == activeId }?.copy(
            subject = null,
            meta = updated.toMeta()
        )
        emitNotice(MSG_DEPTH_REMOVED)
        return updated
    }

    /**
     * Reverts to normal preset/system wallpaper and deletes unused cached depth assets.
     */
    fun revertToNormalWallpaper(): AutoDepthWallpaperState {
        val current = _state.value
        val updated = AutoDepthWallpaperState(
            depthEnabled = false,
            applyToLockScreen = current.applyToLockScreen,
            applyToHomeScreen = current.applyToHomeScreen,
            wallpaperId = null,
            clockScale = 1.0f,
            clockOffsetY = 0f,
            parallaxEnabled = current.parallaxEnabled,
            hasSubject = false
        )
        persistState(updated)
        _state.value = updated
        _livePreviewState.value = updated
        cachedEntry = null
        cleanupUnusedCache(activeWallpaperId = null)
        emitNotice(MSG_REVERTED_NORMAL)
        return updated
    }

    /**
     * Removes all stale wallpaper cache folders except `activeWallpaperId`.
     */
    fun cleanupUnusedCache(activeWallpaperId: String?): Int {
        var removedCount = 0
        try {
            val root = cacheRootDir()
            val children = root.listFiles() ?: return 0
            for (child in children) {
                if (child.isDirectory && child.name != activeWallpaperId) {
                    if (cleanupDirectory(child)) removedCount++
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed cleaning unused depth cache", t)
        }
        return removedCount
    }

    private fun writeOriginalImageSafe(dir: File, bitmap: Bitmap): String? {
        val webpFile = File(dir, ORIGINAL_WEBP_NAME)
        val savedWebp = try {
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            FileOutputStream(webpFile).use { out ->
                bitmap.compress(format, 88, out)
            }
        } catch (_: Throwable) {
            false
        }
        if (savedWebp && webpFile.exists() && webpFile.length() > 0L) {
            return ORIGINAL_WEBP_NAME
        }
        val jpgFile = File(dir, ORIGINAL_JPG_NAME)
        val savedJpg = try {
            FileOutputStream(jpgFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            }
        } catch (_: Throwable) {
            false
        }
        return if (savedJpg && jpgFile.exists() && jpgFile.length() > 0L) ORIGINAL_JPG_NAME else null
    }

    private fun writePngSafe(file: File, bitmap: Bitmap): Boolean {
        return try {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            } && file.exists() && file.length() > 0L
        } catch (_: Throwable) {
            false
        }
    }

    private fun writeMetaSafe(wallpaperId: String, meta: DepthWallpaperMeta) {
        try {
            val dir = getWallpaperDir(wallpaperId)
            if (!dir.exists()) dir.mkdirs()
            File(dir, META_FILE_NAME).writeText(meta.toJsonString())
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to write depth meta.json for $wallpaperId", t)
        }
    }

    private fun decodeFileSafe(file: File): Bitmap? {
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: OutOfMemoryError) {
            try {
                val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                BitmapFactory.decodeFile(file.absolutePath, opts)
            } catch (_: Throwable) {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolveOriginalFileName(dir: File): String {
        return if (File(dir, ORIGINAL_WEBP_NAME).exists()) ORIGINAL_WEBP_NAME else ORIGINAL_JPG_NAME
    }

    private fun cleanupDirectory(dir: File): Boolean {
        return try {
            dir.deleteRecursively()
        } catch (_: Throwable) {
            false
        }
    }

    private fun readPersistedState(): AutoDepthWallpaperState {
        val wallpaperId = prefs.getString(KEY_WALLPAPER_ID, null)?.takeIf { it.isNotBlank() }
        val base = AutoDepthWallpaperState(
            depthEnabled = prefs.getBoolean(KEY_DEPTH_ENABLED, false),
            applyToLockScreen = prefs.getBoolean(KEY_APPLY_LOCK, true),
            applyToHomeScreen = prefs.getBoolean(KEY_APPLY_HOME, true),
            wallpaperId = wallpaperId,
            clockScale = prefs.getFloat(KEY_CLOCK_SCALE, 1.0f),
            clockOffsetY = prefs.getFloat(KEY_CLOCK_OFFSET_Y, 0f),
            parallaxEnabled = prefs.getBoolean(KEY_PARALLAX_ENABLED, true),
            hasSubject = prefs.getBoolean(KEY_HAS_SUBJECT, false),
            originalFileName = prefs.getString(KEY_ORIGINAL_FILE, ORIGINAL_WEBP_NAME)
                .orEmpty().ifBlank { ORIGINAL_WEBP_NAME }
        ).clamped()

        // Ensure wallpaper cache directory still exists; if deleted externally, reset gracefully.
        if (wallpaperId != null && !getWallpaperDir(wallpaperId).exists()) {
            return base.copy(wallpaperId = null, hasSubject = false, depthEnabled = false)
        }
        return base
    }

    private fun persistState(state: AutoDepthWallpaperState) {
        val safe = state.clamped()
        val edit = prefs.edit()
            .putBoolean(KEY_DEPTH_ENABLED, safe.depthEnabled)
            .putBoolean(KEY_APPLY_LOCK, safe.applyToLockScreen)
            .putBoolean(KEY_APPLY_HOME, safe.applyToHomeScreen)
            .putFloat(KEY_CLOCK_SCALE, safe.clockScale)
            .putFloat(KEY_CLOCK_OFFSET_Y, safe.clockOffsetY)
            .putBoolean(KEY_PARALLAX_ENABLED, safe.parallaxEnabled)
            .putBoolean(KEY_HAS_SUBJECT, safe.hasSubject)
            .putString(KEY_ORIGINAL_FILE, safe.originalFileName)
        if (safe.wallpaperId.isNullOrBlank()) {
            edit.remove(KEY_WALLPAPER_ID)
        } else {
            edit.putString(KEY_WALLPAPER_ID, safe.wallpaperId)
        }
        edit.apply()
    }

    companion object {
        private const val TAG = "AutoDepthRepo"
        const val PREFS_NAME = "glass_home_auto_depth_v1"
        const val CACHE_FOLDER_NAME = "depth_wallpapers"
        const val ORIGINAL_WEBP_NAME = "original.webp"
        const val ORIGINAL_JPG_NAME = "original.jpg"
        const val SUBJECT_FILE_NAME = "subject.png"
        const val META_FILE_NAME = "meta.json"

        const val STATUS_SAVING_LAYERS = "Saving depth layers…"
        const val MSG_NO_SUBJECT_FALLBACK = "No clear subject found — applied as normal wallpaper"
        const val MSG_SEGMENT_FALLBACK = "Depth unavailable — applied as normal wallpaper"
        const val MSG_LOAD_FAILED = "Couldn't open that image"
        const val MSG_LOW_MEMORY_FALLBACK = "Low memory — try a smaller photo"
        const val MSG_DEPTH_REMOVED = "Depth removed — showing normal wallpaper"
        const val MSG_REVERTED_NORMAL = "Reverted to normal wallpaper"

        private const val KEY_DEPTH_ENABLED = "depth_enabled"
        private const val KEY_APPLY_LOCK = "apply_lock"
        private const val KEY_APPLY_HOME = "apply_home"
        private const val KEY_WALLPAPER_ID = "wallpaper_id"
        private const val KEY_CLOCK_SCALE = "clock_scale"
        private const val KEY_CLOCK_OFFSET_Y = "clock_offset_y"
        private const val KEY_PARALLAX_ENABLED = "parallax_enabled"
        private const val KEY_HAS_SUBJECT = "has_subject"
        private const val KEY_ORIGINAL_FILE = "original_file"

        @Volatile
        private var instance: AutoDepthWallpaperRepository? = null

        fun getInstance(context: Context): AutoDepthWallpaperRepository {
            return instance ?: synchronized(this) {
                instance ?: AutoDepthWallpaperRepository(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }
}
