package com.example.model

/**
 * Persisted descriptor for a real Android AppWidget placed on the Home screen via AppWidgetHost.
 */
data class PlacedAppWidget(
    val appWidgetId: Int,
    val providerComponent: String,
    val label: String,
    val colSpan: Int = 2,
    val rowSpan: Int = 2,
    val heightDp: Int = 140,
    val pageIndex: Int = 0
)
