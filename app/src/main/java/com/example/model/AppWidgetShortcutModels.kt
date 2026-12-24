package com.example.model

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.example.R

enum class AppWidgetSizePreset(
    val key: String,
    val colSpan: Int,
    val rowSpan: Int,
    val slotCount: Int,
    @StringRes val labelRes: Int
) {
    SIZE_1X1("1x1", 1, 1, 0, R.string.app_widget_size_1x1),
    SIZE_2X1("2x1", 2, 1, 2, R.string.app_widget_size_2x1),
    SIZE_3X1("3x1", 3, 1, 3, R.string.app_widget_size_3x1),
    SIZE_2X2("2x2", 2, 2, 4, R.string.app_widget_size_2x2);

    companion object {
        fun fromKey(key: String?): AppWidgetSizePreset =
            entries.firstOrNull { it.key == key } ?: SIZE_1X1
    }
}

data class AppShortcutOption(
    val id: String,
    @StringRes val labelRes: Int,
    @DrawableRes val iconRes: Int,
    val actionKey: String
)

data class AppWidgetTileConfig(
    val packageName: String,
    val sizePreset: AppWidgetSizePreset = AppWidgetSizePreset.SIZE_1X1,
    val slotActionIds: List<String?> = emptyList()
)
