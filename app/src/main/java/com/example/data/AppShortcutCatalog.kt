package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import com.example.R
import com.example.model.AppItem
import com.example.model.AppShortcutOption

/**
 * Curated per-app shortcut catalog & real Android intent/system-bridge executor for Phase 7
 * resizable app-to-widget tiles (e.g. WhatsApp, Settings, YouTube, Chrome, Phone, Camera).
 */
object AppShortcutCatalog {

    private val whatsappShortcuts = listOf(
        AppShortcutOption("wa_camera", R.string.app_widget_shortcut_camera, R.drawable.ic_camera, "wa_camera"),
        AppShortcutOption("wa_meta_ai", R.string.app_widget_shortcut_meta_ai, R.drawable.ic_dynamic_island, "wa_meta_ai"),
        AppShortcutOption("wa_new_chat", R.string.app_widget_shortcut_new_chat, R.drawable.ic_edit, "wa_new_chat"),
        AppShortcutOption("wa_status", R.string.app_widget_shortcut_status, R.drawable.ic_videocam, "wa_status")
    )

    private val settingsShortcuts = listOf(
        AppShortcutOption("settings_wifi", R.string.app_widget_shortcut_wifi, R.drawable.ic_wifi, "settings_wifi"),
        AppShortcutOption("settings_bt", R.string.app_widget_shortcut_bluetooth, R.drawable.ic_bluetooth, "settings_bt"),
        AppShortcutOption("settings_battery", R.string.app_widget_shortcut_battery, R.drawable.ic_battery, "settings_battery"),
        AppShortcutOption("settings_display", R.string.app_widget_shortcut_display, R.drawable.ic_sun_brightness, "settings_display")
    )

    private val youtubeShortcuts = listOf(
        AppShortcutOption("yt_search", R.string.app_widget_shortcut_search, R.drawable.ic_search, "yt_search"),
        AppShortcutOption("yt_shorts", R.string.app_widget_shortcut_shorts, R.drawable.ic_play, "yt_shorts"),
        AppShortcutOption("yt_subs", R.string.app_widget_shortcut_subs, R.drawable.ic_videocam, "yt_subs")
    )

    private val browserShortcuts = listOf(
        AppShortcutOption("web_search", R.string.app_widget_shortcut_search, R.drawable.ic_search, "web_search"),
        AppShortcutOption("web_new_tab", R.string.app_widget_shortcut_open, R.drawable.ic_globe, "web_new_tab")
    )

    private val phoneShortcuts = listOf(
        AppShortcutOption("phone_dial", R.string.app_widget_shortcut_dial, R.drawable.ic_phone, "phone_dial"),
        AppShortcutOption("phone_contacts", R.string.app_widget_shortcut_contacts, R.drawable.ic_info, "phone_contacts")
    )

    private val cameraShortcuts = listOf(
        AppShortcutOption("cam_photo", R.string.app_widget_shortcut_camera, R.drawable.ic_camera, "cam_photo"),
        AppShortcutOption("cam_qr", R.string.app_widget_shortcut_status, R.drawable.ic_qr_code, "cam_qr")
    )

    private val genericShortcuts = listOf(
        AppShortcutOption("generic_open", R.string.app_widget_shortcut_open, R.drawable.ic_fullscreen, "generic_open"),
        AppShortcutOption("generic_split", R.string.action_open_split, R.drawable.ic_split_screen, "generic_split"),
        AppShortcutOption("generic_info", R.string.action_app_info, R.drawable.ic_info, "generic_info")
    )

    fun isResizableSupported(item: AppItem): Boolean {
        val pkg = item.packageName.lowercase()
        val label = item.label.lowercase()
        return pkg == "com.whatsapp" ||
            pkg.contains("whatsapp") ||
            label.contains("whatsapp") ||
            pkg == "com.android.settings" ||
            pkg == AppRepository.LAUNCHER_SETTINGS_PACKAGE ||
            label == "settings" ||
            label == "launcher settings" ||
            pkg.contains("youtube") ||
            pkg.contains("chrome") ||
            pkg.contains("browser") ||
            pkg.contains("dialer") ||
            pkg.contains("phone") ||
            pkg.contains("camera") ||
            item.isResizableActivity
    }

