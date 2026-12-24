package com.example.ui.glass

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import com.example.model.MiniAppType
import kotlin.math.cos
import kotlin.math.sin

/**
 * Generates crisp, isolated, vivid 3D-ready vector/canvas glyph Drawables on transparent
 * backgrounds so Chrome, Launcher Settings, and all built-in mini-apps render crisply
 * on BLACK 3D obsidian shells as well as translucent Liquid Glass styles.
 */
object Black3dGlyphDrawableFactory {

    fun createChromeDrawable(): Drawable = CanvasGlyphDrawable { canvas, w, h ->
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) * 0.42f
        val outerRect = RectF(cx - r, cy - r, cx + r, cy + r)
        val innerR = r * 0.45f
        val whiteRingR = r * 0.54f

        val clipCircle = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
        val save = canvas.save()
        canvas.clipPath(clipCircle)

        // Base Yellow sector (bottom-right)
        val yellowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFACC15.toInt()
            shader = LinearGradient(cx, cy - r, cx + r, cy + r, 0xFFFDE047.toInt(), 0xFFEA9C00.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(outerRect, yellowPaint)

        // Red top hood (covers top arc and wraps smoothly)
        val redPath = Path().apply {
            moveTo(cx - r * 0.92f, cy - r * 0.48f)
            lineTo(cx + r * 1.1f, cy - r * 0.48f)
            lineTo(cx + r * 1.1f, cy - r * 1.1f)
            lineTo(cx - r * 1.1f, cy - r * 1.1f)
            close()
        }
        val redArc = Path().apply {
            moveTo(cx, cy)
            arcTo(outerRect, -155f, 125f, false)
            lineTo(cx + whiteRingR * cos(Math.toRadians(-30.0)).toFloat(), cy + whiteRingR * sin(Math.toRadians(-30.0)).toFloat())
            close()
        }
        val redPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFEA4335.toInt()
            shader = LinearGradient(cx - r, cy - r, cx + r * 0.4f, cy, 0xFFFF5A4F.toInt(), 0xFFD92D20.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawPath(redPath, redPaint)
        canvas.drawPath(redArc, redPaint)

        // Green bottom-left hood
        val greenPath = Path().apply {
            moveTo(cx - r * 1.1f, cy - r * 0.52f)
            lineTo(cx - r * 0.08f, cy + r * 0.22f)
            lineTo(cx - r * 0.30f, cy + r * 1.1f)
            lineTo(cx - r * 1.1f, cy + r * 1.1f)
            close()
        }
        val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF22C55E.toInt()
            shader = LinearGradient(cx - r, cy, cx, cy + r, 0xFF4ADE80.toInt(), 0xFF16A34A.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawPath(greenPath, greenPaint)

        // Clean sector overlap tangents for authentic Chrome geometry
        val tangentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFEA4335.toInt()
            shader = redPaint.shader
        }
        val topWing = Path().apply {
            moveTo(cx - whiteRingR * 0.85f, cy - whiteRingR * 0.48f)
            lineTo(cx - r * 0.96f, cy - r * 0.36f)
            lineTo(cx, cy - r * 1.05f)
            lineTo(cx + r * 0.96f, cy - r * 0.42f)
            lineTo(cx, cy - whiteRingR * 0.96f)
            close()
        }
        canvas.drawPath(topWing, tangentPaint)

        val rightYellowWing = Path().apply {
            moveTo(cx + whiteRingR * 0.88f, cy - whiteRingR * 0.45f)
            lineTo(cx + r * 1.05f, cy - r * 0.45f)
            lineTo(cx + r * 1.05f, cy + r * 1.05f)
            lineTo(cx - r * 0.16f, cy + r * 1.05f)
            lineTo(cx + whiteRingR * 0.42f, cy + whiteRingR * 0.85f)
            close()
        }
        canvas.drawPath(rightYellowWing, yellowPaint)

        canvas.restoreToCount(save)

        // Crisp white collar ring
        val collarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF8FAFC.toInt()
        }
        canvas.drawCircle(cx, cy, whiteRingR, collarPaint)

        // Vivid 3D cobalt-sky center sphere
        val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF2563EB.toInt()
            shader = RadialGradient(
                cx - innerR * 0.25f,
                cy - innerR * 0.28f,
                innerR * 1.25f,
                intArrayOf(0xFF7DD3FC.toInt(), 0xFF2563EB.toInt(), 0xFF1D4ED8.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, innerR, centerPaint)
    }

    fun createLauncherSettingsDrawable(): Drawable = CanvasGlyphDrawable { canvas, w, h ->
        val cx = w / 2f
        val cy = h / 2f
        val outerR = minOf(w, h) * 0.42f
        val rootR = outerR * 0.78f
        val innerHoleR = outerR * 0.34f
        val teeth = 10

        val gearPath = Path()
        val steps = teeth * 4
        for (i in 0 until steps) {
            val angle = (2.0 * Math.PI * i) / steps - Math.PI / 2.0
            val phase = i % 4
            val r = if (phase == 0 || phase == 1) outerR else rootR
            val x = (cx + r * cos(angle)).toFloat()
            val y = (cy + r * sin(angle)).toFloat()
            if (i == 0) gearPath.moveTo(x, y) else gearPath.lineTo(x, y)
        }
        gearPath.close()
        gearPath.addCircle(cx, cy, innerHoleR, Path.Direction.CCW)
        gearPath.fillType = Path.FillType.EVEN_ODD

        val gearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF94A3B8.toInt()
            shader = LinearGradient(
                cx - outerR, cy - outerR, cx + outerR, cy + outerR,
                intArrayOf(0xFFF1F5F9.toInt(), 0xFF94A3B8.toInt(), 0xFF475569.toInt()),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(gearPath, gearPaint)

        // Glowing electric sky inner accent ring
        val accentRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF38BDF8.toInt()
            style = Paint.Style.STROKE
            strokeWidth = outerR * 0.14f
            shader = LinearGradient(
                cx - innerHoleR, cy - innerHoleR, cx + innerHoleR, cy + innerHoleR,
                0xFF38BDF8.toInt(), 0xFF6366F1.toInt(), Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, outerR * 0.55f, accentRingPaint)
    }

    fun createMiniAppDrawable(context: Context, type: MiniAppType): Drawable {
        return when (type) {
            MiniAppType.MINI_BROWSER -> createBrowserCompassDrawable()
            MiniAppType.QUICK_NOTES -> createNotesDrawable()
            MiniAppType.MINI_DIALER -> createDialerHandsetDrawable()
            MiniAppType.FLASHLIGHT_UTILITY -> createFlashlightDrawable()
            MiniAppType.MINI_CAMERA -> createCameraBodyDrawable()
            MiniAppType.CALCULATOR -> createCalculatorDrawable()
            MiniAppType.MUSIC_PLAYER -> createMusicNoteDrawable()
            MiniAppType.FILE_VIEWER -> createFolderDrawable()
        }
    }

    private fun createBrowserCompassDrawable(): Drawable = CanvasGlyphDrawable { canvas, w, h ->
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) * 0.42f

        val spherePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0284C7.toInt()
            shader = RadialGradient(
                cx - r * 0.25f, cy - r * 0.30f, r * 1.25f,
                intArrayOf(0xFF67E8F9.toInt(), 0xFF0284C7.toInt(), 0xFF1E3A8A.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, r, spherePaint)

        // Subtle meridian ring
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = r * 0.06f
            color = 0x55FFFFFF
        }
        canvas.drawCircle(cx, cy, r * 0.80f, tickPaint)

        // Diagonal 3D compass needle (white north-east, crimson-orange south-west)
        val neNeedle = Path().apply {
            moveTo(cx + r * 0.52f, cy - r * 0.52f)
            lineTo(cx - r * 0.14f, cy - r * 0.14f)
            lineTo(cx + r * 0.14f, cy + r * 0.14f)
            close()
        }
        val swNeedle = Path().apply {
            moveTo(cx - r * 0.52f, cy + r * 0.52f)
            lineTo(cx + r * 0.14f, cy + r * 0.14f)
            lineTo(cx - r * 0.14f, cy - r * 0.14f)
            close()
        }
        canvas.drawPath(swNeedle, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF8FAFC.toInt() })
        canvas.drawPath(neNeedle, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFEF4444.toInt()
            shader = LinearGradient(cx, cy, cx + r * 0.52f, cy - r * 0.52f, 0xFFFB7185.toInt(), 0xFFEF4444.toInt(), Shader.TileMode.CLAMP)
        })
        canvas.drawCircle(cx, cy, r * 0.08f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0F172A.toInt() })
    }

    private fun createNotesDrawable(): Drawable = CanvasGlyphDrawable { canvas, w, h ->
        val padX = w * 0.14f
        val padY = h * 0.12f
        val rect = RectF(padX, padY, w - padX, h - padY)
        val corner = w * 0.16f

        val clip = Path().apply { addRoundRect(rect, corner, corner, Path.Direction.CW) }
        val save = canvas.save()
        canvas.clipPath(clip)

        // Crisp dark paper base
        val paperPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1E222E.toInt()
            shader = LinearGradient(rect.left, rect.top, rect.left, rect.bottom, 0xFF2B3040.toInt(), 0xFF191C26.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(rect, paperPaint)

        // Bright golden-yellow top header band (matching reference BLACK 3D Notes!)
        val topBandBottom = rect.top + rect.height() * 0.28f
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFACC15.toInt()
            shader = LinearGradient(rect.left, rect.top, rect.right, topBandBottom, 0xFFFDE047.toInt(), 0xFFF59E0B.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(rect.left, rect.top, rect.right, topBandBottom, headerPaint)

        // Crisp ruled lines
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x66CBD5E1
            strokeWidth = h * 0.025f
            strokeCap = Paint.Cap.ROUND
        }
        val startX = rect.left + rect.width() * 0.14f
        val endX = rect.right - rect.width() * 0.14f
        for (i in 1..3) {
            val y = topBandBottom + rect.height() * (0.17f * i)
            canvas.drawLine(startX, y, if (i == 3) endX - rect.width() * 0.20f else endX, y, linePaint)
        }
        canvas.restoreToCount(save)
    }

    private fun createDialerHandsetDrawable(): Drawable = CanvasGlyphDrawable { canvas, w, h ->
        val path = Path().apply {
            val s = minOf(w, h)
            moveTo(s * 0.24f, s * 0.17f)
            cubicTo(s * 0.18f, s * 0.17f, s * 0.15f, s * 0.24f, s * 0.16f, s * 0.34f)
            cubicTo(s * 0.19f, s * 0.56f, s * 0.44f, s * 0.81f, s * 0.66f, s * 0.84f)
            cubicTo(s * 0.76f, s * 0.85f, s * 0.83f, s * 0.82f, s * 0.83f, s * 0.76f)
            lineTo(s * 0.83f, s * 0.66f)
            cubicTo(s * 0.83f, s * 0.61f, s * 0.79f, s * 0.59f, s * 0.73f, s * 0.58f)
            lineTo(s * 0.63f, s * 0.56f)
            cubicTo(s * 0.59f, s * 0.55f, s * 0.56f, s * 0.57f, s * 0.53f, s * 0.60f)
            lineTo(s * 0.49f, s * 0.63f)
            cubicTo(s * 0.43f, s * 0.59f, s * 0.41f, s * 0.57f, s * 0.37f, s * 0.51f)
            lineTo(s * 0.40f, s * 0.47f)
            cubicTo(s * 0.43f, s * 0.44f, s * 0.45f, s * 0.41f, s * 0.44f, s * 0.37f)
            lineTo(s * 0.42f, s * 0.27f)
            cubicTo(s * 0.41f, s * 0.21f, s * 0.39f, s * 0.17f, s * 0.34f, s * 0.17f)
            close()
        }
        val phonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF22C55E.toInt()
            shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), 0xFF4ADE80.toInt(), 0xFF16A34A.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawPath(path, phonePaint)
    }

    private fun createFlashlightDrawable(): Drawable = CanvasGlyphDrawable { canvas, w, h ->
        val cx = w / 2f
        // Warm glowing light cone at top
        val conePath = Path().apply {
            moveTo(cx - w * 0.28f, h * 0.12f)
            lineTo(cx + w * 0.28f, h * 0.12f)
            lineTo(cx + w * 0.17f, h * 0.34f)
            lineTo(cx - w * 0.17f, h * 0.34f)
            close()
        }
        canvas.drawPath(conePath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFACC15.toInt()
            shader = LinearGradient(cx, h * 0.12f, cx, h * 0.34f, 0xFFFEF08A.toInt(), 0xFFF59E0B.toInt(), Shader.TileMode.CLAMP)
        })

        // Torch bezel head
        val headRect = RectF(cx - w * 0.19f, h * 0.33f, cx + w * 0.19f, h * 0.45f)
        canvas.drawRoundRect(headRect, w * 0.05f, w * 0.05f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFCBD5E1.toInt()
            shader = LinearGradient(headRect.left, 0f, headRect.right, 0f, 0xFFE2E8F0.toInt(), 0xFF64748B.toInt(), Shader.TileMode.CLAMP)
        })

        // Torch handle
        val handleRect = RectF(cx - w * 0.12f, h * 0.44f, cx + w * 0.12f, h * 0.87f)
        canvas.drawRoundRect(handleRect, w * 0.06f, w * 0.06f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF64748B.toInt()
            shader = LinearGradient(handleRect.left, 0f, handleRect.right, 0f, 0xFF94A3B8.toInt(), 0xFF334155.toInt(), Shader.TileMode.CLAMP)
        })

        // Amber power button
        canvas.drawCircle(cx, h * 0.58f, w * 0.045f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFBBF24.toInt() })
    }

    private fun createCameraBodyDrawable(): Drawable = CanvasGlyphDrawable { canvas, w, h ->
        // Camera top viewfinder hump
        val humpRect = RectF(w * 0.32f, h * 0.21f, w * 0.68f, h * 0.34f)
        val metalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFCBD5E1.toInt()
            shader = LinearGradient(0f, h * 0.2f, 0f, h * 0.82f, 0xFFF8FAFC.toInt(), 0xFF94A3B8.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(humpRect, w * 0.07f, w * 0.07f, metalPaint)

        // Camera main body
        val bodyRect = RectF(w * 0.11f, h * 0.29f, w * 0.89f, h * 0.79f)
        canvas.drawRoundRect(bodyRect, w * 0.13f, w * 0.13f, metalPaint)

        // Outer dark lens barrel
        val cx = w / 2f
        val cy = h * 0.55f
        val lensR = w * 0.20f
        canvas.drawCircle(cx, cy, lensR, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1E293B.toInt() })

        // Inner optical blue glass lens
        canvas.drawCircle(cx, cy, lensR * 0.68f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1D4ED8.toInt()
            shader = RadialGradient(
                cx - lensR * 0.2f, cy - lensR * 0.2f, lensR,
                intArrayOf(0xFF7DD3FC.toInt(), 0xFF1D4ED8.toInt(), 0xFF090D18.toInt()),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
        })

        // Flash dot
        canvas.drawCircle(w * 0.76f, h * 0.39f, w * 0.036f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFBBF24.toInt() })
    }

    private fun createCalculatorDrawable(): Drawable = CanvasGlyphDrawable { canvas, w, h ->
        val body = RectF(w * 0.17f, h * 0.10f, w * 0.83f, h * 0.90f)
        canvas.drawRoundRect(body, w * 0.13f, w * 0.13f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF94A3B8.toInt()
            shader = LinearGradient(body.left, body.top, body.right, body.bottom, 0xFFE2E8F0.toInt(), 0xFF64748B.toInt(), Shader.TileMode.CLAMP)
        })

        val screen = RectF(body.left + w * 0.07f, body.top + h * 0.07f, body.right - w * 0.07f, body.top + h * 0.26f)
        canvas.drawRoundRect(screen, w * 0.05f, w * 0.05f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0F172A.toInt() })

        val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF334155.toInt() }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF97316.toInt() }
        val cols = 3
        val rows = 3
        val gridLeft = screen.left
        val gridTop = screen.bottom + h * 0.06f
        val cellW = (screen.width() - w * 0.08f) / cols
        val cellH = (body.bottom - h * 0.07f - gridTop - h * 0.06f) / rows
        val gapX = w * 0.04f
        val gapY = h * 0.03f

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val kx = gridLeft + c * (cellW + gapX)
                val ky = gridTop + r * (cellH + gapY)
                val kRect = RectF(kx, ky, kx + cellW, ky + cellH)
                val isEquals = r == rows - 1 && c == cols - 1
                canvas.drawRoundRect(kRect, cellW * 0.35f, cellW * 0.35f, if (isEquals) accentPaint else keyPaint)
            }
        }
    }

    private fun createMusicNoteDrawable(): Drawable = CanvasGlyphDrawable { canvas, w, h ->
        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE11D48.toInt()
            shader = LinearGradient(w * 0.2f, h * 0.15f, w * 0.8f, h * 0.85f, 0xFFFB7185.toInt(), 0xFFE11D48.toInt(), Shader.TileMode.CLAMP)
        }
        val leftHead = RectF(w * 0.16f, h * 0.62f, w * 0.42f, h * 0.84f)
        val rightHead = RectF(w * 0.56f, h * 0.55f, w * 0.82f, h * 0.77f)
        canvas.drawOval(leftHead, notePaint)
        canvas.drawOval(rightHead, notePaint)

        val stemW = w * 0.085f
        canvas.drawRect(w * 0.335f, h * 0.22f, w * 0.335f + stemW, h * 0.73f, notePaint)
        canvas.drawRect(w * 0.735f, h * 0.15f, w * 0.735f + stemW, h * 0.66f, notePaint)

        val beam = Path().apply {
            moveTo(w * 0.335f, h * 0.21f)
            lineTo(w * 0.82f, h * 0.13f)
            lineTo(w * 0.82f, h * 0.26f)
            lineTo(w * 0.335f, h * 0.34f)
            close()
        }
        canvas.drawPath(beam, notePaint)
    }

    private fun createFolderDrawable(): Drawable = CanvasGlyphDrawable { canvas, w, h ->
        val tab = Path().apply {
            moveTo(w * 0.12f, h * 0.26f)
            cubicTo(w * 0.12f, h * 0.20f, w * 0.16f, h * 0.18f, w * 0.22f, h * 0.18f)
            lineTo(w * 0.42f, h * 0.18f)
            lineTo(w * 0.50f, h * 0.28f)
            lineTo(w * 0.84f, h * 0.28f)
            cubicTo(w * 0.87f, h * 0.28f, w * 0.89f, h * 0.31f, w * 0.89f, h * 0.35f)
            lineTo(w * 0.89f, h * 0.45f)
            lineTo(w * 0.12f, h * 0.45f)
            close()
        }
        canvas.drawPath(tab, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF60A5FA.toInt() })

        val front = RectF(w * 0.11f, h * 0.30f, w * 0.89f, h * 0.81f)
        canvas.drawRoundRect(front, w * 0.11f, w * 0.11f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF3B82F6.toInt()
            shader = LinearGradient(front.left, front.top, front.right, front.bottom, 0xFFBAE6FD.toInt(), 0xFF2563EB.toInt(), Shader.TileMode.CLAMP)
        })
    }

    fun createPhotosFlowerDrawable(): Drawable = CanvasGlyphDrawable { canvas, w, h ->
        val cx = w / 2f
        val cy = h / 2f
        val petalDist = minOf(w, h) * 0.22f
        val petalW = minOf(w, h) * 0.16f
        val petalH = minOf(w, h) * 0.24f
        val colors = intArrayOf(
            0xFFF97316.toInt(),
            0xFFFACC15.toInt(),
            0xFF84CC16.toInt(),
            0xFF22C55E.toInt(),
            0xFF06B6D4.toInt(),
            0xFF3B82F6.toInt(),
            0xFFA855F7.toInt(),
            0xFFEC4899.toInt()
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rect = RectF(-petalW, -petalH, petalW, petalH)
        for (i in 0 until 8) {
            val angleDeg = i * 45f
            paint.color = colors[i]
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(angleDeg)
            canvas.translate(0f, -petalDist)
            canvas.drawRoundRect(rect, petalW, petalW, paint)
            canvas.restore()
        }
        canvas.drawCircle(cx, cy, minOf(w, h) * 0.08f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFAFFFFFF.toInt()
        })
    }

    private class CanvasGlyphDrawable(
        private val drawBlock: (Canvas, Int, Int) -> Unit
    ) : Drawable() {
        override fun draw(canvas: Canvas) {
            val b = bounds
            val w = b.width().coerceAtLeast(1)
            val h = b.height().coerceAtLeast(1)
            val save = canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())
            drawBlock(canvas, w, h)
            canvas.restoreToCount(save)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Suppress("DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
