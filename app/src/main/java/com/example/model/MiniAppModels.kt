package com.example.model

import androidx.annotation.StringRes
import com.example.R

enum class MiniAppType(
    val key: String,
    @StringRes val titleRes: Int,
    val defaultUrl: String? = null
) {
    MINI_BROWSER("mini_browser", R.string.mini_app_browser, "about:glass"),
    QUICK_NOTES("quick_notes", R.string.mini_app_notes),
    MINI_DIALER("mini_dialer", R.string.mini_app_dialer),
    FLASHLIGHT_UTILITY("flashlight_utility", R.string.mini_app_flashlight),
    MINI_CAMERA("mini_camera", R.string.mini_app_camera),
    CALCULATOR("calculator", R.string.mini_app_calculator),
    MUSIC_PLAYER("music_player", R.string.mini_app_music),
    FILE_VIEWER("file_viewer", R.string.mini_app_files);

    fun suggestedCompanion(): MiniAppType = when (this) {
        MINI_BROWSER -> QUICK_NOTES
        QUICK_NOTES -> MINI_BROWSER
        MINI_DIALER -> QUICK_NOTES
        FLASHLIGHT_UTILITY -> MINI_CAMERA
        MINI_CAMERA -> FLASHLIGHT_UTILITY
        CALCULATOR -> QUICK_NOTES
        MUSIC_PLAYER -> MINI_BROWSER
        FILE_VIEWER -> CALCULATOR
    }

    companion object {
        fun fromKey(key: String?): MiniAppType? =
            entries.firstOrNull { it.key == key }
    }
}

data class ResolvedMiniApp(
    val type: MiniAppType,
    val title: String,
    val initialUrl: String? = null
)
