package com.example.data

import com.example.model.AppItem
import com.example.model.HeavyAppProtectionMode
import com.example.model.LaunchMode
import com.example.model.PerAppPopupPolicy
import com.example.model.PopupWindowConfig

sealed class PopupGuardDecision {
    data class ProceedPopup(val item: AppItem) : PopupGuardDecision()
    data class LaunchFullscreenDirectly(val item: AppItem) : PopupGuardDecision()
    data class LaunchSplitDirectly(val item: AppItem) : PopupGuardDecision()
    data class ShowHeavyAppPrompt(
        val item: AppItem,
        val reason: String,
        val isGameOrHeavy: Boolean,
        val isResizable: Boolean
    ) : PopupGuardDecision()
}

object HeavyAppGuard {

    private val knownHeavyPrefixes = listOf(
        "com.mihoyo.",
        "com.HoYoverse.",
        "com.tencent.ig",
        "com.pubg.",
        "com.activision.callofduty",
        "com.supercell.",
        "com.epicgames.",
        "com.roblox.",
        "com.mojang.",
        "com.ea.",
        "com.gameloft.",
        "com.riotgames.",
        "com.kurogame.",
        "com.garena.",
        "com.mobile.legends",
        "com.nianticlabs.",
        "com.nexon.",
        "com.netmarble.",
        "com.bandainamcogames.",
        "com.square_enix.",
        "com.rockstargames.",
        "org.dolphinemu",
        "org.ppsspp",
        "xyz.aethersx2",
        "com.citra.",
        "com.futuremark.",
        "com.primatelabs.",
        "com.antutu.",
        "com.adobe.premiererush",
        "com.blackmagicdesign."
    )

    private val heavyPackageKeywords = listOf(
        "genshin",
        "honkai",
        "starrail",
        "wuthering",
        "pubg",
        "fortnite",
        "callofduty",
        "codm",
        "wildrift",
        "valorant",
        "asphalt",
        "minecraft",
        "roblox",
        "emulator",
        "3dmark",
        "benchmark",
        "vulkan",
        "unity3d"
    )

    fun isHeavyOrGameApp(item: AppItem, config: PopupWindowConfig): Boolean {
        return inspectHeavyReason(item, config) != null
    }

    fun inspectHeavyReason(item: AppItem, config: PopupWindowConfig): String? {
        if (item.packageName in config.customHeavyPackages) {
            return "Marked as heavy / high-GPU app"
        }
        if (item.isSystemGame) {
            return "Android Game category (3D/GPU workload)"
        }
        val pkgLower = item.packageName.lowercase()
        if (knownHeavyPrefixes.any { pkgLower.startsWith(it.lowercase()) }) {
            return "High-graphics game or 3D engine"
        }
        if (heavyPackageKeywords.any { pkgLower.contains(it) }) {
            return "Heavy 3D/rendering package profile"
        }
        return null
    }

    fun resolveEffectiveMode(
        item: AppItem,
        explicitRequestedMode: LaunchMode?,
        config: PopupWindowConfig
    ): LaunchMode {
        if (explicitRequestedMode != null) {
            return explicitRequestedMode
        }
        return when (config.perAppPolicies[item.packageName] ?: PerAppPopupPolicy.AUTO) {
            PerAppPopupPolicy.ALWAYS_FULLSCREEN -> LaunchMode.FULLSCREEN
            PerAppPopupPolicy.FORCE_POPUP -> LaunchMode.POPUP
            PerAppPopupPolicy.FORCE_SPLIT -> LaunchMode.SPLIT
            PerAppPopupPolicy.AUTO -> config.defaultLaunchMode
        }
    }

    fun evaluateLaunch(
        item: AppItem,
        explicitRequestedMode: LaunchMode?,
        config: PopupWindowConfig,
        bypassGuardPrompt: Boolean = false
    ): PopupGuardDecision {
        val targetMode = resolveEffectiveMode(item, explicitRequestedMode, config)
        return when (targetMode) {
            LaunchMode.FULLSCREEN -> PopupGuardDecision.LaunchFullscreenDirectly(item)
            LaunchMode.SPLIT -> PopupGuardDecision.LaunchSplitDirectly(item)
            LaunchMode.POPUP -> evaluatePopupRequest(item, config, bypassGuardPrompt)
        }
    }

    private fun evaluatePopupRequest(
        item: AppItem,
        config: PopupWindowConfig,
        bypassGuardPrompt: Boolean
    ): PopupGuardDecision {
        val perAppPolicy = config.perAppPolicies[item.packageName] ?: PerAppPopupPolicy.AUTO
        if (bypassGuardPrompt || perAppPolicy == PerAppPopupPolicy.FORCE_POPUP) {
            return PopupGuardDecision.ProceedPopup(item)
        }

        val heavyReason = inspectHeavyReason(item, config)
        val isHeavy = heavyReason != null

        return when (config.heavyAppProtectionMode) {
            HeavyAppProtectionMode.FORCE_ALLOW -> PopupGuardDecision.ProceedPopup(item)
            HeavyAppProtectionMode.ALWAYS_ASK -> {
                val reasonText = heavyReason
                    ?: if (!item.isResizableActivity) "Activity marked non-resizable"
                    else "Manual confirmation enabled in Popup settings"
                PopupGuardDecision.ShowHeavyAppPrompt(
                    item = item,
                    reason = reasonText,
                    isGameOrHeavy = isHeavy,
                    isResizable = item.isResizableActivity
                )
            }
            HeavyAppProtectionMode.AUTO_WARN -> {
                if (isHeavy || !item.isResizableActivity) {
                    val reasonText = heavyReason ?: "App manifest marks window as non-resizable"
                    PopupGuardDecision.ShowHeavyAppPrompt(
                        item = item,
                        reason = reasonText,
                        isGameOrHeavy = isHeavy,
                        isResizable = item.isResizableActivity
                    )
                } else {
                    PopupGuardDecision.ProceedPopup(item)
                }
            }
        }
    }
}
