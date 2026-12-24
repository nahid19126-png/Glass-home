package com.example.ui.recents

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache

/**
 * Lightweight in-memory snapshot cache for Recent Apps cards.
 * Automatically scales budget down on low-RAM / 4GB mid-range devices to avoid memory pressure.
 */
object RecentsSnapshotStore {

    private var cache: LruCache<String, Bitmap>? = null

    private fun ensureCache(context: Context): LruCache<String, Bitmap> {
        cache?.let { return it }
        val maxKb = try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val lowRam = am?.isLowRamDevice == true
            val memClassMb = am?.memoryClass ?: 128
            if (lowRam) {
                4 * 1024
            } else {
                ((memClassMb * 1024) / 16).coerceIn(6 * 1024, 24 * 1024)
            }
        } catch (_: Throwable) {
            8 * 1024
        }
        return object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return (value.allocationByteCount / 1024).coerceAtLeast(1)
            }
        }.also { cache = it }
    }

    fun get(context: Context, packageName: String): Bitmap? {
        if (packageName.isBlank()) return null
        val bmp = ensureCache(context).get(packageName)
        return if (bmp != null && !bmp.isRecycled) bmp else null
    }

    fun put(context: Context, packageName: String, bitmap: Bitmap) {
        if (packageName.isBlank() || bitmap.isRecycled) return
        ensureCache(context).put(packageName, bitmap)
    }

    fun remove(context: Context, packageName: String) {
        if (packageName.isBlank()) return
        ensureCache(context).remove(packageName)
    }

    fun clear() {
        cache?.evictAll()
    }
}
