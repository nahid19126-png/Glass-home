package com.example.data

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.View
import android.content.ComponentName
import androidx.core.content.ContextCompat
import com.example.R
import com.example.model.AppItem
import com.example.model.MiniAppType
import com.example.model.PerAppIconConfig
import com.example.ui.glass.Black3dGlyphDrawableFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AppRepository(private val context: Context) {

    private val packageManager: PackageManager = context.packageManager

    suspend fun loadLaunchableApps(
        perAppConfigs: Map<String, PerAppIconConfig>
    ): List<AppItem> = withContext(Dispatchers.IO) {
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }

        val resolveList: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                mainIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(mainIntent, 0)
        }

        val selfPackage = context.packageName
        val installed = resolveList
            .asSequence()
            .filter { it.activityInfo != null && it.activityInfo.packageName != selfPackage }
            .filterNot { it.activityInfo.packageName.startsWith(MiniAppResolver.MINI_APP_PACKAGE_PREFIX) }
            .distinctBy { "${it.activityInfo.packageName}/${it.activityInfo.name}" }
            .map { info ->
                val activityInfo = info.activityInfo
                val appInfo = activityInfo.applicationInfo
                val pkg = activityInfo.packageName
                val activity = activityInfo.name
                val label = info.loadLabel(packageManager)?.toString()?.trim().orEmpty()
                    .ifEmpty { pkg }
                val rawIcon = try {
                    info.loadIcon(packageManager)
                } catch (_: Exception) {
                    null
                }
                val icon = if (pkg == CHROME_PACKAGE || pkg.startsWith("com.chrome.")) {
                    rawIcon ?: Black3dGlyphDrawableFactory.createChromeDrawable()
                } else {
                    rawIcon
                }
                val isGame = isSystemGameApp(appInfo)
                val isResizable = isActivityResizable(activityInfo)
                val custom = perAppConfigs[pkg]
                AppItem(
                    packageName = pkg,
                    activityName = activity,
                    label = label,
                    icon = icon,
                    styleOverride = custom?.styleOverride,
                    tintOverride = custom?.tintColorOverride,
                    iconScale = custom?.iconScale ?: 0.68f,
                    isSystemGame = isGame,
                    isResizableActivity = isResizable
                )
            }
            .toList()

        val launcherSettingsApp = createLauncherSettingsAppItem(perAppConfigs)
        (listOf(launcherSettingsApp) + installed).sortedBy { it.label.lowercase() }
    }

    private fun createLauncherSettingsAppItem(perAppConfigs: Map<String, PerAppIconConfig>): AppItem {
        val custom = perAppConfigs[LAUNCHER_SETTINGS_PACKAGE]
        return AppItem(
            packageName = LAUNCHER_SETTINGS_PACKAGE,
            activityName = "com.example.ui.settings.LauncherSettingsActivity",
            label = context.getString(R.string.launcher_settings_app_label),
            icon = Black3dGlyphDrawableFactory.createLauncherSettingsDrawable(),
            styleOverride = custom?.styleOverride,
            tintOverride = custom?.tintColorOverride,
            iconScale = custom?.iconScale ?: 0.72f,
            isSystemGame = false,
            isResizableActivity = true,
            isLauncherSettingsApp = true
        )
    }

    private fun isSystemGameApp(appInfo: ApplicationInfo?): Boolean {
        if (appInfo == null) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && appInfo.category == ApplicationInfo.CATEGORY_GAME) {
            return true
        }
        @Suppress("DEPRECATION")
        return (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0
    }

    private fun isActivityResizable(activityInfo: ActivityInfo): Boolean {
        return try {
            val field = ActivityInfo::class.java.getField("resizeMode")
            val resizeMode = field.getInt(activityInfo)
            // RESIZE_MODE_UNRESIZEABLE == 0 in AOSP ActivityInfo
            resizeMode != 0
        } catch (_: Exception) {
            true
        }
    }

    fun isPackageLaunchableOnDevice(packageName: String): Boolean {
        return try {
            packageManager.getLaunchIntentForPackage(packageName) != null
        } catch (_: Exception) {
            false
        }
    }

    fun launchApp(item: AppItem, anchorView: View? = null): Boolean {
        return try {
            val launchIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                component = ComponentName(item.packageName, item.activityName)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            }
            val options = anchorView?.let {
                ActivityOptions.makeScaleUpAnimation(it, 0, 0, it.width, it.height).toBundle()
            }
            context.startActivity(launchIntent, options)
            true
        } catch (_: Exception) {
            val fallback = packageManager.getLaunchIntentForPackage(item.packageName)
            if (fallback != null) {
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(fallback)
                true
            } else if (item.packageName == CHROME_PACKAGE) {
                try {
                    val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(webIntent)
                    true
                } catch (_: Exception) {
                    false
                }
            } else {
                false
            }
        }
    }

    fun launchPackage(packageName: String): Boolean {
        return try {
            val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun openAppInfo(packageName: String) {
        val targetPackage = if (packageName.startsWith(MiniAppResolver.MINI_APP_PACKAGE_PREFIX) ||
            packageName == LAUNCHER_SETTINGS_PACKAGE
        ) {
            context.packageName
        } else {
            packageName
        }
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", targetPackage, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    fun isDefaultHomeLauncher(): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
        }
        val resolveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.resolveActivity(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }
        return resolveInfo?.activityInfo?.packageName == context.packageName
    }

    fun openDefaultHomeSettings() {
        val intent = Intent(Settings.ACTION_HOME_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    companion object {
        const val LAUNCHER_SETTINGS_PACKAGE = "com.glasshome.app.launcher_settings"
        const val CHROME_PACKAGE = "com.android.chrome"
        private const val CHROME_MAIN_ACTIVITY = "com.google.android.apps.chrome.Main"
    }
}
