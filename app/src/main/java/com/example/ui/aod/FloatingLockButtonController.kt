package com.example.ui.aod

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import com.example.data.AodRepository
import com.example.databinding.ViewFloatingLockButtonBinding
import com.example.model.AodConfig
import kotlin.math.abs

/**
 * Draggable iPhone-style assistive circular lock button over Glass Home.
 * - Snaps cleanly to the nearest horizontal screen edge on release.
 * - Persists side + vertical normalized position inside AodRepository.
 * - Single tap enters pure-black Sleep Mode (with light haptic feedback).
 */
class FloatingLockButtonController(
    private val context: Context,
    private val binding: ViewFloatingLockButtonBinding,
    private val aodRepo: AodRepository,
    private val onLockTap: () -> Unit
) {

    private val density = context.resources.displayMetrics.density
    private val touchSlopPx = try {
        ViewConfiguration.get(context).scaledTouchSlop.toFloat().coerceAtLeast(10f)
    } catch (_: Throwable) {
        20f
    }
    private val edgeMarginPx = EDGE_MARGIN_DP * density
    private val snapInterpolator = DecelerateInterpolator()

    private var downRawX = 0f
    private var downRawY = 0f
    private var startX = 0f
    private var startY = 0f
    private var isDragging = false
    private var externallySuppressed = false
    private var topSafeInsetPx = 0f
    private var bottomSafeInsetPx = 0f

    init {
        setupTouch()
        applyConfig(aodRepo.currentConfig)
    }

    fun setSafeInsets(topPx: Int, bottomPx: Int) {
        topSafeInsetPx = topPx.toFloat()
        bottomSafeInsetPx = bottomPx.toFloat()
        positionFromConfig(aodRepo.currentConfig, animate = false)
    }

    fun setSuppressed(suppressed: Boolean) {
        externallySuppressed = suppressed
        updateVisibility(aodRepo.currentConfig)
    }

    fun applyConfig(cfg: AodConfig) {
        try {
            val sizePx = (cfg.floatingLockSizeDp * density).toInt()
                .coerceAtLeast((48 * density).toInt())
            val lp = binding.floatingLockButtonRoot.layoutParams
            if (lp != null && (lp.width != sizePx || lp.height != sizePx)) {
                lp.width = sizePx
                lp.height = sizePx
                binding.floatingLockButtonRoot.layoutParams = lp
            }

            val iconSizePx = (sizePx * 0.42f).toInt().coerceAtLeast((18 * density).toInt())
            val iconLp = binding.floatingLockButtonIcon.layoutParams
            if (iconLp != null && (iconLp.width != iconSizePx || iconLp.height != iconSizePx)) {
                iconLp.width = iconSizePx
                iconLp.height = iconSizePx
                binding.floatingLockButtonIcon.layoutParams = iconLp
            }

            val tint = AodConfig.parseHexColorSafe(cfg.floatingLockColorHex, Color.WHITE)
            val fillColor = Color.argb(
                88,
                (Color.red(tint) * 0.30f).toInt(),
                (Color.green(tint) * 0.30f).toInt(),
                (Color.blue(tint) * 0.30f).toInt()
            )
            val strokeColor = Color.argb(180, Color.red(tint), Color.green(tint), Color.blue(tint))
            binding.floatingLockButtonBg.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(fillColor)
                setStroke((1.5f * density).toInt().coerceAtLeast(1), strokeColor)
            }
            binding.floatingLockButtonIcon.setColorFilter(tint)
            binding.floatingLockButtonRoot.alpha = cfg.floatingLockAlpha
        } catch (_: Throwable) {
        }

        updateVisibility(cfg)
        positionFromConfig(cfg, animate = false)
    }

    private fun updateVisibility(cfg: AodConfig) {
        val visible = cfg.floatingLockEnabled && !externallySuppressed
        binding.floatingLockButtonRoot.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun positionFromConfig(cfg: AodConfig, animate: Boolean) {
        val root = binding.floatingLockButtonRoot
        val parent = root.parent as? ViewGroup ?: return
        val parentW = parent.width.toFloat()
        val parentH = parent.height.toFloat()
        if (parentW <= 0f || parentH <= 0f) {
            parent.post {
                if (parent.width > 0 && parent.height > 0) {
                    positionFromConfig(aodRepo.currentConfig, animate = false)
                }
            }
            return
        }
        val sizePx = (root.layoutParams?.width ?: root.width).toFloat()
            .coerceAtLeast(48f * density)
        val minY = topSafeInsetPx + 12f * density
        val maxY = (parentH - bottomSafeInsetPx - sizePx - 12f * density).coerceAtLeast(minY)
        val targetX = if (cfg.floatingLockSnapRight) {
            (parentW - sizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        } else {
            edgeMarginPx
        }
        val targetY = (minY + (maxY - minY) * ((cfg.floatingLockNormalizedY - AodConfig.MIN_FLOATING_LOCK_NORM_Y) /
            (AodConfig.MAX_FLOATING_LOCK_NORM_Y - AodConfig.MIN_FLOATING_LOCK_NORM_Y))).coerceIn(minY, maxY)

        if (animate) {
            root.animate().x(targetX).y(targetY).setDuration(SNAP_DURATION_MS)
                .setInterpolator(snapInterpolator).start()
        } else {
            root.animate().cancel()
            root.x = targetX
            root.y = targetY
        }
    }

    private fun setupTouch() {
        val root = binding.floatingLockButtonRoot
        root.setOnTouchListener { v, event ->
            val parent = v.parent as? ViewGroup ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = v.x
                    startY = v.y
                    isDragging = false
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90L).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!isDragging && (abs(dx) > touchSlopPx || abs(dy) > touchSlopPx)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        val sizeW = v.width.toFloat().coerceAtLeast(48f * density)
                        val sizeH = v.height.toFloat().coerceAtLeast(48f * density)
                        val minX = edgeMarginPx
                        val maxX = (parent.width - sizeW - edgeMarginPx).coerceAtLeast(minX)
                        val minY = topSafeInsetPx + 12f * density
                        val maxY = (parent.height - bottomSafeInsetPx - sizeH - 12f * density).coerceAtLeast(minY)
                        v.x = (startX + dx).coerceIn(minX, maxX)
                        v.y = (startY + dy).coerceIn(minY, maxY)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start()
                    if (!isDragging && event.actionMasked == MotionEvent.ACTION_UP) {
                        try {
                            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        } catch (_: Throwable) {
                        }
                        v.performClick()
                        onLockTap()
                    } else if (isDragging) {
                        snapToNearestEdgeAndSave(v, parent)
                    }
                    isDragging = false
                    true
                }
                else -> false
            }
        }
    }

    private fun snapToNearestEdgeAndSave(v: View, parent: ViewGroup) {
        val sizePx = v.width.toFloat().coerceAtLeast(48f * density)
        val (snapRight, targetX) = computeEdgeSnap(
            centerX = v.x + sizePx * 0.5f,
            parentWidth = parent.width.toFloat(),
            buttonSize = sizePx,
            edgeMarginPx = edgeMarginPx
        )
        val minY = topSafeInsetPx + 12f * density
        val maxY = (parent.height - bottomSafeInsetPx - sizePx - 12f * density).coerceAtLeast(minY)
        val frac = if (maxY > minY) ((v.y - minY) / (maxY - minY)).coerceIn(0f, 1f) else 0.5f
        val normY = AodConfig.MIN_FLOATING_LOCK_NORM_Y +
            frac * (AodConfig.MAX_FLOATING_LOCK_NORM_Y - AodConfig.MIN_FLOATING_LOCK_NORM_Y)

        v.animate()
            .x(targetX)
            .setDuration(SNAP_DURATION_MS)
            .setInterpolator(snapInterpolator)
            .start()

        aodRepo.update {
            it.copy(
                floatingLockSnapRight = snapRight,
                floatingLockNormalizedY = normY
            )
        }
    }

    fun release() {
        try {
            binding.floatingLockButtonRoot.animate().cancel()
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val EDGE_MARGIN_DP = 10f
        private const val SNAP_DURATION_MS = 220L

        /** Pure helper for deterministic edge-snap testing. Returns (snapRight, targetX). */
        fun computeEdgeSnap(
            centerX: Float,
            parentWidth: Float,
            buttonSize: Float,
            edgeMarginPx: Float
        ): Pair<Boolean, Float> {
            val snapRight = centerX >= parentWidth * 0.5f
            val targetX = if (snapRight) {
                (parentWidth - buttonSize - edgeMarginPx).coerceAtLeast(edgeMarginPx)
            } else {
                edgeMarginPx
            }
            return snapRight to targetX
        }
    }
}
