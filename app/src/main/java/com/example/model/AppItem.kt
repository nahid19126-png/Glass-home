package com.example.model

import android.content.ComponentName
import android.graphics.drawable.Drawable

data class AppItem(
    val packageName: String,
    val activityName: String,
    val label: String,
    val icon: Drawable?,
    val styleOverride: IconStylePreset? = null,
    val tintOverride: Int? = null,
    val iconScale: Float = 0.64f,
    val isSystemGame: Boolean = false,
    val isResizableActivity: Boolean = true,
    val miniAppType: MiniAppType? = null,
    val initialUrl: String? = null,
    val isLauncherSettingsApp: Boolean = false
) {
    val componentName: ComponentName
        get() = ComponentName(packageName, activityName)

    val isBuiltInMiniApp: Boolean
        get() = miniAppType != null
}
