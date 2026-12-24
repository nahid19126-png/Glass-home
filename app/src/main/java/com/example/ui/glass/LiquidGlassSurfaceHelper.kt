package com.example.ui.glass

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.drawable.shapes.RoundRectShape
import androidx.core.graphics.ColorUtils
import com.example.model.GlassThemeConfig
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import kotlin.math.roundToInt

/**
 * Renders 3D Liquid Glass UI surfaces & interactive controls:
 * - Translucent frosted glass cards, pills, search bars, and popup shells
 * - 3D sculpted crystal-droplet toggle switches (transparent lens thumb + frosted track)
 * - 3D sculpted crystal-ring slider knobs & frosted crystal tracks
 * - True translucent 3D frosted glass pill buttons, chips, and circular settings icon badges
 */
object LiquidGlassSurfaceHelper {

    fun createGlassCardDrawable(
        context: Context,
        config: GlassThemeConfig,
        cornerRadiusDp: Float = 26f,
        isActive: Boolean = false,
        activeAccentColor: Int = 0xFF38BDF8.toInt()
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val radiusPx = cornerRadiusDp * density
        val strokePx = (1.35f * density).coerceAtLeast(1.5f)
        return LiquidGlassPillDrawable(
            radiusPx = radiusPx,
            strokePx = strokePx,
            density = density,
            config = config,
            isCircle = false,
            isActive = isActive,
            activeAccentColor = activeAccentColor
        )
    }

    fun createCircleToggleDrawable(
        context: Context,
        config: GlassThemeConfig,
        isActive: Boolean,
        activeColor: Int = 0xFF38BDF8.toInt()
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val strokePx = (1.35f * density).coerceAtLeast(1.5f)
        return LiquidGlassPillDrawable(
            radiusPx = 999f * density,
            strokePx = strokePx,
            density = density,
            config = config,
            isCircle = true,
            isActive = isActive,
            activeAccentColor = activeColor
        )
    }

    fun createGlassSearchBarDrawable(
        context: Context,
        config: GlassThemeConfig = GlassThemeConfig()
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val searchCfg = config.copy(
            panelOpacity = 0.42f,
            panelTintColor = 0xFF1A2338.toInt(),
            panelGlowIntensity = 0.80f
        )
        return LiquidGlassPillDrawable(
            radiusPx = 99f * density,
            strokePx = (1.35f * density).coerceAtLeast(1.5f),
            density = density,
            config = searchCfg,
            isCircle = false,
            isActive = false,
            activeAccentColor = 0xFFE0F2FE.toInt(),
            forceDarkFrosted = true
        )
    }

    fun createSettingsSectionCardDrawable(
        context: Context,
        cornerRadiusDp: Float = 22f
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val cardCfg = GlassThemeConfig(
            panelOpacity = 0.56f,
            panelTintColor = 0xFF141B2D.toInt(),
            panelGlowIntensity = 0.62f
        )
        return LiquidGlassPillDrawable(
            radiusPx = cornerRadiusDp * density,
            strokePx = (1.15f * density).coerceAtLeast(1.3f),
            density = density,
            config = cardCfg,
            isCircle = false,
            isActive = false,
            activeAccentColor = 0xFFE0F2FE.toInt(),
            forceDarkFrosted = true
        )
    }

    fun createRowIconBadgeDrawable(
        context: Context,
        accentColor: Int,
        cornerRadiusDp: Float = 99f
    ): Drawable {
        val density = context.resources.displayMetrics.density
        return LiquidGlassPillDrawable(
            radiusPx = cornerRadiusDp * density,
            strokePx = (1.0f * density).coerceAtLeast(1.1f),
            density = density,
            config = GlassThemeConfig(panelOpacity = 0.85f, panelGlowIntensity = 0.72f),
            isCircle = cornerRadiusDp >= 48f,
            isActive = true,
            activeAccentColor = accentColor
        )
    }

    fun createDarkSmokyGlassCardDrawable(
        context: Context,
        config: GlassThemeConfig,
        cornerRadiusDp: Float = 26f,
        isActive: Boolean = false,
        activeAccentColor: Int = 0xFF2563EB.toInt()
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val radiusPx = cornerRadiusDp * density
        val strokePx = (1.25f * density).coerceAtLeast(1.4f)
        val frostedConfig = config.copy(
            panelOpacity = (0.24f + config.panelOpacity * 0.55f).coerceIn(0.22f, 0.72f),
            panelTintColor = if (isActive) {
                ColorUtils.blendARGB(0xFFE0F2FE.toInt(), activeAccentColor, 0.14f)
            } else {
                0xFFD8E6F8.toInt()
            },
            panelGlowIntensity = config.panelGlowIntensity.coerceAtLeast(0.78f)
        )
        return LiquidGlassPillDrawable(
            radiusPx = radiusPx,
            strokePx = strokePx,
            density = density,
            config = frostedConfig,
            isCircle = false,
            isActive = false,
            activeAccentColor = activeAccentColor,
            forceDarkFrosted = false,
            isLuminousCrystal = isActive
        )
    }

