package com.example.ui.recents

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.LruCache
import com.example.model.RecentsConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max

/**
 * 4GB-RAM-friendly disk-backed thumbnail store for Glass Home's Custom Recent Apps.
 * - Stores downscaled thumbnails under filesDir/recents_cache/.
 * - Keeps ONLY the most recent N real thumbnail files (3..5), automatically deleting oldest files.
 * - Detects blank/black FLAG_SECURE captures so they are discarded and fall back to Blur Cards.
 * - Lazily loads only visible card thumbnails into a tightly bounded RAM LRU cache.
 * - Clear All deletes every thumbnail file from disk immediately.
 */
object RecentsSnapshotStore {

    const val CACHE_DIR_NAME = "recents_cache"
    private const val INDEX_FILE_NAME = "index.json"
    private const val MAX_THUMB_WIDTH_PX = 320
    private const val MAX_THUMB_HEIGHT_PX = 560
    private const val JPEG_QUALITY = 74

    private data class CacheEntry(
        val packageName: String,
        val fileName: String,
        val savedAtMs: Long
    )

    private val lock = Any()
    private var cache: LruCache<String, Bitmap>? = null
    @Volatile
    private var lastCacheDir: File? = null

    private fun cacheDir(context: Context): File {
        val dir = File(context.filesDir, CACHE_DIR_NAME)
        if (!dir.exists()) {
            try {
                dir.mkdirs()
            } catch (_: Throwable) {
            }
        }
        lastCacheDir = dir
        return dir
    }

