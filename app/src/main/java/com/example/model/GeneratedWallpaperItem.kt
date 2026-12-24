package com.example.model

/**
 * Persistent record for an AI-generated 3-Layer Depth wallpaper pair (far backdrop + foreground subject cutout).
 */
data class GeneratedWallpaperItem(
    val id: String,
    val prompt: String,
    val styleTag: String,
    val backgroundPath: String,
    val foregroundPath: String,
    val createdAtMs: Long
)