    fun createDarkSmokyCircleDrawable(
        context: Context,
        config: GlassThemeConfig,
        isActive: Boolean,
        activeColor: Int = 0xFF2563EB.toInt()
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val strokePx = (1.25f * density).coerceAtLeast(1.4f)
        val circleConfig = if (isActive) {
            config.copy(
                panelOpacity = 0.94f,
                panelTintColor = 0xFFFFFFFF.toInt(),
                panelGlowIntensity = 0.95f
            )
        } else {
            config.copy(
                panelOpacity = (0.34f + config.panelOpacity * 0.35f).coerceIn(0.32f, 0.64f),
                panelTintColor = 0xFF1E293B.toInt(),
                panelGlowIntensity = config.panelGlowIntensity.coerceAtLeast(0.74f)
            )
        }
        return LiquidGlassPillDrawable(
            radiusPx = 999f * density,
            strokePx = strokePx,
            density = density,
            config = circleConfig,
            isCircle = true,
            isActive = isActive,
            activeAccentColor = if (isActive) 0xFFF8FAFC.toInt() else activeColor,
            forceDarkFrosted = !isActive,
            isLuminousWhiteBadge = isActive
        )
    }

    fun createDarkSmokyPopupCardDrawable(
        context: Context,
        cornerRadiusDp: Float = 28f
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val radiusPx = cornerRadiusDp * density
        val strokePx = (1.35f * density).coerceAtLeast(1.5f)
        val popupConfig = GlassThemeConfig(
            panelOpacity = 0.72f,
            panelTintColor = 0xFF141D2E.toInt(),
            panelGlowIntensity = 0.86f
        )
        return LiquidGlassPillDrawable(
            radiusPx = radiusPx,
            strokePx = strokePx,
            density = density,
            config = popupConfig,
            isCircle = false,
            isActive = false,
            activeAccentColor = 0xFFE0F2FE.toInt(),
            forceDarkFrosted = true
        )
    }

    fun createFrostedMediaCardDrawable(
        context: Context,
        config: GlassThemeConfig,
        cornerRadiusDp: Float = 99f
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val radiusPx = cornerRadiusDp * density
        val strokePx = (1.3f * density).coerceAtLeast(1.4f)
        val mediaConfig = config.copy(
            panelOpacity = (0.78f + config.panelOpacity * 0.14f).coerceIn(0.78f, 0.92f),
            panelTintColor = 0xFF151E32.toInt(),
            panelGlowIntensity = config.panelGlowIntensity.coerceAtLeast(0.84f)
        )
        return LiquidGlassPillDrawable(
            radiusPx = radiusPx,
            strokePx = strokePx,
            density = density,
            config = mediaConfig,
            isCircle = false,
            isActive = false,
            activeAccentColor = 0xFFE0F2FE.toInt(),
            forceDarkFrosted = true
        )
    }

    fun createPickerFrameDrawable(
        context: Context,
        config: GlassThemeConfig,
        cornerRadiusDp: Float = 30f
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val frameConfig = config.copy(
            panelOpacity = (0.20f + config.panelOpacity * 0.30f).coerceIn(0.18f, 0.48f),
            panelTintColor = 0xFFE2EEFF.toInt(),
            panelGlowIntensity = config.panelGlowIntensity.coerceAtLeast(0.84f)
        )
        return LiquidGlassPillDrawable(
            radiusPx = cornerRadiusDp * density,
            strokePx = (1.4f * density).coerceAtLeast(1.5f),
            density = density,
            config = frameConfig,
            isCircle = false,
            isActive = false,
            activeAccentColor = 0xFFE0F2FE.toInt(),
            forceDarkFrosted = false,
            isLuminousCrystal = false
        )
    }

    fun createEditRotateBadgeDrawable(context: Context): Drawable {
        val density = context.resources.displayMetrics.density
        return LiquidGlassPillDrawable(
            radiusPx = 999f * density,
            strokePx = (1.25f * density).coerceAtLeast(1.3f),
            density = density,
            config = GlassThemeConfig(
                panelOpacity = 0.90f,
                panelTintColor = 0xFFDCF5EC.toInt(),
                panelGlowIntensity = 0.90f
            ),
            isCircle = true,
            isActive = true,
            activeAccentColor = 0xFFE2F5EE.toInt(),
            forceDarkFrosted = false,
            isLuminousWhiteBadge = true
        )
    }

    fun createRemoveBadgeDrawable(context: Context): Drawable {
        return RemoveMinusBadgeDrawable(context.resources.displayMetrics.density)
    }

    fun createCornerResizeHandleDrawable(context: Context): Drawable {
        return CornerResizeArcDrawable(context.resources.displayMetrics.density)
    }

