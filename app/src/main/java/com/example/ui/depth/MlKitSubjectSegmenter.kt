package com.example.ui.depth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.util.Log
import com.example.model.DepthSegmentationResult
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.nio.FloatBuffer
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pluggable offline subject segmentation contract so unit/Robolectric tests
 * can run deterministically without Google Play Services.
 */
interface SubjectSegmentationEngine {
    suspend fun segment(
        source: Bitmap,
        onStatus: (String) -> Unit
    ): DepthSegmentationResult
}

/**
 * On-device, offline ML Kit Subject Segmentation engine with:
 * - Screen-aware downsampling and OOM protection for 4GB RAM devices
 * - First-time model initialization/download status callback
 * - Alpha coverage filtering to reject empty or full-frame masks
 */
class MlKitSubjectSegmenter : SubjectSegmentationEngine {

    override suspend fun segment(
        source: Bitmap,
        onStatus: (String) -> Unit
    ): DepthSegmentationResult {
        return try {
            onStatus(STATUS_PREPARING_MODEL)
            val options = SubjectSegmenterOptions.Builder()
                .enableForegroundBitmap()
                .enableForegroundConfidenceMask()
                .build()
            val client = SubjectSegmentation.getClient(options)
            val inputImage = InputImage.fromBitmap(source, 0)

            onStatus(STATUS_SEPARATING_SUBJECT)
            val result = try {
                awaitMlKitResult(client, inputImage)
            } finally {
                try {
                    client.close()
                } catch (_: Throwable) {
                }
            }

            if (result == null) {
                return DepthSegmentationResult.Error("Subject segmentation unavailable on this device")
            }

            val rawFg = result.foregroundBitmap
            val maskBitmap = if (rawFg != null) {
                rawFg.copy(Bitmap.Config.ARGB_8888, false) ?: rawFg
            } else {
                buildCutoutFromConfidenceMask(source, result.foregroundConfidenceMask)
            }

            if (maskBitmap == null) {
                return DepthSegmentationResult.NoSubject("No foreground subject detected")
            }

            val coverage = evaluateAlphaCoverage(maskBitmap)
            if (coverage < MIN_SUBJECT_COVERAGE) {
                if (maskBitmap !== source && !maskBitmap.isRecycled) maskBitmap.recycle()
                return DepthSegmentationResult.NoSubject("No clear subject detected", coverage)
            }
            if (coverage > MAX_SUBJECT_COVERAGE) {
                if (maskBitmap !== source && !maskBitmap.isRecycled) maskBitmap.recycle()
                return DepthSegmentationResult.NoSubject("Image fills the frame without a separate subject", coverage)
            }

            DepthSegmentationResult.Success(maskBitmap, coverage)
        } catch (oom: OutOfMemoryError) {
            Log.w(TAG, "OOM during subject segmentation", oom)
            DepthSegmentationResult.Error("Low memory while creating depth layer", oom)
        } catch (t: Throwable) {
            Log.w(TAG, "ML Kit subject segmentation failed", t)
            val msg = t.message.orEmpty().lowercase()
            val friendly = if (
                msg.contains("waiting") ||
                msg.contains("download") ||
                msg.contains("optional module") ||
                msg.contains("unavailable")
            ) {
                "On-device subject model is still preparing — applied as normal wallpaper"
            } else {
                "Couldn't detect a subject — applied as normal wallpaper"
            }
            DepthSegmentationResult.Error(friendly, t)
        }
    }

    private suspend fun awaitMlKitResult(
        client: com.google.mlkit.vision.segmentation.subject.SubjectSegmenter,
        inputImage: InputImage
    ): com.google.mlkit.vision.segmentation.subject.SubjectSegmentationResult? =
        suspendCancellableCoroutine { cont ->
            val task = client.process(inputImage)
            task.addOnSuccessListener { output ->
                if (cont.isActive) cont.resume(output)
            }.addOnFailureListener { err ->
                if (cont.isActive) {
                    cont.cancel(err)
                }
            }.addOnCanceledListener {
                if (cont.isActive) cont.resume(null)
            }
        }

