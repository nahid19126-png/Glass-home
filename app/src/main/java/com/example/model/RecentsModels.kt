package com.example.model

import androidx.annotation.StringRes
import com.example.R

enum class RecentsLayoutMode(
    val key: String,
    @StringRes val labelRes: Int
) {
    VERTICALLY("vertically", R.string.recents_layout_vertically),
    HORIZONTALLY("horizontally", R.string.recents_layout_horizontally),
    STACK("stack", R.string.recents_layout_stack),
    SLIDE("slide", R.string.recents_layout_slide);

    companion object {
        fun fromKey(key: String?): RecentsLayoutMode =
            entries.firstOrNull { it.key == key } ?: STACK
    }
}

enum class RecentsNavMode(
    val key: String,
    @StringRes val labelRes: Int
) {
    THREE_BUTTON("three_button", R.string.recents_nav_three_button),
    GESTURE_LINE("gesture_line", R.string.recents_nav_gesture_line);

    companion object {
        fun fromKey(key: String?): RecentsNavMode =
            entries.firstOrNull { it.key == key } ?: THREE_BUTTON
    }
}

enum class RecentsAnimationSpeed(
    val key: String,
    @StringRes val labelRes: Int,
    val durationScale: Float
) {
    FAST("fast", R.string.recents_speed_fast, 0.65f),
    SMOOTH("smooth", R.string.recents_speed_smooth, 1.0f);

    companion object {
        fun fromKey(key: String?): RecentsAnimationSpeed =
            entries.firstOrNull { it.key == key } ?: SMOOTH
    }
}

/**
 * Controls how Recent Apps card previews protect sensitive content.
 */
enum class RecentsPreviewMode(
    val key: String,
    @StringRes val labelRes: Int,
    @StringRes val descriptionRes: Int
) {
    ALL_CLEAR("all_clear", R.string.recents_preview_mode_clear, R.string.recents_preview_mode_clear_sub),
    ALL_BLURRED("all_blurred", R.string.recents_preview_mode_blurred, R.string.recents_preview_mode_blurred_sub),
    SELECTED_APPS_BLURRED("selected_apps_blurred", R.string.recents_preview_mode_selective, R.string.recents_preview_mode_selective_sub);

    companion object {
        fun fromKey(key: String?): RecentsPreviewMode? =
            entries.firstOrNull { it.key == key }
    }
}

data class RecentsConfig(
    val layoutMode: RecentsLayoutMode = RecentsLayoutMode.STACK,
    val showMemoryStatus: Boolean = true,
    val blurAppPreviews: Boolean = false,
    val blurredPackages: Set<String> = emptySet(),
    val previewMode: RecentsPreviewMode = if (blurAppPreviews) {
        RecentsPreviewMode.ALL_BLURRED
    } else if (blurredPackages.isNotEmpty()) {
        RecentsPreviewMode.SELECTED_APPS_BLURRED
    } else {
        RecentsPreviewMode.ALL_CLEAR
    },
    val coexistenceOverlayEnabled: Boolean = false,
    val navMode: RecentsNavMode = RecentsNavMode.THREE_BUTTON,
    val realThumbnailLimit: Int = DEFAULT_REAL_THUMBNAIL_LIMIT,
    val animationSpeed: RecentsAnimationSpeed = RecentsAnimationSpeed.SMOOTH,
    val captureAllowedPackages: Set<String> = emptySet(),
    val gestureLineOffsetBottomDp: Int = DEFAULT_GESTURE_OFFSET_DP
) {
    /**
     * Single source of truth for whether a given app's Recents card should be privacy-blurred.
     */
    fun isPackageBlurred(packageName: String): Boolean = when (previewMode) {
        RecentsPreviewMode.ALL_CLEAR -> false
        RecentsPreviewMode.ALL_BLURRED -> true
        RecentsPreviewMode.SELECTED_APPS_BLURRED -> packageName in blurredPackages
    }

    /**
     * Strict privacy-by-default capture gate:
     * Only captures apps explicitly allowed by the user AND not blocked by privacy blur mode.
     */
    fun canCapturePackage(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        if (previewMode == RecentsPreviewMode.ALL_BLURRED) return false
        if (isPackageBlurred(packageName)) return false
        return packageName in captureAllowedPackages
    }

    fun durationMs(baseMs: Long): Long =
        (baseMs * animationSpeed.durationScale).toLong().coerceAtLeast(80L)

    fun sanitized(): RecentsConfig = copy(
        realThumbnailLimit = realThumbnailLimit.coerceIn(MIN_REAL_THUMBNAIL_LIMIT, MAX_REAL_THUMBNAIL_LIMIT),
        gestureLineOffsetBottomDp = gestureLineOffsetBottomDp.coerceIn(MIN_GESTURE_OFFSET_DP, MAX_GESTURE_OFFSET_DP)
    )

    companion object {
        const val MIN_REAL_THUMBNAIL_LIMIT = 3
        const val MAX_REAL_THUMBNAIL_LIMIT = 5
        const val DEFAULT_REAL_THUMBNAIL_LIMIT = 3
        const val MIN_GESTURE_OFFSET_DP = 16
        const val MAX_GESTURE_OFFSET_DP = 96
        const val DEFAULT_GESTURE_OFFSET_DP = 28

        /**
         * Default sensitive messaging apps pre-selected when the user enables Selective App Blur.
         */
        val DEFAULT_SENSITIVE_APPS: Map<String, String> = linkedMapOf(
            "com.imo.android.imoim" to "IMO",
            "com.whatsapp" to "WhatsApp",
            "com.facebook.orca" to "Messenger"
        )
    }
}

data class RecentAppEntry(
    val packageName: String,
    val activityName: String,
    val label: String,
    val lastUsedAtMs: Long,
    val miniAppTypeKey: String? = null,
    val initialUrl: String? = null,
    val launchModeTag: String = MODE_FULLSCREEN,
    val previewSubtitle: String = ""
) {
    companion object {
        const val MODE_FULLSCREEN = "fullscreen"
        const val MODE_POPUP = "popup"
        const val MODE_SPLIT = "split"
        const val MODE_EXTERNAL = "external"
    }
}
