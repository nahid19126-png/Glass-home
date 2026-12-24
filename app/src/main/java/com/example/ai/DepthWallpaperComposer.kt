package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Segments any generated AI wallpaper or custom photo into a 3-Layer Depth pair:
 * 1) Background Layer (far atmospheric backdrop normalized to portrait proportions with clean top readability)
 * 2) Foreground Subject Cutout Layer (transparent upper sky, extracted subject crest rising into the lower
 *    Home Clock band ~16.5%-25% down the frame, softly feathered edge so the clock overlaps cleanly).
 */
object DepthWallpaperComposer {

    data class DepthWallpaperPair(
        val background: Bitmap,
        val foregroundSubject: Bitmap
    )

    fun composeDepthPair(
        source: Bitmap,
        targetWidth: Int = 720,
        targetHeight: Int = 1280
    ): DepthWallpaperPair {
        val normalizedBg = normalizeCenterCrop(source, targetWidth, targetHeight)
        val foreground = extractForegroundSubjectLayer(normalizedBg)
        return DepthWallpaperPair(normalizedBg, foreground)
    }

    fun normalizeCenterCrop(
        source: Bitmap,
        targetWidth: Int,
        targetHeight: Int
    ): Bitmap {
        val w = targetWidth.coerceAtLeast(180)
        val h = targetHeight.coerceAtLeast(320)
        val output = if (source.width == w && source.height == h) {
            source.copy(Bitmap.Config.ARGB_8888, true)
        } else {
            val scaled = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(scaled)
            val scale = maxOf(w.toFloat() / source.width.coerceAtLeast(1), h.toFloat() / source.height.coerceAtLeast(1))
            val dx = (w - source.width * scale) * 0.5f
            val dy = (h - source.height * scale) * 0.5f
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate(dx, dy)
            }
            canvas.drawBitmap(source, matrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            scaled
        }

        // Gentle atmospheric darkening at very top behind status bar & date label
        Canvas(output).drawRect(
            0f,
            0f,
            w.toFloat(),
            h * 0.22f,
            Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, h * 0.22f,
                    0x55040814.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP
                )
            }
        )
        return output
    }

    /**
     * Analyzes upper-sky reference vs horizon gradient/contrast in the clock-overlap band (15%..27% down)
     * to extract a smooth, natural foreground subject cutout bitmap with feathered alpha.
     */
    fun extractForegroundSubjectLayer(source: Bitmap): Bitmap {
        val w = source.width.coerceAtLeast(1)
        val h = source.height.coerceAtLeast(1)
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val skyRowStart = (h * 0.04f).toInt().coerceIn(0, h - 1)
        val skyRowEnd = (h * 0.11f).toInt().coerceIn(skyRowStart + 1, h)
        val bandTop = (h * 0.158f).toInt().coerceIn(0, h - 2)
        val bandBottom = (h * 0.270f).toInt().coerceIn(bandTop + 1, h - 1)

        // Average upper sky RGB per column
        val skyR = FloatArray(w)
        val skyG = FloatArray(w)
        val skyB = FloatArray(w)
        val skyCount = (skyRowEnd - skyRowStart).coerceAtLeast(1).toFloat()
        for (x in 0 until w) {
            var r = 0f
            var g = 0f
            var b = 0f
            for (y in skyRowStart until skyRowEnd) {
                val c = pixels[y * w + x]
                r += Color.red(c)
                g += Color.green(c)
                b += Color.blue(c)
            }
            skyR[x] = r / skyCount
            skyG[x] = g / skyCount
            skyB[x] = b / skyCount
        }

        // Detect highest salient foreground contour per column inside [bandTop..bandBottom]
        val rawCrestY = FloatArray(w)
        for (x in 0 until w) {
            var bestY = (h * 0.235f)
            var bestScore = -1f
            for (y in bandTop until bandBottom) {
                val idx = y * w + x
                val c = pixels[idx]
                val prev = pixels[(y - 1).coerceAtLeast(0) * w + x]
                val r = Color.red(c).toFloat()
                val g = Color.green(c).toFloat()
                val b = Color.blue(c).toFloat()

                val skyDiff = abs(r - skyR[x]) + abs(g - skyG[x]) + abs(b - skyB[x])
                val edgeY = abs(r - Color.red(prev)) + abs(g - Color.green(prev)) + abs(b - Color.blue(prev))
                // Slightly favor centered prominent peaks for clean clock depth overlap
                val centerBias = 1.0f - abs(x / w.toFloat() - 0.5f) * 0.45f
                val score = (edgeY * 1.45f + skyDiff * 0.55f) * centerBias
                if (score > bestScore && score > 34f) {
                    bestScore = score
                    bestY = y.toFloat()
                }
            }
            // Fallback smooth dome if uniform gradient sky has weak edge
            if (bestScore <= 34f) {
                val nx = (x / w.toFloat() - 0.5f) * 2f
                bestY = h * (0.182f + 0.058f * (nx * nx))
            }
            rawCrestY[x] = bestY
        }

        // Smooth silhouette curve horizontally with a wide box filter
        val smoothedCrestY = FloatArray(w)
        val kernelRadius = (w / 24).coerceIn(3, 28)
        for (x in 0 until w) {
            var sum = 0f
            var count = 0
            val lo = (x - kernelRadius).coerceAtLeast(0)
            val hi = (x + kernelRadius).coerceAtMost(w - 1)
            for (k in lo..hi) {
                sum += rawCrestY[k]
                count++
            }
            smoothedCrestY[x] = (sum / count.coerceAtLeast(1)).coerceIn(h * 0.160f, h * 0.268f)
        }

        val outPixels = IntArray(w * h)
        val featherPx = (h * 0.008f).coerceIn(4f, 10f)
        for (x in 0 until w) {
            val crest = smoothedCrestY[x]
            val startY = (crest - featherPx).toInt().coerceIn(0, h - 1)
            for (y in startY until h) {
                val orig = pixels[y * w + x]
                val alphaFactor = ((y - (crest - featherPx)) / (featherPx * 1.5f)).coerceIn(0f, 1f)
                if (alphaFactor <= 0.01f) continue
                val origA = Color.alpha(orig)
                val outA = (origA * alphaFactor).toInt().coerceIn(0, 255)
                // Add subtle luminous specular rim along the top 2.5px of extracted foreground edge
                val distFromCrest = abs(y - crest)
                if (distFromCrest < 2.2f) {
                    val rimBoost = ((1f - distFromCrest / 2.2f) * 34f).toInt()
                    val rr = (Color.red(orig) + rimBoost).coerceAtMost(255)
                    val gg = (Color.green(orig) + rimBoost).coerceAtMost(255)
                    val bb = (Color.blue(orig) + rimBoost + 6).coerceAtMost(255)
                    outPixels[y * w + x] = Color.argb(outA, rr, gg, bb)
                } else {
                    outPixels[y * w + x] = Color.argb(outA, Color.red(orig), Color.green(orig), Color.blue(orig))
                }
            }
        }

        return Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
    }

    fun saveWallpaperPair(
        context: Context,
        id: String,
        background: Bitmap,
        foreground: Bitmap
    ): Pair<String, String> {
        val dir = File(context.filesDir, "ai_wallpapers").apply { mkdirs() }
        val bgFile = File(dir, "bg_$id.png")
        val fgFile = File(dir, "fg_$id.png")
        FileOutputStream(bgFile).use { out ->
            background.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        FileOutputStream(fgFile).use { out ->
            foreground.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        return bgFile.absolutePath to fgFile.absolutePath
    }

    fun loadBitmap(path: String): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: Exception) {
            null
        }
    }

    fun deleteWallpaperFiles(backgroundPath: String, foregroundPath: String) {
        runCatching { File(backgroundPath).delete() }
        runCatching { File(foregroundPath).delete() }
    }

    /**
     * Safely decodes an image URI with inSampleSize downsampling (maxDim = 1440px)
     * and ARGB_8888 to keep alpha channels intact without OOM on 4GB RAM devices.
     */
    fun decodeSampledBitmapFromUri(
        context: Context,
        uriString: String,
        maxDim: Int = 1440
    ): Bitmap? {
        if (uriString.isBlank()) return null
        val file = File(uriString)
        if (uriString.startsWith("/") && file.exists()) {
            return try {
                BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
                )
            } catch (_: Throwable) {
                null
            }
        }
        return try {
            val uri = android.net.Uri.parse(uriString)
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            var sampleSize = 1
            val w = boundsOpts.outWidth
            val h = boundsOpts.outHeight
            if (w > 0 && h > 0) {
                while (w / sampleSize > maxDim || h / sampleSize > maxDim) {
                    sampleSize *= 2
                }
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = false
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Caches a gallery-picked transparent subject PNG into filesDir/depth_layers/custom_subject.png
     * so alpha transparency and access remain intact even if temporary PickVisualMedia URI grants expire.
     */
    fun cacheSubjectCutoutFromUri(context: Context, uriString: String): String? {
        val decoded = decodeSampledBitmapFromUri(context, uriString, maxDim = 1440) ?: return null
        return try {
            val dir = File(context.filesDir, "depth_layers").apply { mkdirs() }
            val outFile = File(dir, "custom_subject_${System.currentTimeMillis()}.png")
            dir.listFiles()?.filter { it.name.startsWith("custom_subject_") }?.forEach {
                runCatching { it.delete() }
            }
            FileOutputStream(outFile).use { out ->
                decoded.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            outFile.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    fun clearCachedSubjectCutout(context: Context) {
        runCatching {
            val dir = File(context.filesDir, "depth_layers")
            dir.listFiles()?.filter { it.name.startsWith("custom_subject_") }?.forEach {
                it.delete()
            }
        }
    }

    fun loadSubjectBitmap(context: Context, subjectSource: String?): Bitmap? {
        if (subjectSource.isNullOrBlank()) return null
        return decodeSampledBitmapFromUri(context, subjectSource, maxDim = 1440)
    }
}