    companion object {
        private const val TAG = "MlKitSubjectSegmenter"
        const val STATUS_PREPARING_MODEL = "Preparing on-device subject model…"
        const val STATUS_SEPARATING_SUBJECT = "Separating subject cutout…"
        const val MIN_SUBJECT_COVERAGE = 0.03f
        const val MAX_SUBJECT_COVERAGE = 0.94f
        const val DEFAULT_MAX_DIM_PX = 1440

        /**
         * Screen-aware downsampler with `inSampleSize` and OOM fallback to avoid decoding
         * full 12MP–50MP gallery photos into memory on 4GB RAM devices.
         */
        fun sampleBitmapFromUri(context: Context, uriString: String, maxDimPx: Int = computeTargetMaxDim(context)): Bitmap? {
            return try {
                val uri = Uri.parse(uriString)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

                val targetMax = maxDimPx.coerceIn(512, DEFAULT_MAX_DIM_PX)
                var sampleSize = 1
                var largest = max(bounds.outWidth, bounds.outHeight)
                while (largest / sampleSize > targetMax) {
                    sampleSize *= 2
                }

                val decoded = try {
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, opts)
                    }
                } catch (_: OutOfMemoryError) {
                    val fallbackOpts = BitmapFactory.Options().apply {
                        inSampleSize = sampleSize * 2
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, fallbackOpts)
                    }
                } ?: return null

                val curMax = max(decoded.width, decoded.height)
                if (curMax > targetMax) {
                    val scale = targetMax.toFloat() / curMax.toFloat()
                    val newW = (decoded.width * scale).roundToInt().coerceAtLeast(1)
                    val newH = (decoded.height * scale).roundToInt().coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(decoded, newW, newH, true)
                    if (scaled !== decoded) decoded.recycle()
                    scaled
                } else {
                    decoded
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to decode sampled gallery bitmap", t)
                null
            }
        }

        fun computeTargetMaxDim(context: Context): Int {
            return try {
                val dm = context.resources.displayMetrics
                max(dm.widthPixels, dm.heightPixels).coerceIn(720, DEFAULT_MAX_DIM_PX)
            } catch (_: Throwable) {
                1280
            }
        }

        /**
         * Measures fraction of visible pixels (alpha >= 96) using a fast strided sample
         * so evaluation stays sub-millisecond even on large cutouts.
         */
        fun evaluateAlphaCoverage(bitmap: Bitmap): Float {
            return try {
                val w = bitmap.width
                val h = bitmap.height
                if (w <= 0 || h <= 0) return 0f
                val step = max(1, max(w, h) / 64)
                var visible = 0
                var total = 0
                var y = 0
                while (y < h) {
                    var x = 0
                    while (x < w) {
                        val alpha = Color.alpha(bitmap.getPixel(x, y))
                        if (alpha >= 96) visible++
                        total++
                        x += step
                    }
                    y += step
                }
                if (total == 0) 0f else visible.toFloat() / total.toFloat()
            } catch (_: Throwable) {
                0f
            }
        }

        private fun buildCutoutFromConfidenceMask(source: Bitmap, mask: FloatBuffer?): Bitmap? {
            if (mask == null) return null
            return try {
                val w = source.width
                val h = source.height
                val pixelCount = w * h
                mask.rewind()
                if (mask.remaining() < pixelCount) return null
                val out = IntArray(pixelCount)
                source.getPixels(out, 0, w, 0, 0, w, h)
                for (i in 0 until pixelCount) {
                    val conf = mask.get().coerceIn(0f, 1f)
                    val alpha = if (conf < 0.25f) 0 else (conf * 255f).roundToInt().coerceIn(0, 255)
                    val c = out[i]
                    out[i] = Color.argb(alpha, Color.red(c), Color.green(c), Color.blue(c))
                }
                Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to build cutout from confidence mask", t)
                null
            }
        }
    }
}
