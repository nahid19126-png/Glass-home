package com.example.ui.popup

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.Window
import android.view.WindowManager
import com.example.R
import com.example.databinding.DialogHeavyAppWarningBinding
import com.example.model.AppItem
import com.example.model.GlassThemeConfig
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper

enum class HeavyWarningAction {
    LAUNCH_FULLSCREEN,
    FORCE_POPUP,
    LAUNCH_SPLIT
}

object HeavyAppWarningDialog {

    fun show(
        context: Context,
        item: AppItem,
        reason: String,
        themeConfig: GlassThemeConfig,
        onAction: (action: HeavyWarningAction, rememberChoice: Boolean) -> Unit
    ) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val binding = DialogHeavyAppWarningBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)

        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT
            )
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.55f)
        }

        binding.heavyWarningCard.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = context,
            config = themeConfig.copy(panelOpacity = themeConfig.panelOpacity.coerceAtLeast(0.42f)),
            cornerRadiusDp = 28f
        )

        binding.warningAppIcon.bindIcon(
            key = "warn_${item.packageName}",
            drawable = item.icon,
            style = item.styleOverride ?: themeConfig.globalIconStyle,
            tintOverride = item.tintOverride,
            iconScale = item.iconScale,
            themeConfig = themeConfig
        )
        binding.warningAppName.text = item.label
        binding.warningReasonBadge.text = context.getString(R.string.heavy_warning_reason_fmt, reason)
        binding.warningReasonBadge.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = context,
            config = themeConfig,
            cornerRadiusDp = 99f
        )

        LiquidGlassSurfaceHelper.createGlassSwitchTrackAndThumb(binding.switchRememberChoice)

        binding.btnWarningFullscreen.background =
            LiquidGlassSurfaceHelper.createLuminousGlassPillDrawable(context, cornerRadiusDp = 99f)
        binding.btnWarningSplit.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = context,
            config = themeConfig,
            cornerRadiusDp = 99f
        )
        binding.btnWarningForcePopup.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = context,
            config = themeConfig,
            cornerRadiusDp = 99f
        )

        LiquidGlassTouchHelper.attachPressEffect(binding.btnWarningFullscreen, cornerRadiusDp = 99f, pressedScale = 0.97f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnWarningSplit, cornerRadiusDp = 99f, pressedScale = 0.96f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnWarningForcePopup, cornerRadiusDp = 99f, pressedScale = 0.96f)

        binding.btnWarningFullscreen.setOnClickListener {
            val remember = binding.switchRememberChoice.isChecked
            dialog.dismiss()
            onAction(HeavyWarningAction.LAUNCH_FULLSCREEN, remember)
        }
        binding.btnWarningSplit.setOnClickListener {
            val remember = binding.switchRememberChoice.isChecked
            dialog.dismiss()
            onAction(HeavyWarningAction.LAUNCH_SPLIT, remember)
        }
        binding.btnWarningForcePopup.setOnClickListener {
            val remember = binding.switchRememberChoice.isChecked
            dialog.dismiss()
            onAction(HeavyWarningAction.FORCE_POPUP, remember)
        }

        dialog.show()
    }
}
