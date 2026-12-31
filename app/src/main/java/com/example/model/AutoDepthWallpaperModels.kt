package com.example.model

import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject

/**
 * Shared single-source-of-truth state for the offline Auto 3-Layer Depth Wallpaper system.
 * Synchronized two-way between Launcher Settings -> Wallpaper and Depth and
 * Lock Screen Long-Press Customize Panel -> Depth Wallpaper.
 */
data class AutoDepthWallpaperState(
    val depthEnabled: Boolean = false,
    val applyToLockScreen: Boolean = true,
    val applyToHomeScreen: Boolean = true,
    val wallpaperId: String? = null,
    val clockScale: Float = 1.0f,
    val clockOffsetY: Float = 0f,
    val parallaxEnabled: Boolean = true,
    val hasSubject: Boolean = false,
    val originalFileName: String = "original.webp"
) {
    fun clamped(): AutoDepthWallpaperState = copy(
        clockScale = finiteOr(clockScale, 1.0f).coerceIn(MIN_CLOCK_SCALE, MAX_CLOCK_SCALE),
        clockOffsetY = finiteOr(clockOffsetY, 0f).coerceIn(MIN_CLOCK_OFFSET_Y, MAX_CLOCK_OFFSET_Y)
    )

    val isDepthActiveForLock: Boolean
        get() = depthEnabled && hasSubject && applyToLockScreen && !wallpaperId.isNullOrBlank()

    val isDepthActiveForHome: Boolean
        get() = depthEnabled && hasSubject && applyToHomeScreen && !wallpaperId.isNullOrBlank()

    val isCustomWallpaperActiveForLock: Boolean
        get() = applyToLockScreen && !wallpaperId.isNullOrBlank()

    val isCustomWallpaperActiveForHome: Boolean
        get() = applyToHomeScreen && !wallpaperId.isNullOrBlank()

    fun toMeta(createdAtMs: Long = System.currentTimeMillis()): DepthWallpaperMeta {
        val safe = clamped()
        val targets = buildList {
            if (safe.applyToLockScreen) add(TARGET_LOCK)
            if (safe.applyToHomeScreen) add(TARGET_HOME)
        }
        return DepthWallpaperMeta(
            hasSubject = safe.hasSubject,
            clockScale = safe.clockScale,
            clockOffsetY = safe.clockOffsetY,
            parallaxEnabled = safe.parallaxEnabled,
            depthEnabled = safe.depthEnabled,
            targets = targets,
            originalFileName = safe.originalFileName,
            createdAtMs = createdAtMs
        )
    }

    companion object {
        const val MIN_CLOCK_SCALE = 0.55f
        const val MAX_CLOCK_SCALE = 1.45f
        const val MIN_CLOCK_OFFSET_Y = -0.18f
        const val MAX_CLOCK_OFFSET_Y = 0.22f
        const val TARGET_LOCK = "lock"
        const val TARGET_HOME = "home"

        private fun finiteOr(value: Float, fallback: Float): Float =
            if (value.isFinite()) value else fallback
    }
}

/**
 * Serialized to `filesDir/depth_wallpapers/<wallpaperId>/meta.json`.
 */
data class DepthWallpaperMeta(
    val hasSubject: Boolean,
    val clockScale: Float,
    val clockOffsetY: Float,
    val parallaxEnabled: Boolean,
    val depthEnabled: Boolean,
    val targets: List<String>,
    val originalFileName: String = "original.webp",
    val createdAtMs: Long = System.currentTimeMillis()
) {
    val applyToLockScreen: Boolean get() = targets.contains(AutoDepthWallpaperState.TARGET_LOCK)
    val applyToHomeScreen: Boolean get() = targets.contains(AutoDepthWallpaperState.TARGET_HOME)

    fun toJsonString(): String {
        val arr = JSONArray()
        targets.forEach { arr.put(it) }
        return JSONObject().apply {
            put("hasSubject", hasSubject)
            put("clockScale", clockScale.toDouble())
            put("clockOffsetY", clockOffsetY.toDouble())
            put("parallaxEnabled", parallaxEnabled)
            put("depthEnabled", depthEnabled)
            put("targets", arr)
            put("originalFileName", originalFileName)
            put("createdAtMs", createdAtMs)
        }.toString(2)
    }

    companion object {
        fun fromJsonString(raw: String): DepthWallpaperMeta? = try {
            val obj = JSONObject(raw)
            val targetsArr = obj.optJSONArray("targets")
            val targets = if (targetsArr != null) {
                buildList {
                    for (i in 0 until targetsArr.length()) {
                        val t = targetsArr.optString(i)
                        if (t.isNotBlank()) add(t)
                    }
                }
            } else {
                listOf(AutoDepthWallpaperState.TARGET_LOCK, AutoDepthWallpaperState.TARGET_HOME)
            }
            DepthWallpaperMeta(
                hasSubject = obj.optBoolean("hasSubject", false),
                clockScale = obj.optDouble("clockScale", 1.0).toFloat()
                    .coerceIn(AutoDepthWallpaperState.MIN_CLOCK_SCALE, AutoDepthWallpaperState.MAX_CLOCK_SCALE),
                clockOffsetY = obj.optDouble("clockOffsetY", 0.0).toFloat()
                    .coerceIn(AutoDepthWallpaperState.MIN_CLOCK_OFFSET_Y, AutoDepthWallpaperState.MAX_CLOCK_OFFSET_Y),
                parallaxEnabled = obj.optBoolean("parallaxEnabled", true),
                depthEnabled = obj.optBoolean("depthEnabled", false),
                targets = targets,
                originalFileName = obj.optString("originalFileName", "original.webp")
                    .ifBlank { "original.webp" },
                createdAtMs = obj.optLong("createdAtMs", 0L)
            )
        } catch (_: Throwable) {
            null
        }
    }
}

data class AutoDepthProcessingState(
    val isProcessing: Boolean = false,
    val message: String? = null
)

data class CachedDepthBitmaps(
    val wallpaperId: String,
    val original: Bitmap?,
    val subject: Bitmap?,
    val meta: DepthWallpaperMeta?
)

sealed class DepthSegmentationResult {
    data class Success(val subjectBitmap: Bitmap, val coverageFraction: Float) : DepthSegmentationResult()
    data class NoSubject(val reason: String, val coverageFraction: Float = 0f) : DepthSegmentationResult()
    data class Error(val message: String, val cause: Throwable? = null) : DepthSegmentationResult()
}
