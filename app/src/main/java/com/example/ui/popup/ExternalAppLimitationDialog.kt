package com.example.ui.popup

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.view.WindowManager
import com.example.R
import com.example.data.PopupLaunchEngine
import com.example.databinding.DialogExternalSplitPromptBinding
import com.example.model.AppItem
import com.example.model.GlassThemeConfig
import com.example.model.PopupCapabilityReport
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper

enum class ExternalAppNoticeAction {
    OPEN_OVERLAY_PERMISSION,
    OPEN_OS_SPLIT_OR_INFO,
    OPEN_MINI_BROWSER_POPUP,
    OPEN_FULLSCREEN
}

object ExternalAppLimitationDialog {

    fun show(
        context: Context,
        item: AppItem,
        themeConfig: GlassThemeConfig,
        report: PopupCapabilityReport? = null,
        onAction: (ExternalAppNoticeAction) -> Unit
    ) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val binding = DialogExternalSplitPromptBinding.inflate(LayoutInflater.from(context))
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

        binding.externalNoticeCard.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = context,
            config = themeConfig.copy(panelOpacity = themeConfig.panelOpacity.coerceAtLeast(0.46f)),
            cornerRadiusDp = 28f
        )

        binding.externalAppIcon.bindIcon(
            key = "ext_${item.packageName}",
            drawable = item.icon,
            style = item.styleOverride ?: themeConfig.globalIconStyle,
            tintOverride = item.tintOverride,
            iconScale = item.iconScale,
            themeConfig = themeConfig
        )
        binding.externalAppName.text = item.label
        binding.externalNoticeBody.text = context.getString(R.string.external_split_body, item.label)

        val hasOverlay = report?.hasOverlayPermission ?: PopupLaunchEngine.hasOverlayPermission(context)
        val freeformLabel = if (report?.supportsFreeformFeature == true) "Supported" else "Disabled"
        val resizableLabel = if (report?.targetAppResizable ?: item.isResizableActivity) "Yes" else "No"
        binding.externalOverlayStatusText.text = if (hasOverlay) {
            context.getString(R.string.external_overlay_granted_status, freeformLabel, resizableLabel)
        } else {
            context.getString(R.string.external_overlay_missing_status)
        }
        binding.btnExternalOverlayPermission.visibility = if (!hasOverlay) View.VISIBLE else View.GONE

        binding.btnExternalOverlayPermission.background =
            LiquidGlassSurfaceHelper.createLuminousGlassPillDrawable(context, cornerRadiusDp = 99f)
        binding.btnExternalOsSplit.background =
            LiquidGlassSurfaceHelper.createLuminousGlassPillDrawable(context, cornerRadiusDp = 99f)
        binding.btnExternalMiniBrowser.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = context,
            config = themeConfig,
            cornerRadiusDp = 99f
        )
        binding.btnExternalFullscreen.background = LiquidGlassSurfaceHelper.createGlassCardDrawable(
            context = context,
            config = themeConfig,
            cornerRadiusDp = 99f
        )

        LiquidGlassTouchHelper.attachPressEffect(binding.btnExternalOverlayPermission, cornerRadiusDp = 99f, pressedScale = 0.97f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnExternalOsSplit, cornerRadiusDp = 99f, pressedScale = 0.97f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnExternalMiniBrowser, cornerRadiusDp = 99f, pressedScale = 0.96f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnExternalFullscreen, cornerRadiusDp = 99f, pressedScale = 0.96f)

        binding.btnExternalOverlayPermission.setOnClickListener {
            dialog.dismiss()
            onAction(ExternalAppNoticeAction.OPEN_OVERLAY_PERMISSION)
        }
        binding.btnExternalOsSplit.setOnClickListener {
            dialog.dismiss()
            onAction(ExternalAppNoticeAction.OPEN_OS_SPLIT_OR_INFO)
        }
        binding.btnExternalMiniBrowser.setOnClickListener {
            dialog.dismiss()
            onAction(ExternalAppNoticeAction.OPEN_MINI_BROWSER_POPUP)
        }
        binding.btnExternalFullscreen.setOnClickListener {
            dialog.dismiss()
            onAction(ExternalAppNoticeAction.OPEN_FULLSCREEN)
        }

        dialog.show()
    }
}
