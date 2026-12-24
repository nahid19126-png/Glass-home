package com.example.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class DepthLayerMode(val key: String) {
    THREE_LAYER("3_layer"),
    FOUR_LAYER("4_layer");

    companion object {
        fun fromKey(key: String?): DepthLayerMode =
            entries.firstOrNull { it.key == key } ?: THREE_LAYER
    }
}

data class DepthWallpaperConfig(
    val mode: DepthLayerMode = DepthLayerMode.THREE_LAYER,
    val subjectUri: String? = null,
    val subjectScale: Float = 1.0f,
    val subjectRotationDeg: Float = 0f,
    val subjectOffsetXFraction: Float = 0f,
    val subjectOffsetYFraction: Float = 0f,
    val allowNotificationOverlapClock: Boolean = true,
    val upperCustomizationBudgetFraction: Float = MAX_UPPER_CUSTOMIZATION_BUDGET
) {
    fun clamped(): DepthWallpaperConfig = copy(
        subjectScale = finiteOr(subjectScale, 1.0f).coerceIn(MIN_SUBJECT_SCALE, MAX_SUBJECT_SCALE),
        subjectRotationDeg = finiteOr(subjectRotationDeg, 0f).coerceIn(MIN_SUBJECT_ROTATION_DEG, MAX_SUBJECT_ROTATION_DEG),
        subjectOffsetXFraction = finiteOr(subjectOffsetXFraction, 0f).coerceIn(MIN_SUBJECT_OFFSET_FRAC, MAX_SUBJECT_OFFSET_FRAC),
        subjectOffsetYFraction = finiteOr(subjectOffsetYFraction, 0f).coerceIn(MIN_SUBJECT_OFFSET_FRAC, MAX_SUBJECT_OFFSET_FRAC),
        upperCustomizationBudgetFraction = finiteOr(
            upperCustomizationBudgetFraction,
            MAX_UPPER_CUSTOMIZATION_BUDGET
        ).coerceIn(MIN_UPPER_CUSTOMIZATION_BUDGET, MAX_UPPER_CUSTOMIZATION_BUDGET)
    )

    companion object {
        const val MIN_SUBJECT_SCALE = 0.50f
        const val MAX_SUBJECT_SCALE = 2.20f
        const val MIN_SUBJECT_ROTATION_DEG = -45f
        const val MAX_SUBJECT_ROTATION_DEG = 45f
        const val MIN_SUBJECT_OFFSET_FRAC = -0.45f
        const val MAX_SUBJECT_OFFSET_FRAC = 0.45f
        const val MIN_UPPER_CUSTOMIZATION_BUDGET = 0.45f
        const val MAX_UPPER_CUSTOMIZATION_BUDGET = 0.80f

        private fun finiteOr(v: Float, fallback: Float): Float =
            if (v.isFinite()) v else fallback
    }
}

/**
 * Pure Z-order, split Hour/Minute, and Lock Screen notification bounds geometry.
 * Ensures strict depth honesty (Minute NEVER auto-jumps above Subject) and prevents
 * notification/clock overlap from ever altering or colliding with the Fingerprint Sensor.
 */
object LockDepthGeometryMath {
    // Exact elevation ordering (dp multipliers) across 3-Layer & 4-Layer modes
    const val Z_WALLPAPER_BACKGROUND_DP = 0f
    const val Z_MINUTE_CLOCK_OR_COMBINED_DP = 2f
    const val Z_FOREGROUND_SUBJECT_DP = 4f
    const val Z_SUBJECT_DISABLED_BELOW_CLOCK_DP = 0.8f
    const val Z_HOUR_CLOCK_TOP_DP = 5f
    const val Z_CLOCK_EDIT_OVERLAY_DP = 5.5f
    const val Z_LOCK_FOREGROUND_UI_DP = 6f
    const val Z_LOCK_BOTTOM_DOCK_AND_FP_DP = 8f

    data class SplitClockText(
        val combinedText: String,
        val hourText: String,
        val minuteText: String
    )

    data class NotificationBounds(
        val topPx: Int,
        val maxAvailableHeightPx: Int
    )

    fun formatSplitClock(date: Date, is24Hour: Boolean = false): SplitClockText {
        val hourPattern = if (is24Hour) "HH" else "h"
        val hourStr = SimpleDateFormat(hourPattern, Locale.getDefault()).format(date)
        val minuteStr = SimpleDateFormat("mm", Locale.getDefault()).format(date)
        return SplitClockText(
            combinedText = "$hourStr:$minuteStr",
            hourText = hourStr,
            minuteText = minuteStr
        )
    }

    fun computeNotificationBounds(
        containerHeightPx: Float,
        statusBarTopPx: Float,
        clockBottomPx: Float,
        dockClearanceTopPx: Float,
        allowOverlapClock: Boolean,
        density: Float
    ): NotificationBounds {
        val safeDensity = density.takeIf { it.isFinite() && it > 0f } ?: 1f
        val topCameraBandBottom = statusBarTopPx + (52f * safeDensity)
        val effectiveTop = if (allowOverlapClock) {
            topCameraBandBottom
        } else {
            maxOf(topCameraBandBottom, clockBottomPx + (14f * safeDensity))
        }
        val minHeightPx = (56f * safeDensity).roundToInt()
        val rawHeight = (dockClearanceTopPx - effectiveTop).roundToInt()
        val maxAvail = rawHeight.coerceAtLeast(minHeightPx)
        val safeTop = effectiveTop.roundToInt()
            .coerceIn(topCameraBandBottom.roundToInt(), (containerHeightPx - minHeightPx).roundToInt().coerceAtLeast(0))
        return NotificationBounds(
            topPx = safeTop,
            maxAvailableHeightPx = maxAvail
        )
    }

    fun clampElementOffsetYFraction(
        requestedFraction: Float,
        containerHeightPx: Float,
        baseTopPx: Float,
        scaledElementHeightPx: Float,
        topSafeFloorPx: Float,
        upperBudgetFraction: Float,
        minFraction: Float,
        maxFraction: Float
    ): Float {
        if (!requestedFraction.isFinite() || containerHeightPx <= 1f) {
            return 0f.coerceIn(minFraction, maxFraction)
        }
        val budget = upperBudgetFraction.coerceIn(
            DepthWallpaperConfig.MIN_UPPER_CUSTOMIZATION_BUDGET,
            DepthWallpaperConfig.MAX_UPPER_CUSTOMIZATION_BUDGET
        )
        val budgetBottomPx = containerHeightPx * budget
        val minDyPx = (topSafeFloorPx - baseTopPx)
        val maxDyPx = (budgetBottomPx - scaledElementHeightPx - baseTopPx).coerceAtLeast(minDyPx)
        val clampedPx = (requestedFraction * containerHeightPx).coerceIn(minDyPx, maxDyPx)
        return (clampedPx / containerHeightPx).coerceIn(minFraction, maxFraction)
    }
}