    fun createEditSelectionFrameDrawable(
        context: Context,
        cornerRadiusDp: Float = 28f
    ): Drawable {
        val density = context.resources.displayMetrics.density
        return android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = cornerRadiusDp * density
            setColor(0x0DFFFFFF)
            setStroke((1.35f * density).roundToInt().coerceAtLeast(1), 0xCCFFFFFF.toInt())
        }
    }

    fun createDrawerFrostDrawable(
        context: Context,
        config: GlassThemeConfig
    ): Drawable {
        val density = context.resources.displayMetrics.density
        return android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                0x26FFFFFF,
                ColorUtils.setAlphaComponent(0xFFE0F2FE.toInt(), (24 + config.panelOpacity * 24).toInt().coerceIn(20, 44)),
                0x2A0F172A
            )
        ).apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            setStroke((0.8f * density).roundToInt(), 0x22FFFFFF)
        }
    }

    fun createLiquidGlassContextMenuDrawable(
        context: Context,
        config: GlassThemeConfig,
        cornerRadiusDp: Float = 26f,
        useOpaqueFallback: Boolean = false
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val menuCfg = config.copy(
            panelOpacity = if (useOpaqueFallback) 0.44f else 0.19f,
            panelTintColor = if (useOpaqueFallback) 0xFF1A263C.toInt() else 0xFFEAF3FF.toInt(),
            panelGlowIntensity = if (useOpaqueFallback) 0.86f else 0.96f
        )
        return LiquidGlassPillDrawable(
            radiusPx = cornerRadiusDp * density,
            strokePx = (1.15f * density).coerceAtLeast(1.25f),
            density = density,
            config = menuCfg,
            isCircle = false,
            isActive = false,
            activeAccentColor = 0xFFFFFFFF.toInt(),
            forceDarkFrosted = useOpaqueFallback,
            isLuminousCrystal = false
        )
    }

    fun createBorderlessMenuRowRipple(
        context: Context,
        cornerRadiusDp: Float = 14f,
        isDestructive: Boolean = false
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val radiusPx = cornerRadiusDp * density
        val radii = FloatArray(8) { radiusPx }
        val mask = ShapeDrawable(RoundRectShape(radii, null, null)).apply {
            paint.color = Color.WHITE
        }
        val rippleColor = if (isDestructive) 0x33FF6B6B else 0x26FFFFFF
        return RippleDrawable(ColorStateList.valueOf(rippleColor), null, mask)
    }

    fun createAppVaultCardDrawable(
        context: Context,
        config: GlassThemeConfig,
        cornerRadiusDp: Float = 24f
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val vaultCfg = config.copy(
            panelOpacity = 0.36f,
            panelTintColor = 0xFF0F172A.toInt(),
            panelGlowIntensity = 0.80f
        )
        return LiquidGlassPillDrawable(
            radiusPx = cornerRadiusDp * density,
            strokePx = (1.25f * density).coerceAtLeast(1.4f),
            density = density,
            config = vaultCfg,
            isCircle = false,
            isActive = false,
            activeAccentColor = 0xFFBAE6FD.toInt(),
            forceDarkFrosted = true
        )
    }

    /**
     * Global Popup Window Shell:
     * Smoked obsidian translucent frosted surface + 3D top/bottom specular meniscus
     * and chromatic rim highlights so any popup app stays crisp and readable over sharp Home icons.
     */
    fun createPopupShellDrawable(
        context: Context,
        config: GlassThemeConfig,
        cornerRadiusDp: Float = 24f
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val radiusPx = cornerRadiusDp * density
        val strokePx = (1.45f * density).coerceAtLeast(1.6f)
        val shellConfig = config.copy(
            panelOpacity = config.panelOpacity.coerceIn(0.46f, 0.58f),
            panelTintColor = 0xFF0A1224.toInt(),
            panelGlowIntensity = config.panelGlowIntensity.coerceAtLeast(0.76f)
        )
        return LiquidGlassPillDrawable(
            radiusPx = radiusPx,
            strokePx = strokePx,
            density = density,
            config = shellConfig,
            isCircle = false,
            isActive = false,
            activeAccentColor = 0xFF38BDF8.toInt(),
            forceDarkFrosted = true
        )
    }

    /**
     * Unified High-Legibility Liquid Glass Popover Menu (for top-right 3-dot menu across ALL popups):
     * ~88% smoked obsidian frosted surface with crisp cyan/white edge refraction.
     */
    fun createPopupPopoverMenuDrawable(
        context: Context,
        config: GlassThemeConfig,
        cornerRadiusDp: Float = 20f
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val radiusPx = cornerRadiusDp * density
        val strokePx = (1.4f * density).coerceAtLeast(1.5f)
        val menuConfig = config.copy(
            panelOpacity = 0.88f,
            panelTintColor = 0xFF0B1326.toInt(),
            panelGlowIntensity = config.panelGlowIntensity.coerceAtLeast(0.82f)
        )
        return LiquidGlassPillDrawable(
            radiusPx = radiusPx,
            strokePx = strokePx,
            density = density,
            config = menuConfig,
            isCircle = false,
            isActive = false,
            activeAccentColor = 0xFF38BDF8.toInt(),
            forceDarkFrosted = true
        )
    }

    /**
     * 3D Liquid Glass Switch (transparent crystal-droplet lens thumb + frosted glass capsule track).
     */
    fun createGlassSwitchTrackAndThumb(
        switchView: MaterialSwitch,
        useEmeraldChecked: Boolean = false
    ) {
        val density = switchView.resources.displayMetrics.density

        val trackStates = StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_checked),
                GlassSwitchTrackDrawable(
                    density = density,
                    isChecked = true,
                    useEmeraldChecked = useEmeraldChecked
                )
            )
            addState(
                intArrayOf(),
                GlassSwitchTrackDrawable(
                    density = density,
                    isChecked = false,
                    useEmeraldChecked = useEmeraldChecked
                )
            )
        }

        val thumbStates = StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_checked),
                GlassSwitchThumbDrawable(density = density, isChecked = true)
            )
            addState(
                intArrayOf(),
                GlassSwitchThumbDrawable(density = density, isChecked = false)
            )
        }

        switchView.trackTintList = null
        switchView.thumbTintList = null
        switchView.trackDecorationTintList = null
        switchView.thumbIconDrawable = null
        switchView.trackDrawable = trackStates
        switchView.thumbDrawable = thumbStates
    }

    /**
     * Styles Material 3 horizontal Slider with frosted crystal glass track & raised 3D glass-ring knob.
     */
    fun styleGlassSlider(slider: Slider) {
        val density = slider.resources.displayMetrics.density
        slider.trackHeight = (10f * density).roundToInt()
        slider.thumbRadius = (13f * density).roundToInt()
        slider.haloRadius = (20f * density).roundToInt()
        slider.trackActiveTintList = ColorStateList.valueOf(0xD9E2F1FF.toInt())
        slider.trackInactiveTintList = ColorStateList.valueOf(0x2EFFFFFF)
        slider.tickActiveTintList = ColorStateList.valueOf(0x880F172A.toInt())
        slider.tickInactiveTintList = ColorStateList.valueOf(0x55FFFFFF)
        slider.haloTintList = ColorStateList.valueOf(0x36FFFFFF)
        slider.setCustomThumbDrawable(GlassSliderThumbDrawable(density))
    }

    fun createLuminousGlassPillDrawable(
        context: Context,
        cornerRadiusDp: Float = 99f
    ): Drawable {
        val density = context.resources.displayMetrics.density
        return LiquidGlassPillDrawable(
            radiusPx = cornerRadiusDp * density,
            strokePx = (1.35f * density).coerceAtLeast(1.5f),
            density = density,
            config = GlassThemeConfig(
                panelOpacity = 0.56f,
                panelTintColor = 0xFFDBEAFE.toInt(),
                panelGlowIntensity = 0.96f
            ),
            isCircle = false,
            isActive = false,
            activeAccentColor = 0xFFE0F2FE.toInt(),
            forceDarkFrosted = false,
            isLuminousCrystal = true
        )
    }

    /**
     * Replaces plain flat solid-blue buttons / pill labels with true translucent 3D Liquid Glass pills
     * featuring frosted glass fill, specular meniscus sheen, luminous rim refraction, and ripple feedback.
     */
    fun styleGlassButton(
        button: android.widget.TextView,
        isPrimary: Boolean = false,
        isDestructive: Boolean = false
    ) {
        val density = button.resources.displayMetrics.density
        val radiusPx = 99f * density
        val strokePx = (1.35f * density).coerceAtLeast(1.5f)

        val pillConfig = when {
            isDestructive -> GlassThemeConfig(
                panelOpacity = 0.58f,
                panelTintColor = 0xFF7F1D3A.toInt(),
                panelGlowIntensity = 0.85f
            )
            isPrimary -> GlassThemeConfig(
                panelOpacity = 0.56f,
                panelTintColor = 0xFFDBEAFE.toInt(),
                panelGlowIntensity = 0.96f
            )
            else -> GlassThemeConfig(
                panelOpacity = 0.42f,
                panelTintColor = 0xFF1E293B.toInt(),
                panelGlowIntensity = 0.78f
            )
        }

        val glassDrawable = LiquidGlassPillDrawable(
            radiusPx = radiusPx,
            strokePx = strokePx,
            density = density,
            config = pillConfig,
            isCircle = false,
            isActive = false,
            activeAccentColor = if (isDestructive) 0xFFFB7185.toInt() else 0xFFE0F2FE.toInt(),
            forceDarkFrosted = !isPrimary,
            isLuminousCrystal = isPrimary
        )

        val radii = FloatArray(8) { radiusPx }
        val mask = ShapeDrawable(RoundRectShape(radii, null, null)).apply {
            paint.color = Color.WHITE
        }
        val rippleColor = ColorStateList.valueOf(
            if (isDestructive) 0x44FDA4AF else 0x48FFFFFF
        )

        val textColor = when {
            isDestructive -> 0xFFFECDD3.toInt()
            else -> Color.WHITE
        }

        if (button is MaterialButton) {
            button.backgroundTintList = null
            button.strokeWidth = 0
            button.strokeColor = null
            button.iconTint = ColorStateList.valueOf(textColor)
        }
        button.background = RippleDrawable(rippleColor, glassDrawable, mask)
        button.setTextColor(textColor)
        button.setShadowLayer(2f * density, 0f, 1f * density, 0x66020617)
        button.elevation = if (isPrimary) 5f * density else 2.5f * density
        LiquidGlassTouchHelper.attachPressEffect(button, cornerRadiusDp = 99f, pressedScale = 0.96f)
    }

    /**
     * Styles ChipGroup choices with luminous frosted crystal pills (no flat solid-blue chips).
     */
    fun styleGlassChipGroup(chipGroup: ChipGroup) {
        val density = chipGroup.resources.displayMetrics.density
        val bgColors = ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_checked),
                intArrayOf()
            ),
            intArrayOf(
                0x52E0F2FE,
                0x22FFFFFF
            )
        )
        val strokeColors = ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_checked),
                intArrayOf()
            ),
            intArrayOf(
                0xF2FFFFFF.toInt(),
                0x55FFFFFF
            )
        )
        val textColors = ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_checked),
                intArrayOf()
            ),
            intArrayOf(
                Color.WHITE,
                0xFFD8E4FA.toInt()
            )
        )
        for (i in 0 until chipGroup.childCount) {
            val chip = chipGroup.getChildAt(i) as? Chip ?: continue
            chip.chipBackgroundColor = bgColors
            chip.chipStrokeColor = strokeColors
            chip.chipStrokeWidth = 1.35f * density
            chip.chipCornerRadius = 999f * density
            chip.setTextColor(textColors)
            chip.checkedIconTint = ColorStateList.valueOf(Color.WHITE)
        }
    }

    private class GlassSwitchTrackDrawable(
        private val density: Float,
        private val isChecked: Boolean,
        private val useEmeraldChecked: Boolean = false
    ) : Drawable() {

        private val rect = RectF()
        private val meniscusRect = RectF()
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.25f * density
        }

        override fun getIntrinsicWidth(): Int = (56f * density).roundToInt()
        override fun getIntrinsicHeight(): Int = (30f * density).roundToInt()

        override fun draw(canvas: Canvas) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            if (w <= 0f || h <= 0f) return

            val pad = 1.5f * density
            rect.set(bounds.left + pad, bounds.top + pad, bounds.right - pad, bounds.bottom - pad)
            val r = rect.height() / 2f

            if (isChecked) {
                val glowColor = if (useEmeraldChecked) 0x5210B981 else 0x52E0F2FE
                glowPaint.shader = RadialGradient(
                    rect.centerX(),
                    rect.bottom,
                    rect.width() * 0.58f,
                    intArrayOf(glowColor, Color.TRANSPARENT),
                    floatArrayOf(0.25f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRoundRect(
                    rect.left - density,
                    rect.top,
                    rect.right + density,
                    rect.bottom + 3f * density,
                    r,
                    r,
                    glowPaint
                )
            }

            fillPaint.shader = if (isChecked) {
                if (useEmeraldChecked) {
                    LinearGradient(
                        rect.left, rect.top, rect.right, rect.bottom,
                        intArrayOf(0xFF10B981.toInt(), 0xFF22C55E.toInt(), 0xFF059669.toInt()),
                        floatArrayOf(0f, 0.52f, 1f),
                        Shader.TileMode.CLAMP
                    )
                } else {
                    LinearGradient(
                        rect.left, rect.top, rect.right, rect.bottom,
                        intArrayOf(0x9CE0F2FE.toInt(), 0x7A93C5FD, 0x94BAE6FD.toInt()),
                        floatArrayOf(0f, 0.52f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
            } else {
                LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    intArrayOf(0x4D334155, 0x380F172A, 0x451E293B),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(rect, r, r, fillPaint)

            meniscusRect.set(
                rect.left + rect.height() * 0.24f,
                rect.top + density,
                rect.right - rect.height() * 0.24f,
                rect.top + rect.height() * 0.44f
            )
            glossPaint.shader = LinearGradient(
                0f, meniscusRect.top, 0f, meniscusRect.bottom,
                if (isChecked) 0x80FFFFFF.toInt() else 0x4CFFFFFF,
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(meniscusRect, r, r, glossPaint)

            rimPaint.shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                intArrayOf(
                    if (isChecked) 0xF5FFFFFF.toInt() else 0x8CFFFFFF.toInt(),
                    if (isChecked && useEmeraldChecked) 0xCC6EE7B7.toInt() else if (isChecked) 0xCCBAE6FD.toInt() else 0x40BAE6FD,
                    if (isChecked) 0xE6FFFFFF.toInt() else 0x78FFFFFF
                ),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(rect, r, r, rimPaint)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            rimPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun getConstantState(): ConstantState = object : ConstantState() {
            override fun newDrawable(): Drawable =
                GlassSwitchTrackDrawable(density, isChecked, useEmeraldChecked)
            override fun getChangingConfigurations(): Int = 0
        }
    }

    private class GlassSwitchThumbDrawable(
        private val density: Float,
        private val isChecked: Boolean
    ) : Drawable() {

        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val domePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val meniscusPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.45f * density
        }
        private val innerCorePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val meniscusRect = RectF()

        override fun getIntrinsicWidth(): Int = (30f * density).roundToInt()
        override fun getIntrinsicHeight(): Int = (30f * density).roundToInt()

        override fun draw(canvas: Canvas) {
            val cx = bounds.exactCenterX()
            val cy = bounds.exactCenterY()
            val rad = (minOf(bounds.width(), bounds.height()) / 2f - 1.5f * density).coerceAtLeast(4f)

            shadowPaint.shader = RadialGradient(
                cx, cy + 1.4f * density, rad * 1.25f,
                intArrayOf(0x66000000, Color.TRANSPARENT),
                floatArrayOf(0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy + 1.4f * density, rad * 1.25f, shadowPaint)

            // Translucent 3D crystal lens body
            domePaint.shader = RadialGradient(
                cx - rad * 0.30f,
                cy - rad * 0.32f,
                rad * 1.38f,
                if (isChecked) {
                    intArrayOf(0xFAFFFFFF.toInt(), 0xBAE0F2FE.toInt(), 0x8C7DD3FC.toInt())
                } else {
                    intArrayOf(0xCCFFFFFF.toInt(), 0x84CBD5E1.toInt(), 0x62475569)
                },
                floatArrayOf(0f, 0.56f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, rad, domePaint)

            // Curved crystal droplet meniscus highlight
            meniscusRect.set(
                cx - rad * 0.62f,
                cy - rad * 0.80f,
                cx + rad * 0.44f,
                cy - rad * 0.08f
            )
            meniscusPaint.shader = LinearGradient(
                0f, meniscusRect.top, 0f, meniscusRect.bottom,
                0xE6FFFFFF.toInt(),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
            canvas.drawOval(meniscusRect, meniscusPaint)

            // Crisp luminous center droplet glow
            innerCorePaint.shader = RadialGradient(
                cx, cy, rad * 0.42f,
                intArrayOf(
                    if (isChecked) 0xF5FFFFFF.toInt() else 0x8CFFFFFF.toInt(),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.15f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, rad * 0.42f, innerCorePaint)

            // Refracted circular glass edge
            rimPaint.shader = SweepGradient(
                cx,
                cy,
                intArrayOf(
                    0xFAFFFFFF.toInt(),
                    0x94BAE6FD.toInt(),
                    0xEBFFFFFF.toInt(),
                    0x66CBD5E1,
                    0xFAFFFFFF.toInt()
                ),
                null
            )
            canvas.drawCircle(cx, cy, rad, rimPaint)
        }

        override fun setAlpha(alpha: Int) {
            domePaint.alpha = alpha
            rimPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            domePaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun getConstantState(): ConstantState = object : ConstantState() {
            override fun newDrawable(): Drawable = GlassSwitchThumbDrawable(density, isChecked)
            override fun getChangingConfigurations(): Int = 0
        }
    }

    /**
     * Sculpted 3D Crystal-Ring Knob matching attached slider UI references:
     * dark obsidian-crystal concave center + bright white glass inner highlight + luminous silver-ice outer ring.
     */
    private class GlassSliderThumbDrawable(
        private val density: Float
    ) : Drawable() {

        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val outerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val centerCrystalPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.4f * density
        }

        override fun getIntrinsicWidth(): Int = (26f * density).roundToInt()
        override fun getIntrinsicHeight(): Int = (26f * density).roundToInt()

        override fun draw(canvas: Canvas) {
            val cx = bounds.exactCenterX()
            val cy = bounds.exactCenterY()
            val rad = (minOf(bounds.width(), bounds.height()) / 2f - 1.5f * density).coerceAtLeast(5f)

            shadowPaint.shader = RadialGradient(
                cx, cy + 1.6f * density, rad * 1.28f,
                intArrayOf(0x78000000, Color.TRANSPARENT),
                floatArrayOf(0.50f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy + 1.6f * density, rad * 1.28f, shadowPaint)

            // Outer sculpted pearlescent crystal ring
            outerRingPaint.shader = RadialGradient(
                cx - rad * 0.25f,
                cy - rad * 0.25f,
                rad * 1.25f,
                intArrayOf(0xFFFFFFFF.toInt(), 0xFFE2E8F0.toInt(), 0xFF94A3B8.toInt()),
                floatArrayOf(0f, 0.65f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, rad, outerRingPaint)

            // Concave dark crystal core
            val coreRad = rad * 0.56f
            centerCrystalPaint.shader = LinearGradient(
                cx - coreRad, cy - coreRad, cx + coreRad, cy + coreRad,
                intArrayOf(0xFF0F172A.toInt(), 0xFF1E293B.toInt(), 0xFF334155.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, coreRad, centerCrystalPaint)

            // Specular droplet glint on top-left of crystal core
            glintPaint.color = 0xE6FFFFFF.toInt()
            canvas.drawCircle(cx - coreRad * 0.34f, cy - coreRad * 0.34f, coreRad * 0.24f, glintPaint)

            rimPaint.color = 0xF2FFFFFF.toInt()
            canvas.drawCircle(cx, cy, rad, rimPaint)
        }

        override fun setAlpha(alpha: Int) {
            outerRingPaint.alpha = alpha
            centerCrystalPaint.alpha = alpha
            rimPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            outerRingPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun getConstantState(): ConstantState = object : ConstantState() {
            override fun newDrawable(): Drawable = GlassSliderThumbDrawable(density)
            override fun getChangingConfigurations(): Int = 0
        }
    }

    private class LiquidGlassPillDrawable(
        private val radiusPx: Float,
        private val strokePx: Float,
        private val density: Float,
        private val config: GlassThemeConfig,
        private val isCircle: Boolean,
        private val isActive: Boolean,
        private val activeAccentColor: Int,
        private val forceDarkFrosted: Boolean = false,
        private val isLuminousCrystal: Boolean = false,
        private val isLuminousWhiteBadge: Boolean = false
    ) : Drawable() {

        private val boundsRect = RectF()
        private val insetRect = RectF()
        private val meniscusRect = RectF()

        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val diagonalSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bottomBouncePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokePx
        }
        private val innerEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokePx * 0.7f
        }

        private var cachedW = -1
        private var cachedH = -1

        private fun rebuildShadersIfNeeded(w: Int, h: Int) {
            if (w <= 0 || h <= 0 || (w == cachedW && h == cachedH)) return
            cachedW = w
            cachedH = h

            val pad = strokePx * 0.85f
            boundsRect.set(0f, 0f, w.toFloat(), h.toFloat())
            insetRect.set(pad, pad, w - pad, h - pad)

            shadowPaint.strokeWidth = 1.6f * density
            shadowPaint.color = if (isActive || forceDarkFrosted) 0x5A000000 else 0x33000000

            if (isLuminousWhiteBadge) {
                fillPaint.shader = RadialGradient(
                    w * 0.36f,
                    h * 0.30f,
                    maxOf(w, h) * 0.82f,
                    intArrayOf(
                        0xFFFFFFFF.toInt(),
                        ColorUtils.blendARGB(0xFFF1F5F9.toInt(), activeAccentColor, 0.20f),
                        ColorUtils.blendARGB(0xFFE2E8F0.toInt(), activeAccentColor, 0.25f)
                    ),
                    floatArrayOf(0f, 0.58f, 1f),
                    Shader.TileMode.CLAMP
                )
            } else if (isLuminousCrystal) {
                // Translucent pearlescent 3D frosted crystal pill (active cards or primary buttons)
                fillPaint.shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(
                        0x58FFFFFF,
                        0x30BAE6FD,
                        0x44E2E8F0
                    ),
                    floatArrayOf(0f, 0.50f, 1f),
                    Shader.TileMode.CLAMP
                )
            } else if (isActive) {
                fillPaint.shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(
                        ColorUtils.setAlphaComponent(ColorUtils.blendARGB(activeAccentColor, Color.WHITE, 0.24f), 232),
                        ColorUtils.setAlphaComponent(activeAccentColor, 212),
                        ColorUtils.setAlphaComponent(ColorUtils.blendARGB(activeAccentColor, 0xFF0A1228.toInt(), 0.22f), 220)
                    ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            } else if (forceDarkFrosted) {
                val baseAlpha = (config.panelOpacity * 245).toInt().coerceIn(72, 224)
                val midAlpha = (baseAlpha * 0.92f).toInt().coerceIn(66, 214)
                val botAlpha = (baseAlpha * 1.02f).toInt().coerceIn(78, 228)
                fillPaint.shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(
                        ColorUtils.setAlphaComponent(ColorUtils.blendARGB(config.panelTintColor, 0xFF1E293B.toInt(), 0.35f), baseAlpha),
                        ColorUtils.setAlphaComponent(ColorUtils.blendARGB(config.panelTintColor, 0xFF090F20.toInt(), 0.65f), midAlpha),
                        ColorUtils.setAlphaComponent(ColorUtils.blendARGB(config.panelTintColor, 0xFF142442.toInt(), 0.35f), botAlpha)
                    ),
                    floatArrayOf(0f, 0.50f, 1f),
                    Shader.TileMode.CLAMP
                )
            } else {
                val topAlpha = (config.panelOpacity * 170).toInt().coerceIn(32, 160)
                val midAlpha = (config.panelOpacity * 105).toInt().coerceIn(22, 118)
                val botAlpha = (config.panelOpacity * 142).toInt().coerceIn(28, 146)
                fillPaint.shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(
                        ColorUtils.setAlphaComponent(config.panelTintColor, topAlpha),
                        ColorUtils.setAlphaComponent(ColorUtils.blendARGB(config.panelTintColor, 0xFF0F1A30.toInt(), 0.42f), midAlpha),
                        ColorUtils.setAlphaComponent(ColorUtils.blendARGB(config.panelTintColor, 0xFFDBEAFE.toInt(), 0.35f), botAlpha)
                    ),
                    floatArrayOf(0f, 0.50f, 1f),
                    Shader.TileMode.CLAMP
                )
            }

            // Diagonal optical glass refraction band
            diagonalSheenPaint.shader = LinearGradient(
                0f, 0f, w * 0.65f, h * 0.55f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(Color.WHITE, if (isLuminousCrystal) 52 else if (forceDarkFrosted) 28 else 36),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )

            // Crisp top specular meniscus sheen
            val meniscusInsetX = insetRect.width() * 0.08f
            val meniscusHeight = (insetRect.height() * 0.44f).coerceAtMost(28f * density)
            meniscusRect.set(
                insetRect.left + meniscusInsetX,
                insetRect.top + strokePx * 0.5f,
                insetRect.right - meniscusInsetX,
                insetRect.top + meniscusHeight
            )
            glossPaint.shader = LinearGradient(
                0f, meniscusRect.top, 0f, meniscusRect.bottom,
                intArrayOf(
                    ColorUtils.setAlphaComponent(Color.WHITE, when {
                        isLuminousCrystal -> 132
                        isActive -> 112
                        forceDarkFrosted -> 56
                        else -> 86
                    }),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )

            // Bottom subtle refraction caustic bounce
            bottomBouncePaint.shader = LinearGradient(
                0f, insetRect.bottom - meniscusHeight * 0.8f, 0f, insetRect.bottom,
                intArrayOf(
                    Color.TRANSPARENT,
                    ColorUtils.setAlphaComponent(0xFFE0F2FE.toInt(), when {
                        isLuminousCrystal -> 78
                        isActive -> 68
                        forceDarkFrosted -> 36
                        else -> 50
                    })
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )

            val rimAlpha = if (isLuminousCrystal || isActive || forceDarkFrosted) 238 else (96 + config.panelGlowIntensity * 130).toInt().coerceIn(88, 232)
            val cyanAlpha = if (isLuminousCrystal) 215 else if (isActive || forceDarkFrosted) 185 else (72 + config.panelGlowIntensity * 98).toInt().coerceIn(64, 180)
            val violetAlpha = if (isLuminousCrystal) 175 else if (isActive || forceDarkFrosted) 150 else (58 + config.panelGlowIntensity * 88).toInt().coerceIn(50, 160)
            rimPaint.shader = SweepGradient(
                w / 2f,
                h / 2f,
                intArrayOf(
                    ColorUtils.setAlphaComponent(Color.WHITE, rimAlpha),
                    ColorUtils.setAlphaComponent(0xFFBAE6FD.toInt(), cyanAlpha),
                    ColorUtils.setAlphaComponent(Color.WHITE, (rimAlpha * 0.90f).toInt()),
                    ColorUtils.setAlphaComponent(0xFFC4B5FD.toInt(), violetAlpha),
                    ColorUtils.setAlphaComponent(Color.WHITE, rimAlpha)
                ),
                null
            )

            innerEdgePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, if (isLuminousCrystal) 115 else if (isActive) 92 else 58)
        }

        override fun draw(canvas: Canvas) {
            val w = bounds.width()
            val h = bounds.height()
            if (w <= 0 || h <= 0) return
            rebuildShadersIfNeeded(w, h)

            val r = if (isCircle) minOf(w, h) / 2f else minOf(radiusPx, minOf(w, h) / 2f)

            if (isCircle) {
                val cx = w / 2f
                val cy = h / 2f
                val rad = minOf(w, h) / 2f - strokePx * 0.85f
                canvas.drawCircle(cx, cy + 1f * density, rad, shadowPaint)
                canvas.drawCircle(cx, cy, rad, fillPaint)
                canvas.drawCircle(cx, cy, rad, diagonalSheenPaint)
                canvas.drawOval(meniscusRect, glossPaint)
                canvas.drawCircle(cx, cy, rad - strokePx, innerEdgePaint)
                canvas.drawCircle(cx, cy, rad, rimPaint)
            } else {
                canvas.drawRoundRect(
                    insetRect.left,
                    insetRect.top + 1f * density,
                    insetRect.right,
                    insetRect.bottom + 1f * density,
                    r,
                    r,
                    shadowPaint
                )
                canvas.drawRoundRect(insetRect, r, r, fillPaint)
                canvas.drawRoundRect(insetRect, r, r, diagonalSheenPaint)
                canvas.drawRoundRect(meniscusRect, r * 0.7f, r * 0.7f, glossPaint)
                canvas.drawRoundRect(
                    insetRect.left,
                    insetRect.bottom - meniscusRect.height() * 0.75f,
                    insetRect.right,
                    insetRect.bottom,
                    r * 0.7f,
                    r * 0.7f,
                    bottomBouncePaint
                )
                canvas.drawRoundRect(
                    insetRect.left + strokePx,
                    insetRect.top + strokePx,
                    insetRect.right - strokePx,
                    insetRect.bottom - strokePx,
                    (r - strokePx).coerceAtLeast(1f),
                    (r - strokePx).coerceAtLeast(1f),
                    innerEdgePaint
                )
                canvas.drawRoundRect(insetRect, r, r, rimPaint)
            }
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            rimPaint.alpha = alpha
            glossPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun getConstantState(): ConstantState = object : ConstantState() {
            override fun newDrawable(): Drawable = LiquidGlassPillDrawable(
                radiusPx = radiusPx,
                strokePx = strokePx,
                density = density,
                config = config,
                isCircle = isCircle,
                isActive = isActive,
                activeAccentColor = activeAccentColor,
                forceDarkFrosted = forceDarkFrosted,
                isLuminousCrystal = isLuminousCrystal,
                isLuminousWhiteBadge = isLuminousWhiteBadge
            )

            override fun getChangingConfigurations(): Int = 0
        }
    }

    private class RemoveMinusBadgeDrawable(
        private val density: Float
    ) : Drawable() {
        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x3A000000
        }
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xE6DCF5EC.toInt()
        }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.25f * density
            color = 0xF5FFFFFF.toInt()
        }
        private val minusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0F172A.toInt()
            strokeWidth = 2.2f * density
            strokeCap = Paint.Cap.ROUND
        }

        override fun getIntrinsicWidth(): Int = (24f * density).roundToInt()
        override fun getIntrinsicHeight(): Int = (24f * density).roundToInt()

        override fun draw(canvas: Canvas) {
            val cx = bounds.exactCenterX()
            val cy = bounds.exactCenterY()
            val r = (minOf(bounds.width(), bounds.height()) / 2f - 1.5f * density).coerceAtLeast(4f)
            canvas.drawCircle(cx, cy + 1f * density, r, shadowPaint)
            canvas.drawCircle(cx, cy, r, bgPaint)
            canvas.drawCircle(cx, cy, r, rimPaint)
            val halfDash = r * 0.44f
            canvas.drawLine(cx - halfDash, cy, cx + halfDash, cy, minusPaint)
        }

        override fun setAlpha(alpha: Int) {
            bgPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            bgPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun getConstantState(): ConstantState = object : ConstantState() {
            override fun newDrawable(): Drawable = RemoveMinusBadgeDrawable(density)
            override fun getChangingConfigurations(): Int = 0
        }
    }

    private class CornerResizeArcDrawable(
        private val density: Float
    ) : Drawable() {
        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6.2f * density
            strokeCap = Paint.Cap.ROUND
            color = 0x55000000
        }
        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4.2f * density
            strokeCap = Paint.Cap.ROUND
            color = 0xFAFFFFFF.toInt()
        }
        private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f * density
            strokeCap = Paint.Cap.ROUND
            color = 0xFFE0F2FE.toInt()
        }
        private val arcRect = RectF()

        override fun getIntrinsicWidth(): Int = (30f * density).roundToInt()
        override fun getIntrinsicHeight(): Int = (30f * density).roundToInt()

        override fun draw(canvas: Canvas) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            if (w <= 0f || h <= 0f) return
            val inset = 5f * density
            val size = minOf(w, h) - inset * 2f
            if (size <= 2f) return
            arcRect.set(
                bounds.right - inset - size,
                bounds.bottom - inset - size,
                bounds.right - inset,
                bounds.bottom - inset
            )
            canvas.drawArc(arcRect, 12f, 68f, false, shadowPaint)
            canvas.drawArc(arcRect, 12f, 68f, false, arcPaint)
            canvas.drawArc(arcRect, 20f, 50f, false, highlightPaint)
        }

        override fun setAlpha(alpha: Int) {
            arcPaint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            arcPaint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun getConstantState(): ConstantState = object : ConstantState() {
            override fun newDrawable(): Drawable = CornerResizeArcDrawable(density)
            override fun getChangingConfigurations(): Int = 0
        }
    }
}
