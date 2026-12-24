package com.example.ui.controlpanel

import android.content.Context
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.R
import com.example.model.BatterySaverMode
import com.example.model.GlassThemeConfig
import com.example.model.ScreenTimeoutOption
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Builds interactive Liquid Glass option rows inside `cpDetailExtraList` for in-place
 * modification (Wi-Fi networks, Bluetooth devices, Display Sleep presets, Battery Saver tiers,
 * Hotspot SSID/password editor, Data Saver toggle).
 */
object ControlDetailInteractiveHelper {

    fun createInteractiveOptionRow(
        context: Context,
        iconRes: Int,
        title: String,
        subtitle: String,
        isSelected: Boolean,
        accentColor: Int = 0xFF2563EB.toInt(),
        tagName: String? = null,
        onClick: () -> Unit
    ): View {
        val density = context.resources.displayMetrics.density
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            tag = tagName
            background = LiquidGlassSurfaceHelper.createDarkSmokyGlassCardDrawable(
                context = context,
                config = GlassThemeConfig(),
                cornerRadiusDp = 18f,
                isActive = isSelected,
                activeAccentColor = accentColor
            )
            setPadding(
                (12 * density).toInt(),
                (10 * density).toInt(),
                (12 * density).toInt(),
                (10 * density).toInt()
            )
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (8 * density).toInt()
            }
        }

        row.addView(ImageView(context).apply {
            setImageResource(iconRes)
            setColorFilter(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams((20 * density).toInt(), (20 * density).toInt()).apply {
                marginEnd = (12 * density).toInt()
            }
        })

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 13.5f
        })
        if (subtitle.isNotBlank()) {
            textCol.addView(TextView(context).apply {
                text = subtitle
                setTextColor(if (isSelected) 0xF0FFFFFF.toInt() else 0xB8E2E8F0.toInt())
                textSize = 11.5f
            })
        }
        row.addView(textCol)

        if (isSelected) {
            row.addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_check)
                setColorFilter(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams((18 * density).toInt(), (18 * density).toInt()).apply {
                    marginStart = (8 * density).toInt()
                }
            })
        }

        LiquidGlassTouchHelper.attachPressEffect(row, cornerRadiusDp = 18f, pressedScale = 0.97f)
        row.setOnClickListener { onClick() }
        return row
    }

    fun buildSleepTimeoutSelector(
        context: Context,
        container: LinearLayout,
        activeTimeoutMs: Int,
        onTimeoutSelected: (ScreenTimeoutOption) -> Unit
    ) {
        val activeOpt = ScreenTimeoutOption.fromDurationMs(activeTimeoutMs)
        ScreenTimeoutOption.entries.forEach { opt ->
            container.addView(
                createInteractiveOptionRow(
                    context = context,
                    iconRes = R.drawable.ic_timeout,
                    title = opt.fullLabel,
                    subtitle = "Preset (${opt.shortLabel})",
                    isSelected = opt == activeOpt,
                    accentColor = 0xFF6366F1.toInt(),
                    tagName = "timeout_${opt.durationMs}"
                ) {
                    onTimeoutSelected(opt)
                }
            )
        }
    }

    fun buildBatterySaverSelector(
        context: Context,
        container: LinearLayout,
        activeMode: BatterySaverMode,
        onModeSelected: (BatterySaverMode) -> Unit
    ) {
        val options = listOf(
            Triple(BatterySaverMode.NORMAL, R.string.cp_battery_mode_normal_desc, 0xFF2563EB.toInt()),
            Triple(BatterySaverMode.BATTERY_SAVER, R.string.cp_battery_mode_saver_desc, 0xFF10B981.toInt()),
            Triple(BatterySaverMode.SUPER_BATTERY_SAVER, R.string.cp_battery_mode_super_desc, 0xFFF97316.toInt())
        )
        options.forEach { (mode, descRes, accent) ->
            container.addView(
                createInteractiveOptionRow(
                    context = context,
                    iconRes = R.drawable.ic_battery,
                    title = context.getString(mode.labelRes),
                    subtitle = context.getString(descRes),
                    isSelected = mode == activeMode,
                    accentColor = accent,
                    tagName = "battery_${mode.key}"
                ) {
                    onModeSelected(mode)
                }
            )
        }
    }

    fun showHotspotConfigDialog(
        context: Context,
        currentSsid: String,
        currentPassword: String,
        onSave: (ssid: String, password: String) -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        val pad = (18 * density).toInt()
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (8 * density).toInt(), pad, 0)
        }
        val ssidInput = EditText(context).apply {
            hint = context.getString(R.string.cp_hotspot_ssid_hint)
            setText(currentSsid)
        }
        val passInput = EditText(context).apply {
            hint = context.getString(R.string.cp_hotspot_pass_hint)
            setText(currentPassword)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        }
        layout.addView(ssidInput)
        layout.addView(passInput)

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.cp_hotspot_configure)
            .setView(layout)
            .setPositiveButton(R.string.cp_save) { _, _ ->
                val nextSsid = ssidInput.text?.toString()?.trim().orEmpty().ifBlank { currentSsid }
                val nextPass = passInput.text?.toString().orEmpty().ifBlank { currentPassword }
                onSave(nextSsid, nextPass)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }
}
