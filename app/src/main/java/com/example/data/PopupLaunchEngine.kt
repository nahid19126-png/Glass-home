package com.example.data

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.View
import com.example.model.AppItem
import com.example.model.LaunchMode
import com.example.model.MiniAppType
import com.example.model.PopupAnchorCorner
import com.example.model.PopupCapabilityReport
import com.example.model.PopupFallbackPolicy
import com.example.model.PopupSizePreset
import com.example.model.PopupWindowConfig
import com.example.model.ResolvedMiniApp
import kotlin.math.roundToInt

sealed class LaunchOutcome {
    data class LaunchedFullscreen(val item: AppItem) : LaunchOutcome()
    data class LaunchedOsFreeform(val item: AppItem, val bounds: Rect) : LaunchOutcome()
    data class LaunchedSplit(val item: AppItem) : LaunchOutcome()
    data class OpenInLauncherFloating(
        val item: AppItem,
        val resolved: ResolvedMiniApp,
        val startExpanded: Boolean = false,
        val isOsFreeformFallback: Boolean = false
    ) : LaunchOutcome()
    data class OpenInLauncherSplit(
        val item: AppItem,
        val resolved: ResolvedMiniApp
    ) : LaunchOutcome()
    data class ExternalOsSplitRequired(
        val item: AppItem,
        val report: PopupCapabilityReport
    ) : LaunchOutcome()
    data class LaunchFailed(val item: AppItem) : LaunchOutcome()
}