    fun getShortcutsForApp(item: AppItem): List<AppShortcutOption> {
        val pkg = item.packageName.lowercase()
        val label = item.label.lowercase()
        return when {
            pkg.contains("whatsapp") || label.contains("whatsapp") -> whatsappShortcuts
            pkg == "com.android.settings" ||
                pkg == AppRepository.LAUNCHER_SETTINGS_PACKAGE ||
                label.contains("settings") -> settingsShortcuts
            pkg.contains("youtube") || label.contains("youtube") -> youtubeShortcuts
            pkg.contains("chrome") || pkg.contains("browser") || label.contains("chrome") -> browserShortcuts
            pkg.contains("dialer") || pkg.contains("phone") || label.contains("phone") -> phoneShortcuts
            pkg.contains("camera") || label.contains("camera") -> cameraShortcuts
            else -> genericShortcuts
        }
    }

    fun findShortcut(item: AppItem, actionId: String?): AppShortcutOption? {
        if (actionId.isNullOrBlank()) return null
        return getShortcutsForApp(item).firstOrNull { it.id == actionId }
    }

    fun executeShortcut(
        context: Context,
        item: AppItem,
        option: AppShortcutOption,
        systemControl: SystemControlRepository,
        appRepo: AppRepository,
        onFallbackLaunch: (AppItem) -> Unit
    ): Boolean {
        return when (option.actionKey) {
            "settings_wifi" -> {
                systemControl.openWifiSystemSettings()
                true
            }
            "settings_bt" -> {
                systemControl.openBluetoothSettings()
                true
            }
            "settings_battery" -> {
                systemControl.openBatterySaverSettings()
                true
            }
            "settings_display" -> {
                systemControl.openDisplaySettings()
                true
            }
            "wa_camera" -> {
                val cameraIntent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                    setPackage(item.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startOrFallback(context, cameraIntent) { systemControl.openCamera() }
            }
            "wa_new_chat", "wa_meta_ai", "wa_status" -> {
                val uri = when (option.actionKey) {
                    "wa_new_chat" -> "https://wa.me/"
                    "wa_meta_ai" -> "https://wa.me/?text=Ask%20Meta%20AI"
                    else -> "whatsapp://send"
                }
                val waIntent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
                    setPackage(item.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startOrFallback(context, waIntent) { onFallbackLaunch(item) }
            }
            "yt_search", "yt_shorts", "yt_subs" -> {
                val url = when (option.actionKey) {
                    "yt_shorts" -> "https://www.youtube.com/shorts"
                    "yt_subs" -> "https://www.youtube.com/feed/subscriptions"
                    else -> "https://www.youtube.com/results?search_query="
                }
                val ytIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    setPackage(item.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startOrFallback(context, ytIntent) { onFallbackLaunch(item) }
            }
            "web_search", "web_new_tab" -> {
                val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")).apply {
                    setPackage(item.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startOrFallback(context, webIntent) { onFallbackLaunch(item) }
            }
            "phone_dial" -> {
                systemControl.openDialer()
                true
            }
            "phone_contacts" -> {
                val contactsIntent = Intent(Intent.ACTION_VIEW, Uri.parse("content://contacts/people/")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startOrFallback(context, contactsIntent) { onFallbackLaunch(item) }
            }
            "cam_photo" -> {
                systemControl.openCamera()
                true
            }
            "cam_qr" -> {
                systemControl.openQrScanner()
                true
            }
            "generic_info" -> {
                appRepo.openAppInfo(item.packageName)
                true
            }
            else -> {
                onFallbackLaunch(item)
                true
            }
        }
    }

    private fun startOrFallback(
        context: Context,
        intent: Intent,
        fallback: () -> Unit
    ): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            fallback()
            true
        }
    }
}