    private fun ensureCache(context: Context): LruCache<String, Bitmap> {
        cache?.let { return it }
        val maxKb = try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val lowRam = am?.isLowRamDevice == true
            val memClassMb = am?.memoryClass ?: 128
            if (lowRam) {
                2 * 1024
            } else {
                ((memClassMb * 1024) / 32).coerceIn(2 * 1024, 6 * 1024)
            }
        } catch (_: Throwable) {
            3 * 1024
        }
        return object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return (value.allocationByteCount / 1024).coerceAtLeast(1)
            }

            override fun entryRemoved(
                evicted: Boolean,
                key: String,
                oldValue: Bitmap,
                newValue: Bitmap?
            ) {
                // Do not recycle synchronously during active RecyclerView draw pass;
                // GC reclaims unreferenced downscaled bitmaps safely once detached.
            }
        }.also { cache = it }
    }

    private fun safeFileNameForPackage(packageName: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(packageName.toByteArray(Charsets.UTF_8))
        val hex = buildString(16) {
            for (i in 0 until 8) {
                append(((digest[i].toInt() and 0xFF) + 0x100).toString(16).substring(1))
            }
        }
        return "thumb_$hex.jpg"
    }

    private fun readIndex(dir: File): MutableList<CacheEntry> {
        val indexFile = File(dir, INDEX_FILE_NAME)
        if (!indexFile.exists()) return mutableListOf()
        return try {
            val arr = JSONArray(indexFile.readText(Charsets.UTF_8))
            val list = mutableListOf<CacheEntry>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val pkg = obj.optString("pkg")
                val file = obj.optString("file")
                val ts = obj.optLong("ts", 0L)
                if (pkg.isNotBlank() && file.isNotBlank()) {
                    list.add(CacheEntry(pkg, file, ts))
                }
            }
            list
        } catch (_: Throwable) {
            mutableListOf()
        }
    }

    private fun writeIndex(dir: File, entries: List<CacheEntry>) {
        try {
            val arr = JSONArray()
            entries.forEach { e ->
                arr.put(
                    JSONObject().apply {
                        put("pkg", e.packageName)
                        put("file", e.fileName)
                        put("ts", e.savedAtMs)
                    }
                )
            }
            File(dir, INDEX_FILE_NAME).writeText(arr.toString(), Charsets.UTF_8)
        } catch (_: Throwable) {
        }
    }

    /**
     * Fast sampled luminance/variance check to detect blank/black FLAG_SECURE screenshots
     * without allocating any extra full-resolution bitmap.
     */
    fun isBlankOrSecureBitmap(bitmap: Bitmap?): Boolean {
        if (bitmap == null || bitmap.isRecycled) return true
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 4 || h <= 4) return true
        return try {
            val cols = 6
            val rows = 8
            var sumLuma = 0.0
            var minLuma = 255.0
            var maxLuma = 0.0
            var samples = 0
            for (r in 1..rows) {
                val y = ((h * r) / (rows + 1)).coerceIn(0, h - 1)
                for (c in 1..cols) {
                    val x = ((w * c) / (cols + 1)).coerceIn(0, w - 1)
                    val px = bitmap.getPixel(x, y)
                    val alpha = Color.alpha(px)
                    if (alpha < 16) continue
                    val luma = 0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)
                    sumLuma += luma
                    if (luma < minLuma) minLuma = luma
                    if (luma > maxLuma) maxLuma = luma
                    samples++
                }
            }
            if (samples == 0) return true
            val avgLuma = sumLuma / samples
            val spread = maxLuma - minLuma
            // Pure black / near-black FLAG_SECURE buffer or completely blank single-color frame
            avgLuma < 3.5 && spread < 6.0
        } catch (_: Throwable) {
            true
        }
    }

    /**
     * Downscales a captured bitmap to thumbnail dimensions immediately so full-res frames
     * never sit in RAM on 4GB devices.
     */
    fun downscaleToThumbnail(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= MAX_THUMB_WIDTH_PX && h <= MAX_THUMB_HEIGHT_PX) {
            return if (source.config == Bitmap.Config.RGB_565) source else {
                source.copy(Bitmap.Config.RGB_565, false) ?: source
            }
        }
        val scale = minOf(
            MAX_THUMB_WIDTH_PX.toFloat() / w.toFloat(),
            MAX_THUMB_HEIGHT_PX.toFloat() / h.toFloat()
        ).coerceIn(0.05f, 1f)
        val tw = (w * scale).toInt().coerceAtLeast(1)
        val th = (h * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(source, tw, th, true)
        return try {
            val compact = scaled.copy(Bitmap.Config.RGB_565, false)
            if (compact != null && compact !== scaled) {
                if (scaled !== source) scaled.recycle()
                compact
            } else {
                scaled
            }
        } catch (_: Throwable) {
            scaled
        }
    }

    /**
     * Saves a downscaled thumbnail to filesDir/recents_cache/, enforces the 3..5 real
     * thumbnail limit by deleting the oldest file(s), and releases the temporary bitmap
     * from RAM (cards lazily decode only what is visible on screen).
     *
     * Returns true if saved, or false if rejected as blank/FLAG_SECURE/error.
     */
    fun putThumbnail(
        context: Context,
        packageName: String,
        sourceBitmap: Bitmap,
        maxRealThumbnails: Int = RecentsConfig.DEFAULT_REAL_THUMBNAIL_LIMIT
    ): Boolean {
        if (packageName.isBlank() || sourceBitmap.isRecycled) return false
        val limit = maxRealThumbnails.coerceIn(
            RecentsConfig.MIN_REAL_THUMBNAIL_LIMIT,
            RecentsConfig.MAX_REAL_THUMBNAIL_LIMIT
        )
        var thumb: Bitmap? = null
        return try {
            thumb = downscaleToThumbnail(sourceBitmap)
            if (isBlankOrSecureBitmap(thumb)) {
                remove(context, packageName)
                return false
            }
            val dir = cacheDir(context)
            val fileName = safeFileNameForPackage(packageName)
            val target = File(dir, fileName)
            FileOutputStream(target).use { out ->
                thumb.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                out.flush()
            }

            synchronized(lock) {
                val entries = readIndex(dir)
                    .filterNot { it.packageName == packageName }
                    .toMutableList()
                val now = max(System.currentTimeMillis(), (entries.maxOfOrNull { it.savedAtMs } ?: 0L) + 1L)
                entries.add(0, CacheEntry(packageName, fileName, now))
                entries.sortByDescending { it.savedAtMs }

                while (entries.size > limit) {
                    val evicted = entries.removeAt(entries.lastIndex)
                    try {
                        File(dir, evicted.fileName).delete()
                    } catch (_: Throwable) {
                    }
                    ensureCache(context).remove(evicted.packageName)
                }
                writeIndex(dir, entries)
            }

            // Drop from RAM immediately; card views load lazily when visible
            ensureCache(context).remove(packageName)
            true
        } catch (_: Throwable) {
            false
        } finally {
            try {
                if (thumb != null && thumb !== sourceBitmap && !thumb.isRecycled) {
                    thumb.recycle()
                }
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Trims disk cache and RAM cache down to [maxRealThumbnails] (3..5).
     */
    fun enforceLimit(context: Context, maxRealThumbnails: Int) {
        val limit = maxRealThumbnails.coerceIn(
            RecentsConfig.MIN_REAL_THUMBNAIL_LIMIT,
            RecentsConfig.MAX_REAL_THUMBNAIL_LIMIT
        )
        try {
            val dir = cacheDir(context)
            synchronized(lock) {
                val entries = readIndex(dir).sortedByDescending { it.savedAtMs }.toMutableList()
                var changed = false
                while (entries.size > limit) {
                    val evicted = entries.removeAt(entries.lastIndex)
                    try {
                        File(dir, evicted.fileName).delete()
                    } catch (_: Throwable) {
                    }
                    ensureCache(context).remove(evicted.packageName)
                    changed = true
                }
                if (changed) writeIndex(dir, entries)
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * Lazy RAM loader: returns cached bitmap or decodes only this card's thumbnail from disk.
     */
    fun get(context: Context, packageName: String): Bitmap? {
        if (packageName.isBlank()) return null
        val memCache = ensureCache(context)
        val cached = memCache.get(packageName)
        if (cached != null && !cached.isRecycled) return cached

        return try {
            val dir = cacheDir(context)
            val fileName = synchronized(lock) {
                readIndex(dir).firstOrNull { it.packageName == packageName }?.fileName
            } ?: safeFileNameForPackage(packageName)
            val file = File(dir, fileName)
            if (!file.exists() || file.length() <= 0L) return null

            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
                inSampleSize = 1
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            if (decoded.isRecycled) return null
            memCache.put(packageName, decoded)
            decoded
        } catch (_: Throwable) {
            null
        }
    }

    fun hasDiskThumbnail(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return try {
            val dir = cacheDir(context)
            val fileName = synchronized(lock) {
                readIndex(dir).firstOrNull { it.packageName == packageName }?.fileName
            } ?: return false
            val file = File(dir, fileName)
            file.exists() && file.length() > 0L
        } catch (_: Throwable) {
            false
        }
    }

    fun getCachedFileCount(context: Context): Int {
        return try {
            val dir = cacheDir(context)
            synchronized(lock) {
                readIndex(dir).count { entry ->
                    val f = File(dir, entry.fileName)
                    f.exists() && f.length() > 0L
                }
            }
        } catch (_: Throwable) {
            0
        }
    }

    fun getCachedPackages(context: Context): List<String> {
        return try {
            val dir = cacheDir(context)
            synchronized(lock) {
                readIndex(dir)
                    .sortedByDescending { it.savedAtMs }
                    .filter { File(dir, it.fileName).exists() }
                    .map { it.packageName }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Releases off-screen thumbnail bitmaps from RAM while keeping disk files intact.
     */
    fun trimOffScreen(visiblePackages: Set<String>) {
        val memCache = cache ?: return
        try {
            val keys = memCache.snapshot().keys.toList()
            keys.forEach { pkg ->
                if (pkg !in visiblePackages) {
                    memCache.remove(pkg)
                }
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * Backward-compatible put API — persists via putThumbnail() with safe default limit.
     */
    fun put(
        context: Context,
        packageName: String,
        bitmap: Bitmap,
        maxRealThumbnails: Int = RecentsConfig.DEFAULT_REAL_THUMBNAIL_LIMIT
    ) {
        putThumbnail(context, packageName, bitmap, maxRealThumbnails)
    }

    fun remove(context: Context, packageName: String) {
        if (packageName.isBlank()) return
        try {
            ensureCache(context).remove(packageName)
            val dir = cacheDir(context)
            synchronized(lock) {
                val entries = readIndex(dir)
                val removed = entries.filter { it.packageName == packageName }
                removed.forEach { e ->
                    try {
                        File(dir, e.fileName).delete()
                    } catch (_: Throwable) {
                    }
                }
                // Also remove deterministic path even if index drifted
                try {
                    File(dir, safeFileNameForPackage(packageName)).delete()
                } catch (_: Throwable) {
                }
                val remaining = entries.filterNot { it.packageName == packageName }
                writeIndex(dir, remaining)
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * Clear All: evicts RAM cache AND immediately deletes every thumbnail file from filesDir/recents_cache/.
     */
    fun clear(context: Context) {
        try {
            cache?.evictAll()
            val dir = cacheDir(context)
            synchronized(lock) {
                dir.listFiles()?.forEach { file ->
                    try {
                        file.delete()
                    } catch (_: Throwable) {
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    /** Zero-arg compatibility overload using the last known cache directory. */
    fun clear() {
        try {
            cache?.evictAll()
            val dir = lastCacheDir ?: return
            synchronized(lock) {
                dir.listFiles()?.forEach { file ->
                    try {
                        file.delete()
                    } catch (_: Throwable) {
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }
}
