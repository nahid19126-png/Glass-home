package com.example.ui.recents

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import kotlin.math.abs
import kotlin.math.min

/**
 * Lightweight, zero-bitmap Canvas renderer that produces realistic, full-bleed
 * last-page mobile app screens for Recents cards whenever no live TaskSnapshot
 * bitmap is cached. Keeps memory footprint near zero on 4GB RAM mid-range devices.
 */
class RecentsLastPagePreviewDrawable(
    context: Context,
    private val appTitle: String,
    private val packageName: String,
    private val subtitle: String,
    private val launchModeTag: String
) : Drawable() {

    private enum class PreviewTemplate {
        MESSAGES,
        DIALER,
        CALCULATOR,
        BROWSER,
        NOTES,
        GALLERY,
        FILES,
        MEDIA,
        CLOCK,
        MAPS,
        AI_CHAT,
        STORE,
        SOCIAL,
        MAIL,
        SETTINGS,
        GENERIC
    }

    private val density = context.resources.displayMetrics.density
    private val template = detectTemplate(appTitle, packageName)
    private val accentColor = resolveAccentColor(template, packageName, appTitle)
    private val rect = RectF()
    private val rect2 = RectF()
    private val path = Path()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isSubpixelText = true
    }

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 4f || h <= 4f) return

        // Base dark surface matching modern OS dark-mode app frames
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            0xFF0E121B.toInt(),
            0xFF090C13.toInt(),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        fillPaint.shader = null

        when (template) {
            PreviewTemplate.MESSAGES -> drawMessages(canvas, w, h)
            PreviewTemplate.DIALER -> drawDialer(canvas, w, h)
            PreviewTemplate.CALCULATOR -> drawCalculator(canvas, w, h)
            PreviewTemplate.BROWSER -> drawBrowser(canvas, w, h)
            PreviewTemplate.NOTES -> drawNotes(canvas, w, h)
            PreviewTemplate.GALLERY -> drawGallery(canvas, w, h)
            PreviewTemplate.FILES -> drawFiles(canvas, w, h)
            PreviewTemplate.MEDIA -> drawMedia(canvas, w, h)
            PreviewTemplate.CLOCK -> drawClock(canvas, w, h)
            PreviewTemplate.MAPS -> drawMaps(canvas, w, h)
            PreviewTemplate.AI_CHAT -> drawAiChat(canvas, w, h)
            PreviewTemplate.STORE -> drawStore(canvas, w, h)
            PreviewTemplate.SOCIAL -> drawSocial(canvas, w, h)
            PreviewTemplate.MAIL -> drawMail(canvas, w, h)
            PreviewTemplate.SETTINGS -> drawSettings(canvas, w, h)
            PreviewTemplate.GENERIC -> drawGeneric(canvas, w, h)
        }
    }

    private fun drawStatusChrome(canvas: Canvas, w: Float, color: Int = 0x99FFFFFF.toInt()) {
        fillPaint.color = color
        // Tiny left clock bar & right signal dots for authentic full-screen illusion
        rect.set(w * 0.07f, w * 0.036f, w * 0.16f, w * 0.056f)
        canvas.drawRoundRect(rect, w * 0.01f, w * 0.01f, fillPaint)
        rect.set(w * 0.80f, w * 0.036f, w * 0.93f, w * 0.056f)
        canvas.drawRoundRect(rect, w * 0.01f, w * 0.01f, fillPaint)
    }

    private fun drawMessages(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF0A0D14.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textSize = w * 0.095f
        textPaint.color = 0xFFF1F5F9.toInt()
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("Messages", w * 0.06f, h * 0.125f, textPaint)

        // Search pill
        fillPaint.color = 0xFF1A2232.toInt()
        rect.set(w * 0.05f, h * 0.155f, w * 0.95f, h * 0.215f)
        canvas.drawRoundRect(rect, h * 0.03f, h * 0.03f, fillPaint)
        textPaint.textSize = w * 0.046f
        textPaint.color = 0x80CBD5E1.toInt()
        canvas.drawText("Search conversations", w * 0.13f, h * 0.193f, textPaint)

        val senders = arrayOf("Alex Chen", "Maya Patel", "Team Updates", "Mom", "Bank Alert")
        val snippets = arrayOf(
            "On my way in 10 mins!",
            "Sent you the new deck",
            "Build passed on main",
            "Call me when free",
            "Payment confirmed"
        )
        val times = arrayOf("2m", "18m", "1h", "3h", "Yesterday")
        val avatars = intArrayOf(
            0xFF38BDF8.toInt(), 0xFFF472B6.toInt(), 0xFF34D399.toInt(),
            0xFFA78BFA.toInt(), 0xFFFBBF24.toInt()
        )

        var y = h * 0.255f
        val rowH = h * 0.115f
        for (i in senders.indices) {
            if (y + rowH > h * 0.87f) break
            // Avatar circle
            fillPaint.color = avatars[i]
            val r = w * 0.068f
            canvas.drawCircle(w * 0.125f, y + rowH * 0.42f, r, fillPaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textPaint.textSize = w * 0.055f
            textPaint.color = 0xFF0A0F1A.toInt()
            canvas.drawText(senders[i].take(1), w * 0.125f, y + rowH * 0.49f, textPaint)

            // Text
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textPaint.textSize = w * 0.052f
            textPaint.color = 0xFFF8FAFC.toInt()
            canvas.drawText(senders[i], w * 0.225f, y + rowH * 0.36f, textPaint)

            textPaint.typeface = Typeface.SANS_SERIF
            textPaint.textSize = w * 0.042f
            textPaint.color = 0x99CBD5E1.toInt()
            canvas.drawText(snippets[i], w * 0.225f, y + rowH * 0.63f, textPaint)

            textPaint.textAlign = Paint.Align.RIGHT
            textPaint.textSize = w * 0.036f
            textPaint.color = if (i < 2) 0xFF60A5FA.toInt() else 0x66CBD5E1.toInt()
            canvas.drawText(times[i], w * 0.94f, y + rowH * 0.36f, textPaint)
            if (i < 2) {
                fillPaint.color = 0xFF38BDF8.toInt()
                canvas.drawCircle(w * 0.91f, y + rowH * 0.60f, w * 0.014f, fillPaint)
            }
            y += rowH
        }

        // Compose FAB
        fillPaint.color = 0xFF2563EB.toInt()
        rect.set(w * 0.64f, h * 0.86f, w * 0.93f, h * 0.945f)
        canvas.drawRoundRect(rect, w * 0.06f, w * 0.06f, fillPaint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = Color.WHITE
        textPaint.textSize = w * 0.046f
        canvas.drawText("Start chat", rect.centerX(), rect.centerY() + w * 0.016f, textPaint)
    }

    private fun drawDialer(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF07090F.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textSize = w * 0.068f
        textPaint.color = Color.WHITE
        canvas.drawText("Recents", w * 0.5f, h * 0.11f, textPaint)

        // Search box
        fillPaint.color = 0xFF1A1F2B.toInt()
        rect.set(w * 0.06f, h * 0.14f, w * 0.94f, h * 0.195f)
        canvas.drawRoundRect(rect, h * 0.028f, h * 0.028f, fillPaint)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = w * 0.043f
        textPaint.color = 0x80CBD5E1.toInt()
        canvas.drawText("Search contacts", w * 0.12f, h * 0.175f, textPaint)

        val calls = arrayOf("+880 1629-1094", "Home", "Office Desk")
        val sub = arrayOf("12:30 PM • Mobile", "11:44 AM • Incoming", "10:11 AM • Outgoing")
        var y = h * 0.225f
        for (i in calls.indices) {
            fillPaint.color = 0xFFE2E8F0.toInt()
            canvas.drawCircle(w * 0.12f, y + h * 0.028f, w * 0.048f, fillPaint)
            textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textPaint.textSize = w * 0.048f
            textPaint.color = Color.WHITE
            canvas.drawText(calls[i], w * 0.21f, y + h * 0.024f, textPaint)
            textPaint.typeface = Typeface.SANS_SERIF
            textPaint.textSize = w * 0.036f
            textPaint.color = 0x99CBD5E1.toInt()
            canvas.drawText(sub[i], w * 0.21f, y + h * 0.052f, textPaint)
            y += h * 0.088f
        }

        // Crisp 3x4 keypad like reference 40072
        val keys = arrayOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#")
        val startY = h * 0.50f
        val cellH = h * 0.078f
        val r = min(w * 0.095f, cellH * 0.44f)
        for (idx in keys.indices) {
            val row = idx / 3
            val col = idx % 3
            val cx = w * (0.24f + col * 0.26f)
            val cy = startY + row * cellH + r
            fillPaint.color = 0xFF232630.toInt()
            canvas.drawCircle(cx, cy, r, fillPaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textPaint.textSize = w * 0.072f
            textPaint.color = Color.WHITE
            canvas.drawText(keys[idx], cx, cy + w * 0.024f, textPaint)
        }

        // Dual SIM green call pills
        fillPaint.color = 0xFF22C55E.toInt()
        rect.set(w * 0.24f, h * 0.835f, w * 0.76f, h * 0.895f)
        canvas.drawRoundRect(rect, h * 0.03f, h * 0.03f, fillPaint)
        strokePaint.color = 0x80FFFFFF.toInt()
        strokePaint.strokeWidth = 1f * density
        canvas.drawLine(w * 0.50f, rect.top + 8f, w * 0.50f, rect.bottom - 8f, strokePaint)
        textPaint.textSize = w * 0.042f
        textPaint.color = Color.WHITE
        canvas.drawText("SIM 1", w * 0.37f, rect.centerY() + w * 0.015f, textPaint)
        canvas.drawText("SIM 2", w * 0.63f, rect.centerY() + w * 0.015f, textPaint)

        // Bottom tabs
        textPaint.textSize = w * 0.036f
        textPaint.color = Color.WHITE
        canvas.drawText("Recents", w * 0.20f, h * 0.955f, textPaint)
        textPaint.color = 0x80CBD5E1.toInt()
        canvas.drawText("Contacts", w * 0.50f, h * 0.955f, textPaint)
        canvas.drawText("Keypad", w * 0.80f, h * 0.955f, textPaint)
    }

    private fun drawCalculator(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF000000.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textSize = w * 0.052f
        textPaint.color = Color.WHITE
        canvas.drawText("Calculator", w * 0.07f, h * 0.11f, textPaint)
        textPaint.color = 0x8094A3B8.toInt()
        canvas.drawText("Converter", w * 0.38f, h * 0.11f, textPaint)

        // Big readout
        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.textSize = w * 0.065f
        textPaint.color = 0x8094A3B8.toInt()
        canvas.drawText("1,248 + 392", w * 0.92f, h * 0.29f, textPaint)
        textPaint.textSize = w * 0.18f
        textPaint.color = Color.WHITE
        canvas.drawText("1,640", w * 0.92f, h * 0.41f, textPaint)

        // 4x5 rounded button grid
        val labels = arrayOf(
            "C", "⌫", "%", "÷",
            "7", "8", "9", "×",
            "4", "5", "6", "−",
            "1", "2", "3", "+",
            "00", "0", ".", "="
        )
        val gridTop = h * 0.47f
        val gap = w * 0.032f
        val cellW = (w - gap * 5f) / 4f
        val cellH = (h * 0.49f - gap * 4f) / 5f
        val radius = cellW * 0.34f
        textPaint.textAlign = Paint.Align.CENTER

        for (idx in labels.indices) {
            val r = idx / 4
            val c = idx % 4
            val left = gap + c * (cellW + gap)
            val top = gridTop + r * (cellH + gap)
            rect.set(left, top, left + cellW, top + cellH)
            fillPaint.color = when {
                idx == 19 -> 0xFFEA580C.toInt()
                c == 3 || r == 0 -> 0xFF2B2E38.toInt()
                else -> 0xFF191B22.toInt()
            }
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
            textPaint.textSize = w * 0.065f
            textPaint.color = when {
                idx == 19 -> Color.WHITE
                c == 3 || r == 0 -> 0xFFFB923C.toInt()
                else -> 0xFFF1F5F9.toInt()
            }
            canvas.drawText(labels[idx], rect.centerX(), rect.centerY() + w * 0.022f, textPaint)
        }
    }

    private fun drawBrowser(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF0E131D.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        // Omnibox pill
        fillPaint.color = 0xFF202736.toInt()
        rect.set(w * 0.05f, h * 0.09f, w * 0.95f, h * 0.15f)
        canvas.drawRoundRect(rect, h * 0.03f, h * 0.03f, fillPaint)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.SANS_SERIF
        textPaint.textSize = w * 0.044f
        textPaint.color = 0xFFE2E8F0.toInt()
        val displayUrl = subtitle.takeIf { it.contains('.') && !it.startsWith("com.") } ?: "Search or type web address"
        canvas.drawText(displayUrl.take(26), w * 0.11f, h * 0.128f, textPaint)

        // Shortcuts row
        val chipColors = intArrayOf(0xFF2563EB.toInt(), 0xFFEF4444.toInt(), 0xFF10B981.toInt(), 0xFF8B5CF6.toInt())
        val chipLabels = arrayOf("News", "Videos", "Docs", "Maps")
        for (i in 0..3) {
            val cx = w * (0.16f + i * 0.225f)
            fillPaint.color = 0xFF1C2332.toInt()
            canvas.drawCircle(cx, h * 0.225f, w * 0.072f, fillPaint)
            fillPaint.color = chipColors[i]
            canvas.drawCircle(cx, h * 0.225f, w * 0.028f, fillPaint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = w * 0.034f
            textPaint.color = 0x99CBD5E1.toInt()
            canvas.drawText(chipLabels[i], cx, h * 0.285f, textPaint)
        }

        // Featured story card
        fillPaint.color = 0xFF18202F.toInt()
        rect.set(w * 0.05f, h * 0.32f, w * 0.95f, h * 0.64f)
        canvas.drawRoundRect(rect, w * 0.055f, w * 0.055f, fillPaint)
        fillPaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, h * 0.51f,
            0xFF1D4ED8.toInt(), 0xFF06B6D4.toInt(), Shader.TileMode.CLAMP
        )
        rect2.set(rect.left + w * 0.025f, rect.top + w * 0.025f, rect.right - w * 0.025f, h * 0.50f)
        canvas.drawRoundRect(rect2, w * 0.04f, w * 0.04f, fillPaint)
        fillPaint.shader = null
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textSize = w * 0.052f
        textPaint.color = Color.WHITE
        canvas.drawText("Featured story today", rect.left + w * 0.045f, h * 0.555f, textPaint)
        textPaint.textSize = w * 0.038f
        textPaint.color = 0x99CBD5E1.toInt()
        canvas.drawText("Tap to resume reading your open tab", rect.left + w * 0.045f, h * 0.598f, textPaint)

        // Second article row
        var y = h * 0.675f
        for (i in 0..1) {
            fillPaint.color = 0xFF18202F.toInt()
            rect.set(w * 0.05f, y, w * 0.95f, y + h * 0.115f)
            canvas.drawRoundRect(rect, w * 0.04f, w * 0.04f, fillPaint)
            fillPaint.color = if (i == 0) 0xFF334155.toInt() else 0xFF283548.toInt()
            rect2.set(w * 0.08f, y + h * 0.02f, w * 0.92f - w * 0.24f, y + h * 0.045f)
            canvas.drawRoundRect(rect2, w * 0.015f, w * 0.015f, fillPaint)
            fillPaint.color = 0xFF1E293B.toInt()
            rect2.set(w * 0.08f, y + h * 0.06f, w * 0.58f, y + h * 0.082f)
            canvas.drawRoundRect(rect2, w * 0.012f, w * 0.012f, fillPaint)
            fillPaint.color = if (i == 0) 0xFF0EA5E9.toInt() else 0xFF6366F1.toInt()
            rect2.set(w * 0.74f, y + h * 0.016f, w * 0.92f, y + h * 0.098f)
            canvas.drawRoundRect(rect2, w * 0.028f, w * 0.028f, fillPaint)
            y += h * 0.132f
        }
    }

    private fun drawNotes(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF0E1015.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textSize = w * 0.095f
        textPaint.color = Color.WHITE
        canvas.drawText("Notes", w * 0.06f, h * 0.125f, textPaint)

        val titles = arrayOf("Project checklist", "Reading list", "Weekend plan", "Meeting summary")
        val lines = arrayOf(
            "Ship glass recents polish",
            "Design systems & motion",
            "Coffee, trail run, dinner",
            "Final sprint review notes"
        )
        val dates = arrayOf("Today", "Yesterday", "Mon", "Nov 18")
        val tints = intArrayOf(0xFF1B1F29.toInt(), 0xFF1F2430.toInt(), 0xFF18222C.toInt(), 0xFF211E2A.toInt())

        var y = h * 0.175f
        val cardH = h * 0.155f
        for (i in titles.indices) {
            fillPaint.color = tints[i]
            rect.set(w * 0.05f, y, w * 0.95f, y + cardH)
            canvas.drawRoundRect(rect, w * 0.048f, w * 0.048f, fillPaint)
            fillPaint.color = accentColor
            rect2.set(w * 0.09f, y + h * 0.03f, w * 0.105f, y + cardH - h * 0.03f)
            canvas.drawRoundRect(rect2, w * 0.01f, w * 0.01f, fillPaint)

            textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textPaint.textSize = w * 0.052f
            textPaint.color = 0xFFF8FAFC.toInt()
            canvas.drawText(titles[i], w * 0.14f, y + cardH * 0.36f, textPaint)

            textPaint.typeface = Typeface.SANS_SERIF
            textPaint.textSize = w * 0.041f
            textPaint.color = 0xAACBD5E1.toInt()
            canvas.drawText(lines[i], w * 0.14f, y + cardH * 0.62f, textPaint)

            textPaint.textSize = w * 0.034f
            textPaint.color = 0x66CBD5E1.toInt()
            canvas.drawText(dates[i], w * 0.14f, y + cardH * 0.84f, textPaint)
            y += cardH + h * 0.025f
        }

        // Yellow FAB
        fillPaint.color = 0xFFF59E0B.toInt()
        canvas.drawCircle(w * 0.84f, h * 0.90f, w * 0.085f, fillPaint)
        strokePaint.color = 0xFF0A0C10.toInt()
        strokePaint.strokeWidth = w * 0.018f
        canvas.drawLine(w * 0.84f - w * 0.034f, h * 0.90f, w * 0.84f + w * 0.034f, h * 0.90f, strokePaint)
        canvas.drawLine(w * 0.84f, h * 0.90f - w * 0.034f, w * 0.84f, h * 0.90f + w * 0.034f, strokePaint)
    }

    private fun drawGallery(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF0B0D12.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textSize = w * 0.068f
        textPaint.color = Color.WHITE
        canvas.drawText("Screenshots", w * 0.06f, h * 0.13f, textPaint)

        val tileColors = arrayOf(
            intArrayOf(0xFF1E3A8A.toInt(), 0xFF38BDF8.toInt()),
            intArrayOf(0xFF312E81.toInt(), 0xFFA855F7.toInt()),
            intArrayOf(0xFF064E3B.toInt(), 0xFF34D399.toInt()),
            intArrayOf(0xFF7C2D12.toInt(), 0xFFFB923C.toInt()),
            intArrayOf(0xFF1E293B.toInt(), 0xFF64748B.toInt()),
            intArrayOf(0xFF831843.toInt(), 0xFFF472B6.toInt())
        )
        val gap = w * 0.025f
        val tileW = (w - gap * 4f) / 3f
        val tileH = tileW * 1.18f
        var y = h * 0.165f
        for (row in 0..1) {
            for (col in 0..2) {
                val idx = row * 3 + col
                val left = gap + col * (tileW + gap)
                rect.set(left, y, left + tileW, y + tileH)
                fillPaint.shader = LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    tileColors[idx][0], tileColors[idx][1], Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(rect, w * 0.03f, w * 0.03f, fillPaint)
                fillPaint.shader = null
            }
            y += tileH + gap
        }

        textPaint.textSize = w * 0.064f
        canvas.drawText("Images", w * 0.06f, y + h * 0.065f, textPaint)
        y += h * 0.095f
        for (col in 0..2) {
            val left = gap + col * (tileW + gap)
            rect.set(left, y, left + tileW, (y + tileH * 1.15f).coerceAtMost(h * 0.94f))
            fillPaint.shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                tileColors[(col + 3) % tileColors.size][1],
                tileColors[(col + 1) % tileColors.size][0],
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, w * 0.03f, w * 0.03f, fillPaint)
            fillPaint.shader = null
        }
    }

    private fun drawFiles(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF101216.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        fillPaint.color = 0xFF1A1E25.toInt()
        canvas.drawRect(0f, h * 0.07f, w, h * 0.165f, fillPaint)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textSize = w * 0.056f
        textPaint.color = Color.WHITE
        canvas.drawText("Internal Storage", w * 0.06f, h * 0.118f, textPaint)
        textPaint.textSize = w * 0.036f
        textPaint.color = 0x99CBD5E1.toInt()
        canvas.drawText("/storage/emulated/0", w * 0.06f, h * 0.148f, textPaint)

        val folders = arrayOf("Alarms", "Android", "DCIM", "Documents", "Download", "Movies", "Music", "Pictures")
        val counts = arrayOf("Empty", "5 items", "13 items", "6 items", "63 items", "8 items", "14 items", "41 items")
        var y = h * 0.195f
        val rowH = h * 0.095f
        for (i in folders.indices) {
            if (y + rowH > h * 0.96f) break
            // Folder icon
            fillPaint.color = 0xFFFACC15.toInt()
            rect.set(w * 0.06f, y + rowH * 0.22f, w * 0.18f, y + rowH * 0.72f)
            canvas.drawRoundRect(rect, w * 0.015f, w * 0.015f, fillPaint)
            rect2.set(w * 0.06f, y + rowH * 0.15f, w * 0.125f, y + rowH * 0.30f)
            canvas.drawRoundRect(rect2, w * 0.01f, w * 0.01f, fillPaint)

            textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textPaint.textSize = w * 0.048f
            textPaint.color = 0xFFF8FAFC.toInt()
            canvas.drawText(folders[i], w * 0.23f, y + rowH * 0.44f, textPaint)
            textPaint.typeface = Typeface.SANS_SERIF
            textPaint.textSize = w * 0.036f
            textPaint.color = 0x80CBD5E1.toInt()
            canvas.drawText(counts[i], w * 0.23f, y + rowH * 0.72f, textPaint)
            y += rowH
        }
    }

    private fun drawMedia(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF0A0A0E.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        // Hero video frame
        fillPaint.shader = LinearGradient(
            0f, h * 0.08f, w, h * 0.36f,
            0xFF7F1D1D.toInt(), 0xFF1E1B4B.toInt(), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, h * 0.08f, w, h * 0.36f, fillPaint)
        fillPaint.shader = null
        // Play triangle
        fillPaint.color = 0xE6FFFFFF.toInt()
        val cx = w * 0.5f
        val cy = h * 0.22f
        canvas.drawCircle(cx, cy, w * 0.085f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 })
        path.reset()
        path.moveTo(cx - w * 0.024f, cy - w * 0.036f)
        path.lineTo(cx + w * 0.042f, cy)
        path.lineTo(cx - w * 0.024f, cy + w * 0.036f)
        path.close()
        canvas.drawPath(path, fillPaint)

        // Red progress bar
        fillPaint.color = 0x55FFFFFF
        canvas.drawRect(0f, h * 0.355f, w, h * 0.365f, fillPaint)
        fillPaint.color = 0xFFEF4444.toInt()
        canvas.drawRect(0f, h * 0.355f, w * 0.56f, h * 0.365f, fillPaint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textSize = w * 0.052f
        textPaint.color = Color.WHITE
        canvas.drawText("Now Playing • HD", w * 0.05f, h * 0.42f, textPaint)
        textPaint.typeface = Typeface.SANS_SERIF
        textPaint.textSize = w * 0.038f
        textPaint.color = 0x99CBD5E1.toInt()
        canvas.drawText("1.2M views • 2 hours ago", w * 0.05f, h * 0.455f, textPaint)

        // Next up thumbnails
        val cards = intArrayOf(0xFF0EA5E9.toInt(), 0xFF8B5CF6.toInt(), 0xFF10B981.toInt())
        var y = h * 0.50f
        for (i in cards.indices) {
            fillPaint.shader = LinearGradient(
                w * 0.05f, y, w * 0.95f, y + h * 0.13f,
                cards[i], 0xFF0F172A.toInt(), Shader.TileMode.CLAMP
            )
            rect.set(w * 0.05f, y, w * 0.95f, y + h * 0.115f)
            canvas.drawRoundRect(rect, w * 0.035f, w * 0.035f, fillPaint)
            fillPaint.shader = null
            fillPaint.color = 0x66000000
            rect2.set(w * 0.08f, y + h * 0.072f, w * 0.60f, y + h * 0.095f)
            canvas.drawRoundRect(rect2, w * 0.015f, w * 0.015f, fillPaint)
            y += h * 0.14f
        }
    }

    private fun drawClock(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF080A0F.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        textPaint.textSize = w * 0.24f
        textPaint.color = Color.WHITE
        canvas.drawText("07:30", w * 0.5f, h * 0.26f, textPaint)
        textPaint.textSize = w * 0.044f
        textPaint.color = 0xFF60A5FA.toInt()
        canvas.drawText("Alarm in 6h 24m", w * 0.5f, h * 0.31f, textPaint)

        val times = arrayOf("07:00", "07:30", "09:15")
        val names = arrayOf("Wake up • Weekdays", "Morning run", "Team standup")
        var y = h * 0.39f
        for (i in times.indices) {
            fillPaint.color = 0xFF161B26.toInt()
            rect.set(w * 0.05f, y, w * 0.95f, y + h * 0.14f)
            canvas.drawRoundRect(rect, w * 0.05f, w * 0.05f, fillPaint)
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textPaint.textSize = w * 0.088f
            textPaint.color = if (i < 2) Color.WHITE else 0x8094A3B8.toInt()
            canvas.drawText(times[i], w * 0.10f, y + h * 0.075f, textPaint)
            textPaint.textSize = w * 0.036f
            textPaint.color = 0x99CBD5E1.toInt()
            canvas.drawText(names[i], w * 0.10f, y + h * 0.11f, textPaint)
            // Toggle pill
            val active = i < 2
            fillPaint.color = if (active) 0xFF3B82F6.toInt() else 0xFF334155.toInt()
            rect2.set(w * 0.74f, y + h * 0.05f, w * 0.89f, y + h * 0.095f)
            canvas.drawRoundRect(rect2, h * 0.025f, h * 0.025f, fillPaint)
            fillPaint.color = Color.WHITE
            canvas.drawCircle(
                if (active) rect2.right - h * 0.022f else rect2.left + h * 0.022f,
                rect2.centerY(), h * 0.017f, fillPaint
            )
            y += h * 0.165f
        }
    }

    private fun drawMaps(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF101822.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        // Subtle dark vector street grid
        strokePaint.color = 0xFF1F2D3D.toInt()
        strokePaint.strokeWidth = w * 0.018f
        canvas.drawLine(0f, h * 0.25f, w, h * 0.42f, strokePaint)
        canvas.drawLine(w * 0.15f, 0f, w * 0.78f, h, strokePaint)
        canvas.drawLine(0f, h * 0.62f, w, h * 0.35f, strokePaint)
        strokePaint.color = 0xFF38BDF8.toInt()
        strokePaint.strokeWidth = w * 0.026f
        canvas.drawLine(w * 0.22f, h * 0.68f, w * 0.66f, h * 0.28f, strokePaint)
        // Location pin
        fillPaint.color = 0xFF22C55E.toInt()
        canvas.drawCircle(w * 0.66f, h * 0.28f, w * 0.05f, fillPaint)
        fillPaint.color = Color.WHITE
        canvas.drawCircle(w * 0.66f, h * 0.28f, w * 0.022f, fillPaint)

        // Bottom sheet
        fillPaint.color = 0xFF131924.toInt()
        rect.set(0f, h * 0.74f, w, h)
        canvas.drawRoundRect(rect, w * 0.07f, w * 0.07f, fillPaint)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textSize = w * 0.06f
        textPaint.color = Color.WHITE
        canvas.drawText("14 min • 4.2 km", w * 0.07f, h * 0.82f, textPaint)
        textPaint.textSize = w * 0.042f
        textPaint.color = 0xFF34D399.toInt()
        canvas.drawText("Fastest route • Light traffic", w * 0.07f, h * 0.87f, textPaint)
        fillPaint.color = 0xFF2563EB.toInt()
        rect2.set(w * 0.07f, h * 0.90f, w * 0.52f, h * 0.96f)
        canvas.drawRoundRect(rect2, h * 0.03f, h * 0.03f, fillPaint)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = Color.WHITE
        canvas.drawText("Start", rect2.centerX(), rect2.centerY() + w * 0.015f, textPaint)
    }

    private fun drawAiChat(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF0A0B0E.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        fillPaint.color = 0xFF1D2028.toInt()
        canvas.drawCircle(w * 0.12f, h * 0.115f, w * 0.055f, fillPaint)

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textSize = w * 0.068f
        textPaint.color = 0xFFF8FAFC.toInt()
        canvas.drawText("What can I help with?", w * 0.5f, h * 0.48f, textPaint)

        // Bottom prompt pill
        fillPaint.color = 0xFF1E222B.toInt()
        rect.set(w * 0.06f, h * 0.85f, w * 0.94f, h * 0.94f)
        canvas.drawRoundRect(rect, h * 0.045f, h * 0.045f, fillPaint)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.SANS_SERIF
        textPaint.textSize = w * 0.044f
        textPaint.color = 0x99CBD5E1.toInt()
        canvas.drawText("Ask anything...", w * 0.14f, rect.centerY() + w * 0.016f, textPaint)
    }

    private fun drawStore(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF0E1117.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textSize = w * 0.052f
        textPaint.color = 0xFF60A5FA.toInt()
        canvas.drawText("For you", w * 0.06f, h * 0.12f, textPaint)
        textPaint.color = 0x80CBD5E1.toInt()
        canvas.drawText("Top charts", w * 0.30f, h * 0.12f, textPaint)

        fillPaint.shader = LinearGradient(
            w * 0.05f, h * 0.16f, w * 0.95f, h * 0.42f,
            0xFF312E81.toInt(), 0xFF0EA5E9.toInt(), Shader.TileMode.CLAMP
        )
        rect.set(w * 0.05f, h * 0.16f, w * 0.95f, h * 0.41f)
        canvas.drawRoundRect(rect, w * 0.05f, w * 0.05f, fillPaint)
        fillPaint.shader = null
        textPaint.color = Color.WHITE
        textPaint.textSize = w * 0.056f
        canvas.drawText("Trending Apps", w * 0.10f, h * 0.32f, textPaint)

        val hues = intArrayOf(0xFF10B981.toInt(), 0xFFF59E0B.toInt(), 0xFFEC4899.toInt(), 0xFF6366F1.toInt())
        var y = h * 0.46f
        for (i in hues.indices) {
            fillPaint.color = hues[i]
            rect.set(w * 0.06f, y, w * 0.21f, y + w * 0.15f)
            canvas.drawRoundRect(rect, w * 0.036f, w * 0.036f, fillPaint)
            fillPaint.color = 0xFFD1D5DB.toInt()
            rect2.set(w * 0.25f, y + w * 0.025f, w * 0.68f, y + w * 0.065f)
            canvas.drawRoundRect(rect2, w * 0.015f, w * 0.015f, fillPaint)
            fillPaint.color = 0xFF475569.toInt()
            rect2.set(w * 0.25f, y + w * 0.088f, w * 0.52f, y + w * 0.12f)
            canvas.drawRoundRect(rect2, w * 0.012f, w * 0.012f, fillPaint)
            y += h * 0.125f
        }
    }

    private fun drawSocial(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF0B0E14.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        // Stories row
        val rings = intArrayOf(0xFFF43F5E.toInt(), 0xFFA855F7.toInt(), 0xFF38BDF8.toInt(), 0xFFF59E0B.toInt())
        for (i in rings.indices) {
            val cx = w * (0.15f + i * 0.23f)
            strokePaint.color = rings[i]
            strokePaint.strokeWidth = w * 0.012f
            canvas.drawCircle(cx, h * 0.155f, w * 0.082f, strokePaint)
            fillPaint.color = 0xFF1F2937.toInt()
            canvas.drawCircle(cx, h * 0.155f, w * 0.068f, fillPaint)
        }

        // Feed card
        fillPaint.color = 0xFF161B26.toInt()
        rect.set(w * 0.04f, h * 0.26f, w * 0.96f, h * 0.85f)
        canvas.drawRoundRect(rect, w * 0.05f, w * 0.05f, fillPaint)
        fillPaint.color = 0xFF38BDF8.toInt()
        canvas.drawCircle(w * 0.12f, h * 0.315f, w * 0.045f, fillPaint)
        fillPaint.color = 0xFFE2E8F0.toInt()
        rect2.set(w * 0.19f, h * 0.302f, w * 0.56f, h * 0.324f)
        canvas.drawRoundRect(rect2, w * 0.01f, w * 0.01f, fillPaint)
        fillPaint.shader = LinearGradient(
            w * 0.04f, h * 0.36f, w * 0.96f, h * 0.72f,
            0xFF1E3A8A.toInt(), 0xFF06B6D4.toInt(), Shader.TileMode.CLAMP
        )
        canvas.drawRect(w * 0.04f, h * 0.36f, w * 0.96f, h * 0.72f, fillPaint)
        fillPaint.shader = null
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = w * 0.042f
        textPaint.color = 0xFFE2E8F0.toInt()
        canvas.drawText("1,482 likes • 94 comments", w * 0.08f, h * 0.785f, textPaint)
    }

    private fun drawMail(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF111318.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        fillPaint.color = 0xFF1F2430.toInt()
        rect.set(w * 0.05f, h * 0.09f, w * 0.95f, h * 0.155f)
        canvas.drawRoundRect(rect, h * 0.032f, h * 0.032f, fillPaint)
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = w * 0.045f
        textPaint.color = 0x99CBD5E1.toInt()
        canvas.drawText("Search in mail", w * 0.12f, h * 0.132f, textPaint)

        val subjects = arrayOf("Weekly design digest", "Flight receipt confirmed", "Welcome to workspace", "Cloud backup complete", "Monthly summary")
        val senders = arrayOf("Design Team", "Airways", "Workspace", "Cloud Sync", "Billing")
        val cols = intArrayOf(0xFFEF4444.toInt(), 0xFF3B82F6.toInt(), 0xFF10B981.toInt(), 0xFF8B5CF6.toInt(), 0xFFF59E0B.toInt())
        var y = h * 0.20f
        for (i in subjects.indices) {
            fillPaint.color = cols[i]
            canvas.drawCircle(w * 0.12f, y + h * 0.042f, w * 0.058f, fillPaint)
            textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textPaint.textSize = w * 0.047f
            textPaint.color = Color.WHITE
            canvas.drawText(senders[i], w * 0.22f, y + h * 0.032f, textPaint)
            textPaint.typeface = Typeface.SANS_SERIF
            textPaint.textSize = w * 0.040f
            textPaint.color = 0xB3CBD5E1.toInt()
            canvas.drawText(subjects[i], w * 0.22f, y + h * 0.068f, textPaint)
            y += h * 0.132f
        }
    }

    private fun drawSettings(canvas: Canvas, w: Float, h: Float) {
        fillPaint.color = 0xFF0A0D14.toInt()
        canvas.drawRect(0f, 0f, w, h, fillPaint)
        drawStatusChrome(canvas, w)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textSize = w * 0.09f
        textPaint.color = Color.WHITE
        canvas.drawText("Settings", w * 0.06f, h * 0.13f, textPaint)

        val rows = arrayOf("Network & internet", "Connected devices", "Display & glass", "Sound & haptics", "Battery", "Privacy & blur")
        val dots = intArrayOf(0xFF3B82F6.toInt(), 0xFF10B981.toInt(), 0xFF8B5CF6.toInt(), 0xFFF59E0B.toInt(), 0xFF22C55E.toInt(), 0xFF06B6D4.toInt())
        var y = h * 0.19f
        for (i in rows.indices) {
            fillPaint.color = 0xFF151A25.toInt()
            rect.set(w * 0.05f, y, w * 0.95f, y + h * 0.105f)
            canvas.drawRoundRect(rect, w * 0.045f, w * 0.045f, fillPaint)
            fillPaint.color = dots[i]
            canvas.drawCircle(w * 0.14f, y + h * 0.052f, w * 0.046f, fillPaint)
            textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textPaint.textSize = w * 0.048f
            textPaint.color = 0xFFF8FAFC.toInt()
            canvas.drawText(rows[i], w * 0.23f, y + h * 0.062f, textPaint)
            y += h * 0.122f
        }
    }

    private fun drawGeneric(canvas: Canvas, w: Float, h: Float) {
        drawStatusChrome(canvas, w)

        // Rich header tinted with app accent
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.textSize = w * 0.078f
        textPaint.color = Color.WHITE
        canvas.drawText(appTitle.take(18), w * 0.06f, h * 0.125f, textPaint)

        // Accent hero banner
        fillPaint.shader = LinearGradient(
            w * 0.05f, h * 0.165f, w * 0.95f, h * 0.42f,
            accentColor, 0xFF111827.toInt(), Shader.TileMode.CLAMP
        )
        rect.set(w * 0.05f, h * 0.165f, w * 0.95f, h * 0.415f)
        canvas.drawRoundRect(rect, w * 0.056f, w * 0.056f, fillPaint)
        fillPaint.shader = null
        textPaint.textSize = w * 0.052f
        textPaint.color = Color.WHITE
        val heroLine = subtitle.takeIf { it.isNotBlank() && !it.startsWith("com.") && !it.contains("glasslauncher.") }
            ?: "Recent session"
        canvas.drawText(heroLine.take(24), w * 0.10f, h * 0.305f, textPaint)
        textPaint.textSize = w * 0.036f
        textPaint.color = 0xCCFFFFFF.toInt()
        canvas.drawText(
            if (launchModeTag == "popup") "Floating window" else "Active workspace",
            w * 0.10f, h * 0.355f, textPaint
        )

        // Structured list rows
        var y = h * 0.465f
        for (i in 0..3) {
            fillPaint.color = 0xFF151B27.toInt()
            rect.set(w * 0.05f, y, w * 0.95f, y + h * 0.102f)
            canvas.drawRoundRect(rect, w * 0.042f, w * 0.042f, fillPaint)
            fillPaint.color = (accentColor and 0x00FFFFFF) or 0x55000000
            rect2.set(w * 0.085f, y + h * 0.022f, w * 0.21f, y + h * 0.082f)
            canvas.drawRoundRect(rect2, w * 0.026f, w * 0.026f, fillPaint)
            fillPaint.color = 0xFFD1D5DB.toInt()
            rect2.set(w * 0.255f, y + h * 0.028f, w * (0.78f - i * 0.06f), y + h * 0.048f)
            canvas.drawRoundRect(rect2, w * 0.01f, w * 0.01f, fillPaint)
            fillPaint.color = 0xFF475569.toInt()
            rect2.set(w * 0.255f, y + h * 0.062f, w * 0.56f, y + h * 0.078f)
            canvas.drawRoundRect(rect2, w * 0.01f, w * 0.01f, fillPaint)
            y += h * 0.118f
        }
    }

    private fun detectTemplate(label: String, pkg: String): PreviewTemplate {
        val hay = "${label.lowercase()} ${pkg.lowercase()}"
        return when {
            "messag" in hay || "sms" in hay || "mms" in hay || "telegram" in hay || "whatsapp" in hay -> PreviewTemplate.MESSAGES
            "dialer" in hay || "phone" in hay || "contact" in hay || "telecom" in hay -> PreviewTemplate.DIALER
            "calc" in hay -> PreviewTemplate.CALCULATOR
            "chrome" in hay || "browser" in hay || "firefox" in hay || "edge" in hay || "brave" in hay || "web" in hay -> PreviewTemplate.BROWSER
            "note" in hay || "keep" in hay || "memo" in hay -> PreviewTemplate.NOTES
            "photo" in hay || "gallery" in hay || "camera" in hay -> PreviewTemplate.GALLERY
            "file" in hay || "zarchiver" in hay || "storage" in hay || "explorer" in hay -> PreviewTemplate.FILES
            "youtube" in hay || "video" in hay || "music" in hay || "mp3" in hay || "spotify" in hay || "tiktok" in hay -> PreviewTemplate.MEDIA
            "clock" in hay || "alarm" in hay || "timer" in hay -> PreviewTemplate.CLOCK
            "map" in hay || "geo" in hay || "nav" in hay -> PreviewTemplate.MAPS
            "chatgpt" in hay || "gemini" in hay || "openai" in hay || "assistant" in hay || "ai" in hay -> PreviewTemplate.AI_CHAT
            "vending" in hay || "play store" in hay || "store" in hay -> PreviewTemplate.STORE
            "facebook" in hay || "instagram" in hay || "social" in hay -> PreviewTemplate.SOCIAL
            "gmail" in hay || "mail" in hay || "inbox" in hay -> PreviewTemplate.MAIL
            "setting" in hay || "config" in hay -> PreviewTemplate.SETTINGS
            else -> PreviewTemplate.GENERIC
        }
    }

    private fun resolveAccentColor(tpl: PreviewTemplate, pkg: String, title: String): Int {
        return when (tpl) {
            PreviewTemplate.MESSAGES -> 0xFF38BDF8.toInt()
            PreviewTemplate.DIALER -> 0xFF22C55E.toInt()
            PreviewTemplate.CALCULATOR -> 0xFFEA580C.toInt()
            PreviewTemplate.BROWSER -> 0xFF3B82F6.toInt()
            PreviewTemplate.NOTES -> 0xFFF59E0B.toInt()
            PreviewTemplate.GALLERY -> 0xFFA855F7.toInt()
            PreviewTemplate.FILES -> 0xFFFACC15.toInt()
            PreviewTemplate.MEDIA -> 0xFFEF4444.toInt()
            PreviewTemplate.CLOCK -> 0xFF60A5FA.toInt()
            PreviewTemplate.MAPS -> 0xFF10B981.toInt()
            PreviewTemplate.AI_CHAT -> 0xFF14B8A6.toInt()
            PreviewTemplate.STORE -> 0xFF6366F1.toInt()
            PreviewTemplate.SOCIAL -> 0xFFEC4899.toInt()
            PreviewTemplate.MAIL -> 0xFFF43F5E.toInt()
            PreviewTemplate.SETTINGS -> 0xFF3B82F6.toInt()
            PreviewTemplate.GENERIC -> {
                val palette = intArrayOf(
                    0xFF2563EB.toInt(), 0xFF0EA5E9.toInt(), 0xFF7C3AED.toInt(),
                    0xFF0D9488.toInt(), 0xFFDB2777.toInt(), 0xFFD97706.toInt()
                )
                palette[abs((pkg + title).hashCode()) % palette.size]
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        textPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        textPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
