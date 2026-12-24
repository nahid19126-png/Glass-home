package com.example.model

import androidx.annotation.StringRes
import com.example.R

enum class RecentsLayoutMode(
    val key: String,
    @StringRes val labelRes: Int
) {
    VERTICALLY("vertically", R.string.recents_layout_vertically),
    HORIZONTALLY("horizontally", R.string.recents_layout_horizontally),
    STACK("stack", R.string.recents_layout_stack);

    companion object {
        fun fromKey(key: String?): RecentsLayoutMode =
            entries.firstOrNull { it.key == key } ?: STACK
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
    }
) {
    /**
     * Single source of truth for whether a given app's Recents card should be privacy-blurred.
     */
    fun isPackageBlurred(packageName: String): Boolean = when (previewMode) {
        RecentsPreviewMode.ALL_CLEAR -> false
        RecentsPreviewMode.ALL_BLURRED -> true
        RecentsPreviewMode.SELECTED_APPS_BLURRED -> packageName in blurredPackages
    }

    companion object {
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