class PopupLaunchEngine(
    private val context: Context,
    private val appRepo: AppRepository
) {

    fun inspectCapabilities(item: AppItem, config: PopupWindowConfig): PopupCapabilityReport {
        val supportsFreeform = context.packageManager
            .hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT)
        val heavyReason = HeavyAppGuard.inspectHeavyReason(item, config)
        return PopupCapabilityReport(
            apiLevel = Build.VERSION.SDK_INT,
            supportsFreeformFeature = supportsFreeform,
            targetAppResizable = item.isResizableActivity,
            isHeavyOrGameApp = heavyReason != null,
            heavyReason = heavyReason,
            hasOverlayPermission = hasOverlayPermission(context),
            supportsFloatingCompanion = resolveFloatingWebUrl(item) != null
        )
    }

    fun launchWithMode(
        item: AppItem,
        mode: LaunchMode,
        config: PopupWindowConfig,
        anchorView: View? = null
    ): LaunchOutcome {
        val resolvedMiniApp = MiniAppResolver.resolve(context, item)
        if (resolvedMiniApp != null) {
            return when (mode) {
                LaunchMode.POPUP -> LaunchOutcome.OpenInLauncherFloating(item, resolvedMiniApp, startExpanded = false)
                LaunchMode.SPLIT -> LaunchOutcome.OpenInLauncherSplit(item, resolvedMiniApp)
                LaunchMode.FULLSCREEN -> {
                    if (item.isBuiltInMiniApp) {
                        val forceExpanded = config.perAppPolicies[item.packageName] == com.example.model.PerAppPopupPolicy.ALWAYS_FULLSCREEN
                        LaunchOutcome.OpenInLauncherFloating(item, resolvedMiniApp, startExpanded = forceExpanded)
                    } else if (item.packageName == AppRepository.CHROME_PACKAGE && !appRepo.isPackageLaunchableOnDevice(item.packageName)) {
                        LaunchOutcome.OpenInLauncherFloating(item, resolvedMiniApp, startExpanded = true)
                    } else if (appRepo.launchApp(item, anchorView)) {
                        LaunchOutcome.LaunchedFullscreen(item)
                    } else {
                        LaunchOutcome.LaunchFailed(item)
                    }
                }
            }
        }

        // External native app (cannot be rendered inside an in-launcher WebView/mini-app)
        return when (mode) {
            LaunchMode.FULLSCREEN -> {
                if (appRepo.launchApp(item, anchorView)) {
                    LaunchOutcome.LaunchedFullscreen(item)
                } else {
                    LaunchOutcome.LaunchFailed(item)
                }
            }
            LaunchMode.SPLIT -> {
                val report = inspectCapabilities(item, config)
                if ((context as? Activity)?.isInMultiWindowMode == true) {
                    launchAdjacentSplit(item)
                } else {
                    LaunchOutcome.ExternalOsSplitRequired(item, report)
                }
            }
            LaunchMode.POPUP -> launchExternalNativePopup(item, config)
        }
    }

    private fun launchExternalNativePopup(
        item: AppItem,
        config: PopupWindowConfig
    ): LaunchOutcome {
        val report = inspectCapabilities(item, config)

        if (report.supportsFreeformFeature && report.targetAppResizable) {
            val bounds = computeCurrentPopupBounds(config.defaultSizePreset, config.defaultAnchorCorner)
            if (tryStartOsFreeform(item, bounds)) {
                return LaunchOutcome.LaunchedOsFreeform(item, bounds)
            }
        }

        val companionUrl = resolveFloatingWebUrl(item)
        if (companionUrl != null && config.fallbackPolicy != PopupFallbackPolicy.FULLSCREEN_DIRECT) {
            return LaunchOutcome.OpenInLauncherFloating(
                item = item,
                resolved = ResolvedMiniApp(
                    type = MiniAppType.MINI_BROWSER,
                    title = item.label,
                    initialUrl = companionUrl
                ),
                startExpanded = false,
                isOsFreeformFallback = true
            )
        }

        // Honest reporting: do NOT fall back to fullscreen while claiming Popup mode.
        return LaunchOutcome.ExternalOsSplitRequired(item, report)
    }

    fun triggerExternalOsSplitOrAppInfo(item: AppItem): Boolean {
        val inMultiWindow = (context as? Activity)?.isInMultiWindowMode == true
        if (inMultiWindow) {
            val outcome = launchAdjacentSplit(item)
            if (outcome is LaunchOutcome.LaunchedSplit) return true
        }
        appRepo.openAppInfo(item.packageName)
        return false
    }

    fun tryForceOsFreeform(
        item: AppItem,
        sizePreset: PopupSizePreset,
        anchorCorner: PopupAnchorCorner
    ): LaunchOutcome {
        val bounds = computeCurrentPopupBounds(sizePreset, anchorCorner)
        return if (tryStartOsFreeform(item, bounds)) {
            LaunchOutcome.LaunchedOsFreeform(item, bounds)
        } else {
            LaunchOutcome.LaunchFailed(item)
        }
    }

    fun launchAdjacentSplit(item: AppItem): LaunchOutcome {
        return try {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = item.componentName
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK
            }
            context.startActivity(intent)
            LaunchOutcome.LaunchedSplit(item)
        } catch (_: Exception) {
            LaunchOutcome.LaunchFailed(item)
        }
    }

    fun computeCurrentPopupBounds(
        sizePreset: PopupSizePreset,
        anchorCorner: PopupAnchorCorner
    ): Rect {
        val metrics = context.resources.displayMetrics
        return calculatePopupBounds(
            screenWidthPx = metrics.widthPixels,
            screenHeightPx = metrics.heightPixels,
            density = metrics.density,
            sizePreset = sizePreset,
            anchorCorner = anchorCorner
        )
    }

    private fun tryStartOsFreeform(item: AppItem, bounds: Rect): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = item.componentName
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
            }
            val options = ActivityOptions.makeBasic()
            options.setLaunchBounds(bounds)
            applyFreeformWindowingModeReflection(options)
            context.startActivity(intent, options.toBundle())
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun applyFreeformWindowingModeReflection(options: ActivityOptions) {
        try {
            // WindowConfiguration.WINDOWING_MODE_FREEFORM == 5 in AOSP; hidden in public SDK
            val method = ActivityOptions::class.java.getMethod(
                "setLaunchWindowingMode",
                Int::class.javaPrimitiveType
            )
            method.invoke(options, 5)
        } catch (_: Exception) {
            // Silently ignore on SDK/OEM builds restricting hidden reflection; setLaunchBounds remains active
        }
    }

    companion object {
        fun hasOverlayPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    Settings.canDrawOverlays(context)
                } catch (_: Throwable) {
                    true
                }
            } else {
                true
            }
        }

        fun openOverlayPermissionSettings(context: Context): Boolean {
            val intents = listOf(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ),
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                )
            )
            for (intent in intents) {
                if (context !is Activity) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    if (intent.resolveActivity(context.packageManager) != null) {
                        context.startActivity(intent)
                        return true
                    }
                } catch (_: Exception) {
                    // Try next fallback settings screen
                }
            }
            return false
        }

        fun resolveFloatingWebUrl(item: AppItem): String? {
            val pkg = item.packageName.lowercase()
            val label = item.label.lowercase()
            return when {
                pkg == AppRepository.CHROME_PACKAGE || pkg.startsWith("com.chrome.") || label == "chrome" ->
                    "https://www.google.com"
                pkg == "com.google.android.apps.docs" || pkg.startsWith("com.google.android.apps.docs.") || label.contains("drive") ->
                    "https://drive.google.com"
                pkg == "com.google.android.apps.photos" || label == "photos" || label.contains("google photos") ->
                    "https://photos.google.com"
                pkg == "com.facebook.katana" || pkg == "com.facebook.lite" || label == "facebook" || label == "facebook lite" ->
                    "https://m.facebook.com"
                pkg == "com.zhiliaoapp.musically" ||
                    pkg == "com.zhiliaoapp.musically.go" ||
                    pkg == "com.ss.android.ugc.trill" ||
                    pkg == "com.ss.android.ugc.aweme" ||
                    label.contains("tiktok") ->
                    "https://www.tiktok.com"
                pkg == "com.google.android.youtube" || label == "youtube" ->
                    "https://m.youtube.com"
                pkg == "com.google.android.gm" || label == "gmail" ->
                    "https://mail.google.com"
                pkg == "com.google.android.calendar" || label == "calendar" ->
                    "https://calendar.google.com"
                pkg == "com.instagram.android" || pkg == "com.instagram.lite" || label == "instagram" ->
                    "https://www.instagram.com"
                else -> null
            }
        }

        const val LOCKED_FLOATING_ASPECT_RATIO = 16f / 9f

        fun resolveFloatingAspectRatio(): Float = LOCKED_FLOATING_ASPECT_RATIO

        fun resolvePortraitAspectRatio(screenWidthPx: Int, screenHeightPx: Int): Float =
            LOCKED_FLOATING_ASPECT_RATIO

        fun calculateAspectLockedSize(
            requestedWidth: Int,
            requestedHeight: Int,
            aspectRatio: Float,
            minWidth: Int,
            minHeight: Int,
            maxWidth: Int,
            maxHeight: Int
        ): Pair<Int, Int> {
            val safeRatio = aspectRatio.coerceIn(0.35f, 2.0f)
            val safeMinW = minWidth.coerceAtLeast(1)
            val safeMinH = minHeight.coerceAtLeast(1)
            val effectiveMaxW = maxWidth.coerceAtLeast(safeMinW)
            val effectiveMaxH = maxHeight.coerceAtLeast(safeMinH)

            // Fit strictly within [min..max] while keeping width / height == safeRatio (16:9 for floating windows)
            val maxFitH = minOf(effectiveMaxH.toFloat(), effectiveMaxW / safeRatio)
            val minFitH = maxOf(safeMinH.toFloat(), safeMinW / safeRatio)
            val targetHFromW = requestedWidth / safeRatio
            val blendedH = (requestedHeight.toFloat() * 0.5f) + (targetHFromW * 0.5f)
            val clampedH = if (minFitH <= maxFitH) {
                blendedH.coerceIn(minFitH, maxFitH)
            } else {
                maxFitH.coerceAtLeast(1f)
            }
            var finalH = clampedH.roundToInt().coerceIn(1, effectiveMaxH)
            var finalW = (finalH * safeRatio).roundToInt()
            if (finalW > effectiveMaxW) {
                finalW = effectiveMaxW
                finalH = (finalW / safeRatio).roundToInt().coerceIn(1, effectiveMaxH)
            } else if (finalW < 1) {
                finalW = 1
                finalH = (1f / safeRatio).roundToInt().coerceIn(1, effectiveMaxH)
            }
            return finalW to finalH
        }

        fun calculatePopupBounds(
            screenWidthPx: Int,
            screenHeightPx: Int,
            density: Float,
            sizePreset: PopupSizePreset,
            anchorCorner: PopupAnchorCorner
        ): Rect {
            val safeMarginX = (16f * density).roundToInt()
            val safeTop = (40f * density).roundToInt()
            val safeBottom = (48f * density).roundToInt()
            val ratio = resolveFloatingAspectRatio()
            val minWidth = (180f * density).roundToInt().coerceAtMost((screenWidthPx - safeMarginX * 2).coerceAtLeast(1))
            val minHeight = (minWidth / ratio).roundToInt()
                .coerceAtLeast((100f * density).roundToInt())
                .coerceAtMost((screenHeightPx - safeTop - safeBottom).coerceAtLeast(1))

            val availWidth = (screenWidthPx - safeMarginX * 2).coerceAtLeast(minWidth)
            val availHeight = (screenHeightPx - safeTop - safeBottom).coerceAtLeast(minHeight)

            val widthScale = when (sizePreset) {
                PopupSizePreset.COMPACT -> 0.64f
                PopupSizePreset.MEDIUM -> 0.80f
                PopupSizePreset.TALL -> 0.94f
            }
            val desiredW = (availWidth * widthScale).roundToInt()
            val desiredH = (desiredW / ratio).roundToInt()
            val (width, height) = calculateAspectLockedSize(
                requestedWidth = desiredW,
                requestedHeight = desiredH,
                aspectRatio = ratio,
                minWidth = minWidth,
                minHeight = minHeight,
                maxWidth = availWidth,
                maxHeight = availHeight
            )

            val left = when (anchorCorner) {
                PopupAnchorCorner.TOP_LEFT, PopupAnchorCorner.BOTTOM_LEFT -> safeMarginX
                PopupAnchorCorner.TOP_RIGHT, PopupAnchorCorner.BOTTOM_RIGHT ->
                    (screenWidthPx - safeMarginX - width).coerceAtLeast(safeMarginX)
                PopupAnchorCorner.CENTER ->
                    ((screenWidthPx - width) / 2f).roundToInt().coerceAtLeast(safeMarginX)
            }

            val top = when (anchorCorner) {
                PopupAnchorCorner.TOP_LEFT, PopupAnchorCorner.TOP_RIGHT -> safeTop
                PopupAnchorCorner.BOTTOM_LEFT, PopupAnchorCorner.BOTTOM_RIGHT ->
                    (screenHeightPx - safeBottom - height).coerceAtLeast(safeTop)
                PopupAnchorCorner.CENTER ->
                    ((screenHeightPx - height) / 2f).roundToInt().coerceAtLeast(safeTop)
            }

            return Rect(left, top, left + width, top + height)
        }
    }
}
