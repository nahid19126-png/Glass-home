package com.example

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppRepository
import com.example.data.HeavyAppGuard
import com.example.data.LaunchOutcome
import com.example.data.LauncherPreferences
import com.example.data.MiniAppResolver
import com.example.data.PopupGuardDecision
import com.example.data.PopupLaunchEngine
import com.example.model.AppItem
import com.example.model.GlassThemeConfig
import com.example.model.HeavyAppProtectionMode
import com.example.model.IconStylePreset
import com.example.model.LaunchMode
import com.example.model.MiniAppType
import com.example.model.PerAppIconConfig
import com.example.model.PerAppPopupPolicy
import com.example.model.PopupAnchorCorner
import com.example.model.PopupFallbackPolicy
import com.example.model.PopupSizePreset
import com.example.model.PopupWindowConfig
import com.example.ui.glass.LiquidGlassIconEngine
import com.example.ui.glass.LiquidGlassVerticalSliderView
import com.example.ui.miniapp.MiniAppContentFactory
import com.example.ui.miniapp.MiniCalculatorEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `app name matches Glass Home`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Glass Home", appName)
    }

    @Test
    fun `launcher preferences persist and reset cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        prefs.updateLayoutConfig { it.copy(gridColumns = 5, showDock = false) }
        prefs.setPerAppConfig(
            PerAppIconConfig(
                packageName = "com.test.app",
                styleOverride = IconStylePreset.NEON_PRISM,
                tintColorOverride = Color.CYAN,
                iconScale = 0.72f
            )
        )

        assertEquals(5, prefs.layoutConfig.value.gridColumns)
        assertFalse(prefs.layoutConfig.value.showDock)
        assertEquals(IconStylePreset.NEON_PRISM, prefs.perAppConfigs.value["com.test.app"]?.styleOverride)

        prefs.resetAllToDefaults()
        assertEquals(4, prefs.layoutConfig.value.gridColumns)
        assertTrue(prefs.layoutConfig.value.showDock)
        assertTrue(prefs.perAppConfigs.value.isEmpty())
    }

    @Test
    fun `liquid glass icon engine renders all presets cleanly`() {
        val sampleDrawable = ColorDrawable(0xFF3B82F6.toInt())
        val theme = GlassThemeConfig()
        IconStylePreset.entries.forEach { style ->
            val bitmap = LiquidGlassIconEngine.getOrCreateLiquidGlassIcon(
                cacheKey = "test_${style.key}",
                sourceDrawable = sampleDrawable,
                sizePx = 128,
                style = style,
                tintColorOverride = null,
                iconScale = 0.64f,
                themeConfig = theme
            )
            assertEquals(128, bitmap.width)
            assertEquals(128, bitmap.height)
            assertFalse(bitmap.isRecycled)
        }
    }

    @Test
    fun `vertical slider clamps progress between 0 and 1`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val slider = LiquidGlassVerticalSliderView(context)
        slider.setProgress(1.5f)
        assertEquals(1.0f, slider.getProgress(), 0.001f)
        slider.setProgress(-0.4f)
        assertEquals(0.0f, slider.getProgress(), 0.001f)
    }

    @Test
    fun `control tile matrix contains no duplicate primary toggles`() {
        val keys = com.example.model.ControlTileType.entries.map { it.key }
        assertEquals(keys.size, keys.distinct().size)
        val upperControls = setOf("wifi", "bluetooth", "flashlight", "dnd", "auto_rotate", "hotspot", "location", "airplane", "mobile_data")
        assertTrue(keys.none { it in upperControls })
    }

    @Test
    fun `popup preferences persist and reset cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        prefs.updatePopupConfig {
            it.copy(
                defaultLaunchMode = LaunchMode.POPUP,
                defaultSizePreset = PopupSizePreset.TALL,
                defaultAnchorCorner = PopupAnchorCorner.BOTTOM_RIGHT,
                heavyAppProtectionMode = HeavyAppProtectionMode.ALWAYS_ASK,
                fallbackPolicy = PopupFallbackPolicy.QUICK_VIEW_CONTAINER
            )
        }
        prefs.setPerAppPopupPolicy("com.mihoyo.genshinimpact", PerAppPopupPolicy.ALWAYS_FULLSCREEN)
        prefs.setCustomHeavyPackage("com.example.heavy3d", true)

        val saved = prefs.popupConfig.value
        assertEquals(LaunchMode.POPUP, saved.defaultLaunchMode)
        assertEquals(PopupSizePreset.TALL, saved.defaultSizePreset)
        assertEquals(PopupAnchorCorner.BOTTOM_RIGHT, saved.defaultAnchorCorner)
        assertEquals(HeavyAppProtectionMode.ALWAYS_ASK, saved.heavyAppProtectionMode)
        assertEquals(PopupFallbackPolicy.QUICK_VIEW_CONTAINER, saved.fallbackPolicy)
        assertEquals(PerAppPopupPolicy.ALWAYS_FULLSCREEN, saved.perAppPolicies["com.mihoyo.genshinimpact"])
        assertTrue("com.example.heavy3d" in saved.customHeavyPackages)

        prefs.resetAllToDefaults()
        val reset = prefs.popupConfig.value
        assertEquals(LaunchMode.FULLSCREEN, reset.defaultLaunchMode)
        assertEquals(PopupSizePreset.MEDIUM, reset.defaultSizePreset)
        assertTrue(reset.perAppPolicies.isEmpty())
        assertTrue(reset.customHeavyPackages.isEmpty())
    }

    @Test
    fun `heavy app guard protects 3D games and respects per-app overrides`() {
        val heavyGame = AppItem(
            packageName = "com.mihoyo.genshinimpact",
            activityName = "MainActivity",
            label = "Genshin Impact",
            icon = null,
            isSystemGame = true,
            isResizableActivity = false
        )
        val regularApp = AppItem(
            packageName = "com.android.calculator2",
            activityName = "Calculator",
            label = "Calculator",
            icon = null,
            isSystemGame = false,
            isResizableActivity = true
        )

        val autoConfig = PopupWindowConfig(heavyAppProtectionMode = HeavyAppProtectionMode.AUTO_WARN)

        // Heavy game triggers warning when popup requested
        val gameDecision = HeavyAppGuard.evaluateLaunch(heavyGame, LaunchMode.POPUP, autoConfig)
        assertTrue(gameDecision is PopupGuardDecision.ShowHeavyAppPrompt)

        // Regular app proceeds cleanly
        val regularDecision = HeavyAppGuard.evaluateLaunch(regularApp, LaunchMode.POPUP, autoConfig)
        assertTrue(regularDecision is PopupGuardDecision.ProceedPopup)

        // Force popup override skips warning
        val forcedConfig = autoConfig.copy(
            perAppPolicies = mapOf(heavyGame.packageName to PerAppPopupPolicy.FORCE_POPUP)
        )
        val forcedDecision = HeavyAppGuard.evaluateLaunch(heavyGame, LaunchMode.POPUP, forcedConfig)
        assertTrue(forcedDecision is PopupGuardDecision.ProceedPopup)

        // Always fullscreen per-app rule routes normal tap fullscreen even if default mode is POPUP
        val popupDefaultConfig = PopupWindowConfig(
            defaultLaunchMode = LaunchMode.POPUP,
            perAppPolicies = mapOf(heavyGame.packageName to PerAppPopupPolicy.ALWAYS_FULLSCREEN)
        )
        val defaultTapDecision = HeavyAppGuard.evaluateLaunch(heavyGame, null, popupDefaultConfig)
        assertTrue(defaultTapDecision is PopupGuardDecision.LaunchFullscreenDirectly)
    }

    @Test
    fun `popup bounds calculation respects anchor corners and screen safety margins`() {
        val compactTopLeft = PopupLaunchEngine.calculatePopupBounds(
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            density = 3f,
            sizePreset = PopupSizePreset.COMPACT,
            anchorCorner = PopupAnchorCorner.TOP_LEFT
        )
        val tallBottomRight = PopupLaunchEngine.calculatePopupBounds(
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            density = 3f,
            sizePreset = PopupSizePreset.TALL,
            anchorCorner = PopupAnchorCorner.BOTTOM_RIGHT
        )

        assertTrue(compactTopLeft.left >= 48)
        assertTrue(compactTopLeft.top >= 120)
        assertTrue(compactTopLeft.width() < tallBottomRight.width())
        assertTrue(compactTopLeft.height() < tallBottomRight.height())
        assertTrue(tallBottomRight.right <= 1080 - 48)
        assertTrue(tallBottomRight.bottom <= 2400 - 144)
    }

    @Test
    fun `anchored quick menu stays within screen safe bounds for dock and corner icons`() {
        val overlayW = 1080f
        val overlayH = 2400f
        val menuW = 768f
        val menuH = 960f
        val safeTop = 120f
        val safeBottom = 144f
        val sideMargin = 36f
        val gap = 30f

        // Bottom-right dock icon: should flip above anchor and clamp left of right margin
        val dockPos = com.example.ui.popup.AppQuickActionMenuController.computeMenuPosition(
            overlayWidth = overlayW,
            overlayHeight = overlayH,
            menuWidth = menuW,
            menuHeight = menuH,
            anchorLeft = 900f,
            anchorTop = 2050f,
            anchorWidth = 140f,
            anchorHeight = 140f,
            safeTop = safeTop,
            safeBottom = safeBottom,
            sideMargin = sideMargin,
            gap = gap
        )
        assertTrue(dockPos.x >= sideMargin)
        assertTrue(dockPos.x + menuW <= overlayW - sideMargin)
        assertTrue(dockPos.y >= safeTop)
        assertTrue(dockPos.y + menuH < 2050f)

        // Top-left icon: should flip below anchor and stay inside left/bottom bounds
        val topLeftPos = com.example.ui.popup.AppQuickActionMenuController.computeMenuPosition(
            overlayWidth = overlayW,
            overlayHeight = overlayH,
            menuWidth = menuW,
            menuHeight = menuH,
            anchorLeft = 24f,
            anchorTop = 140f,
            anchorWidth = 140f,
            anchorHeight = 140f,
            safeTop = safeTop,
            safeBottom = safeBottom,
            sideMargin = sideMargin,
            gap = gap
        )
        assertTrue(topLeftPos.x >= sideMargin)
        assertTrue(topLeftPos.y >= 140f + 140f)
        assertTrue(topLeftPos.y + menuH <= overlayH - safeBottom)
    }

    @Test
    fun `mini app resolver leaves native installed apps null so real apps launch natively`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val chrome = AppItem("com.android.chrome", "Main", "Chrome", null)
        val youtube = AppItem("com.google.android.youtube", "Main", "YouTube", null)
        val calc = AppItem("com.google.android.calculator", "Calc", "Calculator", null)
        val keep = AppItem("com.google.android.keep", "Keep", "Keep Notes", null)
        val spotify = AppItem("com.spotify.music", "Main", "Spotify", null)
        val files = AppItem("com.google.android.documentsui", "Main", "Files", null)
        val settings = AppItem("com.android.settings", "Settings", "Settings", null)

        assertNull(MiniAppResolver.resolve(context, chrome))
        assertNull(MiniAppResolver.resolve(context, youtube))
        assertNull(MiniAppResolver.resolve(context, calc))
        assertNull(MiniAppResolver.resolve(context, keep))
        assertNull(MiniAppResolver.resolve(context, spotify))
        assertNull(MiniAppResolver.resolve(context, files))
        assertNull(MiniAppResolver.resolve(context, settings))
    }

    @Test
    fun `mini calculator engine evaluates decimals division by zero percent sign and backspace`() {
        val calc = MiniCalculatorEngine()

        // 12.5 + 7.5 = 20
        calc.inputDigit("1")
        calc.inputDigit("2")
        calc.inputDot()
        calc.inputDigit("5")
        calc.inputOperator("+")
        calc.inputDigit("7")
        calc.inputDot()
        calc.inputDigit("5")
        calc.evaluate()
        assertEquals("20", calc.currentDisplay)

        // Toggle sign & percent: -20 -> 20 -> 0.2
        calc.toggleSign()
        assertEquals("-20", calc.currentDisplay)
        calc.toggleSign()
        assertEquals("20", calc.currentDisplay)
        calc.percent()
        assertEquals("0.2", calc.currentDisplay)

        // Backspace & division by zero
        calc.clear()
        calc.inputDigit("8")
        calc.inputDigit("4")
        calc.backspace()
        assertEquals("8", calc.currentDisplay)
        calc.inputOperator("÷")
        calc.inputDigit("0")
        calc.evaluate()
        assertEquals("Error", calc.currentDisplay)
    }

    @Test
    fun `browser url normalizer handles full urls domains start page and search queries`() {
        assertEquals("https://www.google.com", MiniAppContentFactory.normalizeUrlOrSearch("   "))
        assertEquals(MiniAppContentFactory.GLASS_START_URL, MiniAppContentFactory.normalizeUrlOrSearch("about:glass"))
        assertEquals("https://example.org", MiniAppContentFactory.normalizeUrlOrSearch("https://example.org"))
        assertEquals("https://wikipedia.org", MiniAppContentFactory.normalizeUrlOrSearch("wikipedia.org"))
        assertEquals(
            "https://www.google.com/search?q=liquid+glass+ui",
            MiniAppContentFactory.normalizeUrlOrSearch("liquid glass ui")
        )
        val html = MiniAppContentFactory.buildGlassStartHtml()
        assertTrue(html.contains("Glass Mini Browser"))
        assertTrue(html.contains("https://www.google.com"))
    }

    @Test
    fun `popup launch engine handles explicit mini items and honest external prompt for native apps`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = PopupLaunchEngine(context, AppRepository(context))
        val config = PopupWindowConfig()

        val builtInCalc = AppItem(
            packageName = "${MiniAppResolver.MINI_APP_PACKAGE_PREFIX}calculator",
            activityName = "CALCULATOR",
            label = "Glass Calc",
            icon = null,
            miniAppType = MiniAppType.CALCULATOR
        )
        val nativeApp = AppItem("com.android.settings", "Settings", "Settings", null)

        val calcDefaultTap = engine.launchWithMode(builtInCalc, LaunchMode.FULLSCREEN, config)
        assertTrue(calcDefaultTap is LaunchOutcome.OpenInLauncherFloating)
        assertFalse((calcDefaultTap as LaunchOutcome.OpenInLauncherFloating).startExpanded)

        val expandedConfig = config.copy(
            perAppPolicies = mapOf(builtInCalc.packageName to PerAppPopupPolicy.ALWAYS_FULLSCREEN)
        )
        val calcExpanded = engine.launchWithMode(builtInCalc, LaunchMode.FULLSCREEN, expandedConfig)
        assertTrue(calcExpanded is LaunchOutcome.OpenInLauncherFloating)
        assertTrue((calcExpanded as LaunchOutcome.OpenInLauncherFloating).startExpanded)

        val nativePopup = engine.launchWithMode(nativeApp, LaunchMode.POPUP, config)
        assertTrue(nativePopup is LaunchOutcome.ExternalOsSplitRequired)

        val nativeSplit = engine.launchWithMode(nativeApp, LaunchMode.SPLIT, config)
        assertTrue(nativeSplit is LaunchOutcome.ExternalOsSplitRequired)
    }

    @Test
    fun `app repository excludes built in mini app clones and only loads real apps plus settings`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = AppRepository(context)
        val loaded = repo.loadLaunchableApps(emptyMap())

        assertTrue(loaded.any { it.isLauncherSettingsApp })
        assertTrue(loaded.none { it.isBuiltInMiniApp })
        assertTrue(loaded.none { it.packageName.startsWith(MiniAppResolver.MINI_APP_PACKAGE_PREFIX) })
    }

    @Test
    fun `control tile editor reset restores defaults and fullscreen drop zone detects bottom hold`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetControlTilesToDefaults()

        val modified = prefs.controlTiles.value.map { it.copy(enabled = false) }
        prefs.updateControlTiles(modified)
        assertTrue(prefs.controlTiles.value.none { it.enabled })

        prefs.resetControlTilesToDefaults()
        assertTrue(prefs.controlTiles.value.any { it.enabled })
        assertTrue(prefs.controlTiles.value.any { !it.enabled })

        assertTrue(
            com.example.ui.popup.FloatingPopupWindowController.isInBottomFullscreenZone(
                rawY = 2320f,
                overlayTopOnScreen = 0f,
                overlayHeight = 2400f,
                bottomZoneHeightPx = 300f
            )
        )
        assertFalse(
            com.example.ui.popup.FloatingPopupWindowController.isInBottomFullscreenZone(
                rawY = 1200f,
                overlayTopOnScreen = 0f,
                overlayHeight = 2400f,
                bottomZoneHeightPx = 300f
            )
        )
    }

    @Test
    fun `quick note persistence and one-time mini app seeding work reliably`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        prefs.setQuickNote("Sprint Checklist", "Test floating popup & split view")
        assertEquals("Sprint Checklist", prefs.getQuickNoteTitle())
        assertEquals("Test floating popup & split view", prefs.getQuickNoteBody())

        prefs.seedMiniAppsOnHomeIfNeeded(listOf("com.glasshome.miniapp.browser", "com.glasshome.miniapp.calculator"))
        assertTrue("com.glasshome.miniapp.browser" in prefs.homePackages.value)
        assertTrue("com.glasshome.miniapp.calculator" in prefs.homePackages.value)
    }

    @Test
    fun `global popup shell and popover drawables render cleanly and all mini apps expose menu actions`() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val context = android.view.ContextThemeWrapper(appContext, R.style.Theme_GlassHome)
        val theme = GlassThemeConfig()

        val shell = com.example.ui.glass.LiquidGlassSurfaceHelper.createPopupShellDrawable(context, theme)
        val popover = com.example.ui.glass.LiquidGlassSurfaceHelper.createPopupPopoverMenuDrawable(context, theme)
        shell.setBounds(0, 0, 320, 440)
        popover.setBounds(0, 0, 224, 260)
        val bmp = android.graphics.Bitmap.createBitmap(320, 440, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        shell.draw(canvas)
        popover.draw(canvas)
        assertFalse(bmp.isRecycled)

        val prefs = LauncherPreferences.getInstance(appContext)
        val sysCtrl = com.example.data.SystemControlRepository(appContext)
        val appRepo = AppRepository(appContext)
        val parent = android.widget.FrameLayout(context)

        val calcMenu = MiniAppContentFactory.create(
            context, parent, MiniAppType.CALCULATOR, null, prefs, sysCtrl, appRepo, { emptyList() }
        ).menuActionsProvider()
        val notesMenu = MiniAppContentFactory.create(
            context, parent, MiniAppType.QUICK_NOTES, null, prefs, sysCtrl, appRepo, { emptyList() }
        ).menuActionsProvider()
        val dialerMenu = MiniAppContentFactory.create(
            context, parent, MiniAppType.MINI_DIALER, null, prefs, sysCtrl, appRepo, { emptyList() }
        ).menuActionsProvider()
        val flashlightMenu = MiniAppContentFactory.create(
            context, parent, MiniAppType.FLASHLIGHT_UTILITY, null, prefs, sysCtrl, appRepo, { emptyList() }
        ).menuActionsProvider()
        val musicMenu = MiniAppContentFactory.create(
            context, parent, MiniAppType.MUSIC_PLAYER, null, prefs, sysCtrl, appRepo, { emptyList() }
        ).menuActionsProvider()
        val filesMenu = MiniAppContentFactory.create(
            context, parent, MiniAppType.FILE_VIEWER, null, prefs, sysCtrl, appRepo, { emptyList() }
        ).menuActionsProvider()
        val camMenu = MiniAppContentFactory.create(
            context, parent, MiniAppType.MINI_CAMERA, null, prefs, sysCtrl, appRepo, { emptyList() }
        ).menuActionsProvider()

        assertTrue(calcMenu.isNotEmpty())
        assertTrue(notesMenu.isNotEmpty())
        assertTrue(dialerMenu.isNotEmpty())
        assertTrue(flashlightMenu.isNotEmpty())
        assertTrue(musicMenu.isNotEmpty())
        assertTrue(filesMenu.isNotEmpty())
        assertTrue(camMenu.isNotEmpty())
    }

    @Test
    fun `floating popup keeps home backdrop unblurred and scrim non-blocking`() {
        val controller = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup()
        val activity = controller.get()

        val popupOverlay = activity.findViewById<android.view.View>(R.id.floatingPopupInclude)
        val homeBackdrop = activity.findViewById<android.view.View>(R.id.homeBackdropBlurLayer)
        val homeWorkspace = activity.findViewById<android.view.View>(R.id.homeWorkspace)
        val scrim = activity.findViewById<android.view.View>(R.id.backdropScrim)

        // Open a floating popup via MiniApp through launch pipeline using reflection-free public launcher behavior:
        // Simulate floating popup open by clicking mini-app item after seeding or invoking popup controller
        val field = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("floatingPopupController")
        field.isAccessible = true
        val popupCtrl = field.get(activity) as com.example.ui.popup.FloatingPopupWindowController

        val calcItem = AppItem(
            packageName = "${MiniAppResolver.MINI_APP_PACKAGE_PREFIX}calculator",
            activityName = "CALCULATOR",
            label = "Glass Calc",
            icon = null,
            miniAppType = MiniAppType.CALCULATOR
        )
        popupCtrl.showMiniApp(
            sourceItem = calcItem,
            resolved = com.example.model.ResolvedMiniApp(MiniAppType.CALCULATOR, "Glass Calc", null),
            startExpanded = false
        )

        val homeTopBar = activity.findViewById<android.view.View>(R.id.homeTopBar)
        assertEquals(android.view.View.VISIBLE, popupOverlay.visibility)
        assertFalse(popupOverlay.isClickable)
        assertFalse(scrim.isClickable)
        assertEquals(android.view.View.VISIBLE, homeWorkspace.visibility)
        assertEquals(1f, homeWorkspace.alpha, 0.01f)
        assertEquals(1f, homeWorkspace.scaleX, 0.01f)
        assertEquals(1f, homeTopBar.alpha, 0.01f)
        assertEquals(0x14040814, (scrim.background as? ColorDrawable)?.color)
        assertTrue(homeBackdrop.visibility == android.view.View.VISIBLE)
    }

    @Test
    fun `settings activities inflate clean category rows, detail sub-screens, and 3d glass controls`() {
        val launcherController = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsActivity::class.java
        ).setup()
        val launcherActivity = launcherController.get()

        val searchInput = launcherActivity.findViewById<android.widget.EditText>(R.id.settingsSearchInput)
        val profileCard = launcherActivity.findViewById<android.view.View>(R.id.cardLauncherProfile)
        val groupConnectivity = launcherActivity.findViewById<android.view.View>(R.id.cardGroupConnectivity)
        val rowWifi = launcherActivity.findViewById<android.view.View>(R.id.rowWifiNetwork)
        val rowPopupSplit = launcherActivity.findViewById<android.view.View>(R.id.rowPopupSplit)
        val rowWallpaperBlur = launcherActivity.findViewById<android.view.View>(R.id.rowWallpaperBlur)
        val rowGridDock = launcherActivity.findViewById<android.view.View>(R.id.rowGridDock)

        assertEquals(android.view.View.VISIBLE, profileCard.visibility)
        assertEquals(android.view.View.VISIBLE, groupConnectivity.visibility)
        assertEquals(android.view.View.VISIBLE, rowWifi.visibility)
        assertEquals(android.view.View.VISIBLE, rowPopupSplit.visibility)

        searchInput.setText("popup")
        assertEquals(android.view.View.VISIBLE, rowPopupSplit.visibility)
        assertEquals(android.view.View.GONE, rowWallpaperBlur.visibility)
        assertEquals(android.view.View.GONE, groupConnectivity.visibility)

        searchInput.setText("")
        assertEquals(android.view.View.VISIBLE, rowWallpaperBlur.visibility)
        assertEquals(android.view.View.VISIBLE, groupConnectivity.visibility)

        rowGridDock.performClick()
        val startedIntent = org.robolectric.Shadows.shadowOf(launcherActivity).nextStartedActivity
        assertEquals(
            com.example.ui.settings.LauncherSettingsDetailActivity::class.java.name,
            startedIntent.component?.className
        )
        assertEquals(
            com.example.ui.settings.LauncherSettingsDetailActivity.SECTION_GRID_DOCK,
            startedIntent.getStringExtra(com.example.ui.settings.LauncherSettingsDetailActivity.EXTRA_SECTION)
        )

        val gridDetail = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsDetailActivity::class.java,
            startedIntent
        ).setup().get()
        val switchDock = gridDetail.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.switchShowDock)
        assertEquals(android.view.View.VISIBLE, gridDetail.findViewById<android.view.View>(R.id.detailGridDockSection).visibility)
        assertEquals(android.view.View.GONE, gridDetail.findViewById<android.view.View>(R.id.detailIconEngineSection).visibility)
        assertTrue(switchDock.trackDrawable != null)
        assertTrue(switchDock.thumbDrawable != null)

        val aboutIntent = com.example.ui.settings.LauncherSettingsDetailActivity.newIntent(
            launcherActivity,
            com.example.ui.settings.LauncherSettingsDetailActivity.SECTION_ABOUT_RESET
        )
        val aboutDetail = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsDetailActivity::class.java,
            aboutIntent
        ).setup().get()
        val btnSetDefault = aboutDetail.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnSetDefaultHome)
        assertEquals(android.view.View.VISIBLE, aboutDetail.findViewById<android.view.View>(R.id.detailAboutResetSection).visibility)
        assertTrue(btnSetDefault.background is android.graphics.drawable.RippleDrawable)
        assertNull(btnSetDefault.backgroundTintList)

        val cpController = org.robolectric.Robolectric.buildActivity(
            com.example.ui.controlpanel.ControlPanelSettingsActivity::class.java
        ).setup()
        val cpActivity = cpController.get()
        val switchTicks = cpActivity.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.switchShowTicks)
        assertTrue(switchTicks.trackDrawable != null)
        assertTrue(switchTicks.thumbDrawable != null)
    }

    @Test
    fun `control panel modular layout persists reorder resize remove and add`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetControlModulesToDefaults()

        val initial = prefs.controlModules.value
        assertTrue(initial.any { it.type == com.example.model.ControlModuleType.MEDIA_PLAYER && it.enabled })
        assertTrue(initial.any { it.type == com.example.model.ControlModuleType.AIRPLANE_PILL && !it.enabled })

        // Resize Media Player to compact 2-col, hide Hotspot, and enable Airplane
        val modified = initial.map { cfg ->
            when (cfg.type) {
                com.example.model.ControlModuleType.MEDIA_PLAYER -> cfg.copy(spanCols = 2, sizeTier = 1)
                com.example.model.ControlModuleType.HOTSPOT_PILL -> cfg.copy(enabled = false)
                com.example.model.ControlModuleType.AIRPLANE_PILL -> cfg.copy(enabled = true)
                else -> cfg
            }
        }
        prefs.updateControlModules(modified)

        val saved = prefs.controlModules.value
        assertEquals(2, saved.first { it.type == com.example.model.ControlModuleType.MEDIA_PLAYER }.spanCols)
        assertFalse(saved.first { it.type == com.example.model.ControlModuleType.HOTSPOT_PILL }.enabled)
        assertTrue(saved.first { it.type == com.example.model.ControlModuleType.AIRPLANE_PILL }.enabled)

        prefs.resetControlModulesToDefaults()
        val reset = prefs.controlModules.value
        assertEquals(4, reset.first { it.type == com.example.model.ControlModuleType.MEDIA_PLAYER }.spanCols)
        assertTrue(reset.first { it.type == com.example.model.ControlModuleType.HOTSPOT_PILL }.enabled)
        assertFalse(reset.first { it.type == com.example.model.ControlModuleType.AIRPLANE_PILL }.enabled)
    }

    @Test
    fun `control panel edit mode remove badge and frosted detail popups work end to end`() {
        val controller = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup()
        val activity = controller.get()

        val field = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        field.isAccessible = true
        val cpCtrl = field.get(activity) as com.example.ui.controlpanel.ControlPanelController

        cpCtrl.open()
        assertTrue(cpCtrl.isPanelOpen())

        val normalHeader = activity.findViewById<android.view.View>(R.id.cpNormalHeader)
        val editHeader = activity.findViewById<android.view.View>(R.id.cpEditHeader)
        val btnAddControl = activity.findViewById<android.view.View>(R.id.btnCpAddControl)
        val btnDone = activity.findViewById<android.view.View>(R.id.btnCpEditDone)
        val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.cpModulesRecycler)

        // Enter Edit Mode
        activity.findViewById<android.view.View>(R.id.btnCpEdit).performClick()
        assertTrue(cpCtrl.isEditModeActive())
        assertEquals(android.view.View.GONE, normalHeader.visibility)
        assertEquals(android.view.View.VISIBLE, editHeader.visibility)
        assertEquals(android.view.View.VISIBLE, btnAddControl.visibility)

        // Force layout pass to verify child remove badge visibility and click removal
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(1800, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 1800)
        val adapter = recycler.adapter as com.example.ui.controlpanel.ControlPanelModulesAdapter
        val initialModuleCount = adapter.getCurrentModules().size
        val initialEmptySlots = adapter.getGridCells().count {
            it is com.example.ui.controlpanel.ControlGridCell.EmptySlotCell
        }
        val firstHolder = recycler.findViewHolderForAdapterPosition(0)!!
        val removeBadge = firstHolder.itemView.findViewById<android.view.View>(R.id.edit_tile_remove_badge)
        assertEquals(android.view.View.VISIBLE, removeBadge.visibility)
        removeBadge.performClick()
        assertEquals(initialModuleCount - 1, adapter.getCurrentModules().size)
        assertTrue(
            adapter.getGridCells().count {
                it is com.example.ui.controlpanel.ControlGridCell.EmptySlotCell
            } > initialEmptySlots
        )

        // + Add a control opens sheet & Reset Panel Layout restores removed module
        btnAddControl.performClick()
        val addOverlay = activity.findViewById<android.view.View>(R.id.cpAddControlOverlay)
        assertEquals(android.view.View.VISIBLE, addOverlay.visibility)
        activity.findViewById<android.view.View>(R.id.btnCpResetPanelLayout).performClick()
        assertEquals(android.view.View.GONE, addOverlay.visibility)
        assertEquals(initialModuleCount, adapter.getCurrentModules().size)

        // Exit Edit Mode with Done
        btnDone.performClick()
        assertFalse(cpCtrl.isEditModeActive())
        assertEquals(android.view.View.VISIBLE, normalHeader.visibility)
        assertEquals(android.view.View.GONE, editHeader.visibility)

        // Tap compact Wi-Fi pill -> toggles Wi-Fi in place without closing or opening detail popup;
        // Long-press compact Wi-Fi pill -> opens frosted detail popup with "Wi-Fi" & "More Settings"
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(1800, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 1800)
        val wifiCard = recycler.findViewHolderForAdapterPosition(0)!!.itemView.findViewById<android.view.View>(R.id.modulePillCard)
        val detailOverlay = activity.findViewById<android.view.View>(R.id.cpDetailPopupInclude)
        wifiCard.performClick()
        assertFalse(cpCtrl.isDetailPopupOpen())
        assertTrue(cpCtrl.isPanelOpen())

        wifiCard.performLongClick()

        val detailTitle = activity.findViewById<android.widget.TextView>(R.id.cpDetailTitle)
        val btnMoreSettings = activity.findViewById<android.widget.TextView>(R.id.btnDetailMoreSettings)
        assertTrue(cpCtrl.isDetailPopupOpen())
        assertEquals(android.view.View.VISIBLE, detailOverlay.visibility)
        assertEquals("Wi-Fi", detailTitle.text.toString())
        assertEquals("More Settings", btnMoreSettings.text.toString())

        // Back closes detail popup first, keeping panel open cleanly
        assertTrue(cpCtrl.handleBackPressed())
        assertFalse(cpCtrl.isDetailPopupOpen())
        assertTrue(cpCtrl.isPanelOpen())
    }

    @Test
    fun `essential apps restore strictly using valid installed apps with zero synthetic mini clones`() = kotlinx.coroutines.runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val repo = AppRepository(context)
        val loaded = repo.loadLaunchableApps(emptyMap())

        assertTrue(loaded.any { it.isLauncherSettingsApp })
        assertTrue(loaded.none { it.isBuiltInMiniApp })

        val validPkgs = loaded.map { it.packageName }.toSet()
        val preferredDock = loaded.take(4).map { it.packageName }
        prefs.ensureEssentialAppsRestored(
            essentialHomePackages = listOf(AppRepository.LAUNCHER_SETTINGS_PACKAGE),
            preferredDockPackages = preferredDock,
            validPackages = validPkgs
        )

        assertTrue(AppRepository.LAUNCHER_SETTINGS_PACKAGE in prefs.homePackages.value)
        assertTrue(prefs.dockPackages.value.all { it in validPkgs })
    }

    @Test
    fun `black 3d is default icon style and preserves vivid chrome colors with fallback glyph`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()
        assertEquals(IconStylePreset.BLACK_3D, prefs.glassTheme.value.globalIconStyle)

        // Verify Black3dGlyphDrawableFactory.createChromeDrawable draws cleanly without crash
        val chromeDrawable = com.example.ui.glass.Black3dGlyphDrawableFactory.createChromeDrawable()
        val scratchBmp = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
        chromeDrawable.setBounds(0, 0, 96, 96)
        chromeDrawable.draw(android.graphics.Canvas(scratchBmp))

        // Build a pixel-backed Chrome-like glyph (transparent margins, red top hood, cobalt blue center)
        // so Robolectric's software Bitmap pipeline evaluates sculpt3dGlassGlyph deterministically
        val rawSize = 96
        val rawPixels = IntArray(rawSize * rawSize)
        val c = rawSize / 2f
        for (y in 0 until rawSize) {
            for (x in 0 until rawSize) {
                val dx = x - c
                val dy = y - c
                val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                rawPixels[y * rawSize + x] = when {
                    dist <= 16f -> 0xFF2563EB.toInt() // cobalt center
                    dist <= 34f && dy < 0 -> 0xFFEA4335.toInt() // vivid red top arc
                    dist <= 34f -> 0xFFFACC15.toInt() // warm yellow bottom arc
                    else -> android.graphics.Color.TRANSPARENT
                }
            }
        }
        val pixelBmp = android.graphics.Bitmap.createBitmap(rawSize, rawSize, android.graphics.Bitmap.Config.ARGB_8888).apply {
            setPixels(rawPixels, 0, rawSize, 0, 0, rawSize, rawSize)
        }
        val chromeBmp = LiquidGlassIconEngine.getOrCreateLiquidGlassIcon(
            cacheKey = "test_black3d_chrome_vivid",
            sourceDrawable = android.graphics.drawable.BitmapDrawable(context.resources, pixelBmp),
            sizePx = 128,
            style = IconStylePreset.BLACK_3D,
            tintColorOverride = null,
            iconScale = 0.72f,
            themeConfig = GlassThemeConfig()
        )
        assertEquals(128, chromeBmp.width)
        assertEquals(128, chromeBmp.height)
        assertFalse(chromeBmp.isRecycled)

        // Verify sculpt3dGlassGlyph in BLACK_3D retains vivid cobalt blue center & red top arc (never washed-out grey)
        val sculpted = LiquidGlassIconEngine.sculpt3dGlassGlyph(
            source = pixelBmp,
            style = IconStylePreset.BLACK_3D,
            accentColor = 0xFF2563EB.toInt(),
            specularGloss = 0.65f
        )
        val centerPixel = sculpted.getPixel(48, 48)
        assertTrue(Color.blue(centerPixel) > Color.red(centerPixel) + 40)
        val redArcPixel = sculpted.getPixel(48, 22)
        assertTrue(Color.red(redArcPixel) > Color.blue(redArcPixel) + 40)

        // Verify null drawable renders cleanly & fallback emblem bitmap produces opaque center pixels
        val fallbackIcon = LiquidGlassIconEngine.getOrCreateLiquidGlassIcon(
            cacheKey = "test_black3d_null_fallback",
            sourceDrawable = null,
            sizePx = 96,
            style = IconStylePreset.BLACK_3D,
            tintColorOverride = null,
            iconScale = 0.68f,
            themeConfig = GlassThemeConfig()
        )
        assertEquals(96, fallbackIcon.width)
        assertEquals(96, fallbackIcon.height)
        assertFalse(fallbackIcon.isRecycled)

        val fallbackGlyph = LiquidGlassIconEngine.createFallbackGlyphBitmap(96, 0xFF38BDF8.toInt())
        assertTrue(Color.alpha(fallbackGlyph.getPixel(48, 48)) > 200)
    }

    @Test
    fun `masterpiece layered wallpapers and parallax offsets respect depth ordering and keep home unblurred`() {
        com.example.model.WallpaperPreset.entries.forEach { preset ->
            val layers = com.example.ui.glass.WallpaperRenderer.generateLayeredPreset(preset, 240, 480)
            assertEquals(240, layers.farLayer.width)
            assertEquals(480, layers.farLayer.height)
            assertEquals(240, layers.midLayer.width)
            assertEquals(240, layers.foreLayer.width)
            assertFalse(layers.farLayer.isRecycled)
            assertFalse(layers.midLayer.isRecycled)
            assertFalse(layers.foreLayer.isRecycled)
        }

        val offsets = com.example.ui.glass.WallpaperParallaxController.computeLayerOffsetsPx(
            normalizedX = 0.8f,
            normalizedY = -0.5f,
            intensity = 1.0f,
            density = 3.0f
        )
        assertTrue(kotlin.math.abs(offsets.farX) < kotlin.math.abs(offsets.midX))
        assertTrue(kotlin.math.abs(offsets.midX) < kotlin.math.abs(offsets.foreX))
        assertTrue(kotlin.math.abs(offsets.farY) < kotlin.math.abs(offsets.midY))
        assertTrue(kotlin.math.abs(offsets.midY) < kotlin.math.abs(offsets.foreY))

        val controller = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup()
        val activity = controller.get()
        val farView = activity.findViewById<android.view.View>(R.id.wallpaperLayerFar)
        val midView = activity.findViewById<android.view.View>(R.id.wallpaperLayerMid)
        val foreView = activity.findViewById<android.view.View>(R.id.wallpaperLayerFore)
        val homeWorkspace = activity.findViewById<android.view.View>(R.id.homeWorkspace)

        assertTrue(farView.scaleX >= 1.05f)
        assertTrue(midView.scaleX >= 1.05f)
        assertTrue(foreView.scaleX >= 1.05f)
        assertEquals(0f, homeWorkspace.translationX, 0.01f)
        assertEquals(0f, homeWorkspace.translationY, 0.01f)
    }

    @Test
    fun `three layer depth wallpaper z order places clock between background and foreground crest and icons on top`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val layers = com.example.ui.glass.WallpaperRenderer.generateLayeredPreset(
            com.example.model.WallpaperPreset.AURORA_PRISM,
            240,
            480
        )
        assertEquals(240, layers.farLayer.width)
        assertEquals(480, layers.foreLayer.height)
        assertEquals(0, Color.alpha(layers.foreLayer.getPixel(120, 20))) // top sky clear behind date & top clock

        val controller = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup()
        val activity = controller.get()

        val parallaxContainer = activity.findViewById<android.view.View>(R.id.wallpaperParallaxContainer)
        val homeTopBar = activity.findViewById<android.view.View>(R.id.homeTopBar)
        val foreDepthContainer = activity.findViewById<android.view.View>(R.id.wallpaperForeDepthContainer)
        val homeWorkspace = activity.findViewById<android.view.View>(R.id.homeWorkspace)

        // Default clockSubjectDepthEnabled = true -> far (0) < clock (2dp) < fore (4dp) < icons/dock (6dp)
        assertTrue(parallaxContainer.elevation < homeTopBar.elevation)
        assertTrue(homeTopBar.elevation < foreDepthContainer.elevation)
        assertTrue(foreDepthContainer.elevation < homeWorkspace.elevation)

        // Disable Clock Subject Depth -> foreground drops behind clock while staying below icons
        prefs.updateLayoutConfig { it.copy(clockSubjectDepthEnabled = false) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(foreDepthContainer.elevation < homeTopBar.elevation)
        assertTrue(homeTopBar.elevation < homeWorkspace.elevation)
    }

    @Test
    fun `depth wallpaper composer segments foreground cutout and preferences persist ai wallpaper history`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        // Build synthetic scene with bright twilight sky at top and crisp dark mountain silhouette at 18% down
        val src = android.graphics.Bitmap.createBitmap(360, 640, android.graphics.Bitmap.Config.ARGB_8888)
        for (y in 0 until 640) {
            val rowColor = if (y < 115) Color.rgb(40, 120, 210) else Color.rgb(12, 18, 32)
            for (x in 0 until 360) {
                src.setPixel(x, y, rowColor)
            }
        }

        val pair = com.example.ai.DepthWallpaperComposer.composeDepthPair(src, 360, 640)
        assertEquals(360, pair.background.width)
        assertEquals(640, pair.background.height)
        assertEquals(0, Color.alpha(pair.foregroundSubject.getPixel(180, 30))) // transparent sky above crest
        assertTrue(Color.alpha(pair.foregroundSubject.getPixel(180, 320)) > 230) // opaque subject below

        val savedPaths = com.example.ai.DepthWallpaperComposer.saveWallpaperPair(
            context = context,
            id = "test_ai_1",
            background = pair.background,
            foreground = pair.foregroundSubject
        )
        val item = com.example.model.GeneratedWallpaperItem(
            id = "test_ai_1",
            prompt = "Snowy obsidian mountain",
            styleTag = "Minimalist",
            backgroundPath = savedPaths.first,
            foregroundPath = savedPaths.second,
            createdAtMs = 123456L
        )
        prefs.addGeneratedWallpaper(item, setActive = true)
        assertEquals("test_ai_1", prefs.activeGeneratedWallpaperId.value)
        assertEquals(1, prefs.generatedWallpaperHistory.value.size)

        // Switching to a curated preset deactivates the AI wallpaper while keeping history intact
        prefs.setWallpaperPreset(com.example.model.WallpaperPreset.COBALT_WAVE)
        assertEquals(null, prefs.activeGeneratedWallpaperId.value)
        assertEquals(1, prefs.generatedWallpaperHistory.value.size)

        // Deleting removes both history entry and disk files safely
        com.example.ai.DepthWallpaperComposer.deleteWallpaperFiles(item.backgroundPath, item.foregroundPath)
        prefs.deleteGeneratedWallpaper(item.id)
        assertTrue(prefs.generatedWallpaperHistory.value.isEmpty())
    }

    @Test
    fun `wallpaper depth studio detail screen renders ai generator and depth controls cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val intent = com.example.ui.settings.LauncherSettingsDetailActivity.newIntent(
            context,
            com.example.ui.settings.LauncherSettingsDetailActivity.SECTION_WALLPAPER_BLUR
        )
        val controller = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsDetailActivity::class.java,
            intent
        ).setup()
        val activity = controller.get()

        assertEquals(
            android.view.View.VISIBLE,
            activity.findViewById<android.view.View>(R.id.detailWallpaperBlurSection).visibility
        )
        assertEquals(
            android.view.View.VISIBLE,
            activity.findViewById<android.view.View>(R.id.cardAiWallpaperGenerator).visibility
        )

        val promptField = activity.findViewById<android.widget.EditText>(R.id.inputAiWallpaperPrompt)
        promptField.setText("Aurora emerald alpine peaks")
        assertEquals("Aurora emerald alpine peaks", promptField.text.toString())

        val clockDepthSwitch = activity.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.switchClockSubjectDepth
        )
        assertTrue(clockDepthSwitch.isChecked)
        clockDepthSwitch.isChecked = false
        assertEquals(false, prefs.layoutConfig.value.clockSubjectDepthEnabled)

        val depthSwitch = activity.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.switchWallpaperParallax
        )
        assertTrue(depthSwitch.isChecked)
        depthSwitch.isChecked = false
        assertEquals(false, prefs.layoutConfig.value.wallpaperParallaxEnabled)
    }

    @Test
    fun `multi-popup windows coexist simultaneously with staggered bounds and touch-to-front focus`() {
        val controller = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup()
        val activity = controller.get()

        val field = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("floatingPopupController")
        field.isAccessible = true
        val popupCtrl = field.get(activity) as com.example.ui.popup.FloatingPopupWindowController

        val notesItem = AppItem(
            packageName = "${MiniAppResolver.MINI_APP_PACKAGE_PREFIX}notes",
            activityName = "QUICK_NOTES",
            label = "Quick Notes",
            icon = null,
            miniAppType = MiniAppType.QUICK_NOTES
        )
        val calcItem = AppItem(
            packageName = "${MiniAppResolver.MINI_APP_PACKAGE_PREFIX}calculator",
            activityName = "CALCULATOR",
            label = "Glass Calc",
            icon = null,
            miniAppType = MiniAppType.CALCULATOR
        )
        val chromeItem = AppItem(
            packageName = AppRepository.CHROME_PACKAGE,
            activityName = "Chrome",
            label = "Chrome",
            icon = null
        )

        popupCtrl.showMiniApp(
            notesItem,
            com.example.model.ResolvedMiniApp(MiniAppType.QUICK_NOTES, "Quick Notes", null),
            startExpanded = false
        )
        popupCtrl.showMiniApp(
            calcItem,
            com.example.model.ResolvedMiniApp(MiniAppType.CALCULATOR, "Glass Calc", null),
            startExpanded = false
        )
        popupCtrl.showMiniApp(
            chromeItem,
            com.example.model.ResolvedMiniApp(MiniAppType.MINI_BROWSER, "Chrome", "https://www.google.com"),
            startExpanded = false
        )

        val windowsContainer = activity.findViewById<android.widget.FrameLayout>(R.id.floatingWindowsContainer)
        assertEquals(3, popupCtrl.getOpenWindowCount())
        assertEquals(3, windowsContainer.childCount)
        assertEquals(AppRepository.CHROME_PACKAGE, popupCtrl.getFocusedWindowPackage())

        val notesCard = popupCtrl.getWindowCardView(notesItem.packageName)!!
        val calcCard = popupCtrl.getWindowCardView(calcItem.packageName)!!
        val chromeCard = popupCtrl.getWindowCardView(chromeItem.packageName)!!

        // Windows are staggered rather than stacked blindly pixel-for-pixel
        assertTrue(
            notesCard.translationX != calcCard.translationX ||
                notesCard.translationY != calcCard.translationY
        )
        // Chrome (most recently opened) has highest elevation
        assertTrue(notesCard.elevation < calcCard.elevation)
        assertTrue(calcCard.elevation < chromeCard.elevation)

        // Touching Quick Notes brings it to front while keeping Calculator and Chrome open
        val downEvent = android.view.MotionEvent.obtain(
            100L,
            100L,
            android.view.MotionEvent.ACTION_DOWN,
            40f,
            40f,
            0
        )
        notesCard.dispatchTouchEvent(downEvent)
        downEvent.recycle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertEquals(notesItem.packageName, popupCtrl.getFocusedWindowPackage())
        assertTrue(notesCard.elevation > chromeCard.elevation)
        assertEquals(3, popupCtrl.getOpenWindowCount())

        // Closing Calculator keeps Quick Notes and Chrome alive
        popupCtrl.closeWindowByPackage(calcItem.packageName)
        assertEquals(2, popupCtrl.getOpenWindowCount())
        assertEquals(
            setOf(notesItem.packageName, AppRepository.CHROME_PACKAGE),
            popupCtrl.getOpenWindowPackages().toSet()
        )
    }

    @Test
    fun `always-on-top popups remain visible above drawer fullscreen app and split view`() {
        val controller = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup()
        val activity = controller.get()

        val rootContainer = activity.findViewById<android.widget.FrameLayout>(R.id.rootContainer)
        rootContainer.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        rootContainer.layout(0, 0, 1080, 2400)

        val popupField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("floatingPopupController")
        popupField.isAccessible = true
        val popupCtrl = popupField.get(activity) as com.example.ui.popup.FloatingPopupWindowController

        val fullscreenField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("fullscreenAppController")
        fullscreenField.isAccessible = true
        val fullscreenCtrl = fullscreenField.get(activity) as com.example.ui.popup.FullscreenAppController

        val notesItem = AppItem(
            packageName = "${MiniAppResolver.MINI_APP_PACKAGE_PREFIX}notes",
            activityName = "QUICK_NOTES",
            label = "Quick Notes",
            icon = null,
            miniAppType = MiniAppType.QUICK_NOTES
        )
        popupCtrl.showMiniApp(
            notesItem,
            com.example.model.ResolvedMiniApp(MiniAppType.QUICK_NOTES, "Quick Notes", null),
            startExpanded = false
        )

        rootContainer.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        rootContainer.layout(0, 0, 1080, 2400)

        val popupOverlay = activity.findViewById<android.view.View>(R.id.floatingPopupInclude)
        val drawerView = activity.findViewById<android.view.View>(R.id.appDrawerContainer)
        val fullscreenView = activity.findViewById<android.view.View>(R.id.fullscreenAppInclude)
        val splitView = activity.findViewById<android.view.View>(R.id.splitWorkspaceInclude)

        // Touching bare Home area outside the popup card is recognized as outside the popup
        assertFalse(popupCtrl.isPointInsideAnyWindow(4f, 4f))

        // Open App Drawer while Quick Notes is open -> Quick Notes stays open & on top of Drawer
        val openDrawerMethod = com.example.ui.launcher.MainActivity::class.java.getDeclaredMethod(
            "openAppDrawer",
            Boolean::class.javaPrimitiveType
        )
        openDrawerMethod.isAccessible = true
        openDrawerMethod.invoke(activity, false)

        assertTrue(popupCtrl.isFloatingOpen())
        assertEquals(android.view.View.VISIBLE, drawerView.visibility)
        assertEquals(android.view.View.VISIBLE, popupOverlay.visibility)
        assertTrue(popupOverlay.elevation > drawerView.elevation)
        assertTrue(rootContainer.indexOfChild(popupOverlay) > rootContainer.indexOfChild(drawerView))

        // Back closes Drawer first while Quick Notes stays open
        activity.onBackPressedDispatcher.onBackPressed()
        assertTrue(popupCtrl.isFloatingOpen())

        // Open an underlying fullscreen app (e.g. Chrome) -> Quick Notes stays open & above it
        val chromeItem = AppItem(
            packageName = AppRepository.CHROME_PACKAGE,
            activityName = "Chrome",
            label = "Chrome",
            icon = null
        )
        val launchOutcomeMethod = com.example.ui.launcher.MainActivity::class.java.getDeclaredMethod(
            "executeLaunchOutcome",
            LaunchOutcome::class.java
        )
        launchOutcomeMethod.isAccessible = true
        launchOutcomeMethod.invoke(
            activity,
            LaunchOutcome.OpenInLauncherFloating(
                item = chromeItem,
                resolved = com.example.model.ResolvedMiniApp(MiniAppType.MINI_BROWSER, "Chrome", "https://www.google.com"),
                startExpanded = true
            )
        )

        assertTrue(fullscreenCtrl.isOpen())
        assertEquals(android.view.View.VISIBLE, fullscreenView.visibility)
        assertTrue(popupCtrl.isFloatingOpen())
        assertTrue(popupOverlay.elevation > fullscreenView.elevation)
        assertTrue(rootContainer.indexOfChild(popupOverlay) > rootContainer.indexOfChild(fullscreenView))

        // Switch to Split Workspace -> Quick Notes STILL stays open & above Split Workspace
        launchOutcomeMethod.invoke(
            activity,
            LaunchOutcome.OpenInLauncherSplit(
                item = notesItem,
                resolved = com.example.model.ResolvedMiniApp(MiniAppType.MINI_BROWSER, "Mini Browser", "https://www.google.com")
            )
        )
        assertEquals(android.view.View.VISIBLE, splitView.visibility)
        assertTrue(popupCtrl.isFloatingOpen())
        assertTrue(popupOverlay.elevation > splitView.elevation)
        assertTrue(rootContainer.indexOfChild(popupOverlay) > rootContainer.indexOfChild(splitView))
    }

    @Test
    fun `control panel resize handle updates real surface bounds without scale detachment and matrix edit header stays above grid`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(com.example.ui.launcher.MainActivity::class.java)
            .setup()
            .get()

        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController

        cpCtrl.open()
        activity.findViewById<android.view.View>(R.id.btnCpEdit).performClick()
        assertTrue(cpCtrl.isEditModeActive())

        val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.cpModulesRecycler)
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2000, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 2000)

        // Check first pill live corner resize drag updates real bounds (no scaleX/scaleY distortion)
        val firstHolder = recycler.findViewHolderForAdapterPosition(0)!!
        val surfaceFrame = firstHolder.itemView.findViewById<android.view.ViewGroup>(R.id.edit_tile_root)
        val handle = firstHolder.itemView.findViewById<android.view.View>(R.id.edit_tile_resize_handle)
        assertEquals(android.view.View.VISIBLE, handle.visibility)

        val down = android.view.MotionEvent.obtain(0L, 0L, android.view.MotionEvent.ACTION_DOWN, 200f, 100f, 0)
        val move = android.view.MotionEvent.obtain(0L, 16L, android.view.MotionEvent.ACTION_MOVE, 460f, 105f, 0)
        val up = android.view.MotionEvent.obtain(0L, 32L, android.view.MotionEvent.ACTION_UP, 460f, 105f, 0)

        assertTrue(handle.dispatchTouchEvent(down))
        assertTrue(handle.dispatchTouchEvent(move))
        assertEquals(1f, surfaceFrame.scaleX)
        assertEquals(1f, surfaceFrame.scaleY)
        assertTrue(surfaceFrame.layoutParams.width > 0)

        assertTrue(handle.dispatchTouchEvent(up))
        assertEquals(android.view.ViewGroup.LayoutParams.MATCH_PARENT, surfaceFrame.layoutParams.width)
        assertEquals(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, surfaceFrame.layoutParams.height)
        down.recycle()
        move.recycle()
        up.recycle()

        // Verify QUICK_MATRIX Edit header sits strictly above moduleMatrixRecycler (no icon overlap)
        val adapter = recycler.adapter as com.example.ui.controlpanel.ControlPanelModulesAdapter
        val matrixPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.QUICK_MATRIX)
        assertTrue(matrixPos >= 0)
        recycler.scrollToPosition(matrixPos)
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(5000, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 5000)
        val matrixHolder = recycler.findViewHolderForAdapterPosition(matrixPos)!!
        val matrixHeader = matrixHolder.itemView.findViewById<android.view.View>(R.id.matrixEditHeader)
        val matrixRecycler = matrixHolder.itemView.findViewById<android.view.View>(R.id.moduleMatrixRecycler)
        assertEquals(android.view.View.VISIBLE, matrixHeader.visibility)
        assertTrue(matrixHeader.bottom <= matrixRecycler.top)
    }

    @Test
    fun `portrait landscape sliders split bar zones and in place detail popups work seamlessly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        // Configure Wi-Fi pill as expanded 4-col bar, and Brightness slider as 1-col Portrait vertical bar
        val updatedModules = prefs.controlModules.value.map { mod ->
            when (mod.type) {
                com.example.model.ControlModuleType.WIFI_PILL -> mod.copy(spanCols = 4, sizeTier = 0)
                com.example.model.ControlModuleType.BRIGHTNESS_SLIDER -> mod.copy(spanCols = 1, sizeTier = 1)
                else -> mod
            }
        }
        prefs.updateControlModules(updatedModules)

        val activity = org.robolectric.Robolectric.buildActivity(com.example.ui.launcher.MainActivity::class.java)
            .setup()
            .get()

        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController
        cpCtrl.open()

        val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.cpModulesRecycler)
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(5000, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 5000)

        val adapter = recycler.adapter as com.example.ui.controlpanel.ControlPanelModulesAdapter
        val wifiPos = adapter.getCurrentModules().indexOfFirst {
            it.type == com.example.model.ControlModuleType.WIFI_PILL
        }
        val brightPos = adapter.getCurrentModules().indexOfFirst {
            it.type == com.example.model.ControlModuleType.BRIGHTNESS_SLIDER
        }
        assertTrue(wifiPos >= 0 && brightPos >= 0)

        // Expanded horizontal Wi-Fi bar: split icon zone vs bar zone
        val wifiHolder = recycler.findViewHolderForAdapterPosition(wifiPos)!!
        val iconZone = wifiHolder.itemView.findViewById<android.view.View>(R.id.modulePillIconZone)
        val barZone = wifiHolder.itemView.findViewById<android.view.View>(R.id.modulePillBarZone)
        val divider = wifiHolder.itemView.findViewById<android.view.View>(R.id.modulePillBarDivider)
        assertEquals(android.view.View.VISIBLE, divider.visibility)

        // Left icon zone toggles in-place without opening popup
        iconZone.performClick()
        assertFalse(cpCtrl.isDetailPopupOpen())

        // Right bar zone opens Frosted Detail Popup for Wi-Fi
        barZone.performClick()
        assertTrue(cpCtrl.isDetailPopupOpen())
        assertEquals("Wi-Fi", activity.findViewById<android.widget.TextView>(R.id.cpDetailTitle).text.toString())
        cpCtrl.handleBackPressed()

        // Portrait Brightness slider switches to vertical slider view cleanly
        recycler.scrollToPosition(brightPos)
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(5000, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 5000)
        val brightHolder = recycler.findViewHolderForAdapterPosition(brightPos)!!
        val horizSlider = brightHolder.itemView.findViewById<android.view.View>(R.id.moduleHorizontalSlider)
        val vertSlider = brightHolder.itemView.findViewById<android.view.View>(R.id.moduleVerticalSlider)
        assertEquals(android.view.View.GONE, horizSlider.visibility)
        assertEquals(android.view.View.VISIBLE, vertSlider.visibility)

        // Open Sleep Timer & Battery Saver in-place popups via ControlDetailPopupController
        val detailCtrlField = com.example.ui.controlpanel.ControlPanelController::class.java.getDeclaredField("detailPopupController")
        detailCtrlField.isAccessible = true
        val detailCtrl = detailCtrlField.get(cpCtrl) as com.example.ui.controlpanel.ControlDetailPopupController

        detailCtrl.show(com.example.ui.controlpanel.ControlDetailTarget.SleepTimer)
        assertTrue(detailCtrl.isOpen())
        val extraList = activity.findViewById<android.widget.LinearLayout>(R.id.cpDetailExtraList)
        assertEquals(6, extraList.childCount) // 15s, 30s, 1m, 2m, 5m, 10m
        extraList.getChildAt(4).performClick() // Select 5 minutes
        assertEquals(300_000, prefs.screenTimeoutMs.value)

        detailCtrl.show(com.example.ui.controlpanel.ControlDetailTarget.BatterySaver)
        assertEquals(3, extraList.childCount) // Normal, Battery Saver, Super Battery Saver
        extraList.getChildAt(2).performClick()
        assertEquals(com.example.model.BatterySaverMode.SUPER_BATTERY_SAVER, prefs.batterySaverMode.value)
    }

    @Test
    fun `compact tile single tap toggles in place while 450ms hold opens frosted popup and cancels tap`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        // Ensure non-zero media volume before testing real AudioManager mute toggle on SOUND_CIRCLE pill
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val maxVol = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, (maxVol * 0.6f).toInt().coerceAtLeast(1), 0)

        // Configure Sound as 2-col compact pill
        val updated = prefs.controlModules.value.map { mod ->
            when (mod.type) {
                com.example.model.ControlModuleType.SOUND_CIRCLE -> mod.copy(spanCols = 2, sizeTier = 0)
                else -> mod
            }
        }
        prefs.updateControlModules(updated)

        val activity = org.robolectric.Robolectric.buildActivity(com.example.ui.launcher.MainActivity::class.java)
            .setup()
            .get()

        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController
        cpCtrl.open()

        val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.cpModulesRecycler)
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(5000, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 5000)

        val adapter = recycler.adapter as com.example.ui.controlpanel.ControlPanelModulesAdapter
        val soundPos = adapter.getCurrentModules().indexOfFirst {
            it.type == com.example.model.ControlModuleType.SOUND_CIRCLE
        }
        assertTrue(soundPos >= 0)
        val soundHolder = recycler.findViewHolderForAdapterPosition(soundPos)!!
        val soundCard = soundHolder.itemView.findViewById<android.view.View>(R.id.modulePillCard)

        val sysCtrl = com.example.data.SystemControlRepository(context)
        val initialMuted = sysCtrl.isMediaMuted()

        // 1. Short single tap (< 450ms) toggles real AudioManager mute in place WITHOUT opening popup
        val downTap = android.view.MotionEvent.obtain(100L, 100L, android.view.MotionEvent.ACTION_DOWN, 50f, 20f, 0)
        val upTap = android.view.MotionEvent.obtain(100L, 150L, android.view.MotionEvent.ACTION_UP, 50f, 20f, 0)
        soundCard.dispatchTouchEvent(downTap)
        soundCard.dispatchTouchEvent(upTap)
        downTap.recycle()
        upTap.recycle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertEquals(!initialMuted, sysCtrl.isMediaMuted())
        assertFalse(cpCtrl.isDetailPopupOpen())

        // Re-measure/layout after state toggle so RecyclerView rebinds cleanly
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(5000, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 5000)
        val reboundSoundCard = recycler.findViewHolderForAdapterPosition(soundPos)!!
            .itemView.findViewById<android.view.View>(R.id.modulePillCard)

        // 2. Press & hold >= 450ms opens frosted detail popup AND cancels tap toggle on release
        val stateBeforeHold = sysCtrl.isMediaMuted()
        val downHold = android.view.MotionEvent.obtain(300L, 300L, android.view.MotionEvent.ACTION_DOWN, 50f, 20f, 0)
        reboundSoundCard.dispatchTouchEvent(downHold)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(500L, java.util.concurrent.TimeUnit.MILLISECONDS)

        assertTrue(cpCtrl.isDetailPopupOpen())
        assertEquals("Sound", activity.findViewById<android.widget.TextView>(R.id.cpDetailTitle).text.toString())

        val upHold = android.view.MotionEvent.obtain(300L, 820L, android.view.MotionEvent.ACTION_UP, 50f, 20f, 0)
        reboundSoundCard.dispatchTouchEvent(upHold)
        downHold.recycle()
        upHold.recycle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        // Release must NOT toggle Sound mute state after hold triggered
        assertEquals(stateBeforeHold, sysCtrl.isMediaMuted())
    }

    @Test
    fun `expanded bar isolates left icon toggle from right bar popup using touch events`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val maxVol = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, (maxVol * 0.6f).toInt().coerceAtLeast(1), 0)

        val updated = prefs.controlModules.value.map { mod ->
            if (mod.type == com.example.model.ControlModuleType.SOUND_CIRCLE) {
                mod.copy(spanCols = 4, sizeTier = 0)
            } else {
                mod
            }
        }
        prefs.updateControlModules(updated)

        val activity = org.robolectric.Robolectric.buildActivity(com.example.ui.launcher.MainActivity::class.java)
            .setup()
            .get()

        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController
        cpCtrl.open()

        val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.cpModulesRecycler)
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(5000, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 5000)

        val adapter = recycler.adapter as com.example.ui.controlpanel.ControlPanelModulesAdapter
        val soundPos = adapter.getCurrentModules().indexOfFirst {
            it.type == com.example.model.ControlModuleType.SOUND_CIRCLE
        }
        val soundHolder = recycler.findViewHolderForAdapterPosition(soundPos)!!
        val soundCard = soundHolder.itemView.findViewById<android.view.View>(R.id.modulePillCard)
        val iconZone = soundHolder.itemView.findViewById<android.view.View>(R.id.modulePillIconZone)
        val barZone = soundHolder.itemView.findViewById<android.view.View>(R.id.modulePillBarZone)

        assertFalse(soundCard.isClickable)
        val sysCtrl = com.example.data.SystemControlRepository(context)
        val beforeToggle = sysCtrl.isMediaMuted()

        // Single tap on left icon button toggles in-place without opening popup or propagating to card
        val iconDown = android.view.MotionEvent.obtain(10L, 10L, android.view.MotionEvent.ACTION_DOWN, 20f, 20f, 0)
        val iconUp = android.view.MotionEvent.obtain(10L, 50L, android.view.MotionEvent.ACTION_UP, 20f, 20f, 0)
        assertTrue(iconZone.dispatchTouchEvent(iconDown))
        assertTrue(iconZone.dispatchTouchEvent(iconUp))
        iconDown.recycle()
        iconUp.recycle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertEquals(!beforeToggle, sysCtrl.isMediaMuted())
        assertFalse(cpCtrl.isDetailPopupOpen())

        // Single tap on right bar body opens frosted detail popup immediately
        val stateAfterToggle = sysCtrl.isMediaMuted()
        val barDown = android.view.MotionEvent.obtain(100L, 100L, android.view.MotionEvent.ACTION_DOWN, 120f, 20f, 0)
        val barUp = android.view.MotionEvent.obtain(100L, 140L, android.view.MotionEvent.ACTION_UP, 120f, 20f, 0)
        assertTrue(barZone.dispatchTouchEvent(barDown))
        assertTrue(barZone.dispatchTouchEvent(barUp))
        barDown.recycle()
        barUp.recycle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertTrue(cpCtrl.isDetailPopupOpen())
        assertEquals("Sound", activity.findViewById<android.widget.TextView>(R.id.cpDetailTitle).text.toString())
        assertEquals(stateAfterToggle, sysCtrl.isMediaMuted())
    }

    @Test
    fun `stealth control panel bar triggers only inside bar including 0 percent opacity and ignores top left outside swipes`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val controller = org.robolectric.Robolectric.buildActivity(com.example.ui.launcher.MainActivity::class.java)
            .setup()
        val activity = controller.get()

        val rootContainer = activity.findViewById<android.widget.FrameLayout>(R.id.rootContainer)
        rootContainer.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        rootContainer.layout(0, 0, 1080, 2400)
        activity.applyControlPanelBarConfig(prefs.controlPanelBarConfig.value)
        rootContainer.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        rootContainer.layout(0, 0, 1080, 2400)

        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController

        val hitZone = activity.findViewById<android.view.View>(R.id.controlPanelBarHitZone)
        val visual = activity.findViewById<android.view.View>(R.id.controlPanelBarVisual)
        assertEquals(android.view.View.VISIBLE, hitZone.visibility)

        val loc = IntArray(2)
        hitZone.getLocationOnScreen(loc)
        // Default TOP_RIGHT spans to the right of the center camera cutout
        assertTrue(loc[0] >= 540)

        // 1. Swipe down from Top-Left OUTSIDE the Control Panel Bar -> must NOT open Control Panel
        val leftDown = android.view.MotionEvent.obtain(10L, 10L, android.view.MotionEvent.ACTION_DOWN, 120f, 20f, 0)
        val leftMove = android.view.MotionEvent.obtain(10L, 30L, android.view.MotionEvent.ACTION_MOVE, 120f, 360f, 0)
        val leftUp = android.view.MotionEvent.obtain(10L, 50L, android.view.MotionEvent.ACTION_UP, 120f, 360f, 0)
        activity.dispatchTouchEvent(leftDown)
        activity.dispatchTouchEvent(leftMove)
        activity.dispatchTouchEvent(leftUp)
        leftDown.recycle()
        leftMove.recycle()
        leftUp.recycle()
        assertFalse(cpCtrl.isPanelOpen())

        // 2. Swipe down starting INSIDE Top-Right Control Panel Bar -> opens Control Panel
        val barCenterX = loc[0] + hitZone.width / 2f
        val barCenterY = loc[1] + hitZone.height / 2f
        val rightDown = android.view.MotionEvent.obtain(100L, 100L, android.view.MotionEvent.ACTION_DOWN, barCenterX, barCenterY, 0)
        val rightMove = android.view.MotionEvent.obtain(100L, 120L, android.view.MotionEvent.ACTION_MOVE, barCenterX, barCenterY + 260f, 0)
        val rightUp = android.view.MotionEvent.obtain(100L, 140L, android.view.MotionEvent.ACTION_UP, barCenterX, barCenterY + 260f, 0)
        activity.dispatchTouchEvent(rightDown)
        activity.dispatchTouchEvent(rightMove)
        activity.dispatchTouchEvent(rightUp)
        rightDown.recycle()
        rightMove.recycle()
        rightUp.recycle()
        assertTrue(cpCtrl.isPanelOpen())

        // 3. Close Control Panel, set 0% opacity -> visual is invisible (alpha = 0f), hit zone stays active
        cpCtrl.close()
        prefs.updateControlPanelBarConfig { it.copy(opacityPercent = 0) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        rootContainer.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        rootContainer.layout(0, 0, 1080, 2400)
        activity.applyControlPanelBarConfig(prefs.controlPanelBarConfig.value)
        rootContainer.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        rootContainer.layout(0, 0, 1080, 2400)

        assertEquals(0f, visual.alpha, 0.001f)
        assertEquals(android.view.View.VISIBLE, hitZone.visibility)

        val stealthLoc = IntArray(2)
        hitZone.getLocationOnScreen(stealthLoc)
        val stealthX = stealthLoc[0] + hitZone.width / 2f
        val stealthY = stealthLoc[1] + hitZone.height / 2f

        val stealthDown = android.view.MotionEvent.obtain(200L, 200L, android.view.MotionEvent.ACTION_DOWN, stealthX, stealthY, 0)
        val stealthMove = android.view.MotionEvent.obtain(200L, 220L, android.view.MotionEvent.ACTION_MOVE, stealthX, stealthY + 260f, 0)
        val stealthUp = android.view.MotionEvent.obtain(200L, 240L, android.view.MotionEvent.ACTION_UP, stealthX, stealthY + 260f, 0)
        activity.dispatchTouchEvent(stealthDown)
        activity.dispatchTouchEvent(stealthMove)
        activity.dispatchTouchEvent(stealthUp)
        stealthDown.recycle()
        stealthMove.recycle()
        stealthUp.recycle()
        assertTrue(cpCtrl.isPanelOpen())
    }

    @Test
    fun `launcher settings control panel bar section updates placement size opacity and shows guide only during slider drag`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        // Verify rowControlPanelBar is present in LauncherSettingsActivity and routes to SECTION_CONTROL_PANEL_BAR
        val settingsActivity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsActivity::class.java
        ).setup().get()
        val rowBar = settingsActivity.findViewById<android.view.View>(R.id.rowControlPanelBar)
        assertEquals(android.view.View.VISIBLE, rowBar.visibility)
        rowBar.performClick()
        val startedIntent = org.robolectric.Shadows.shadowOf(settingsActivity).nextStartedActivity
        assertEquals(
            com.example.ui.settings.LauncherSettingsDetailActivity.SECTION_CONTROL_PANEL_BAR,
            startedIntent.getStringExtra(com.example.ui.settings.LauncherSettingsDetailActivity.EXTRA_SECTION)
        )

        // Open detail activity directly for SECTION_CONTROL_PANEL_BAR
        val detailActivity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsDetailActivity::class.java,
            startedIntent
        ).setup().get()

        assertEquals(
            android.view.View.VISIBLE,
            detailActivity.findViewById<android.view.View>(R.id.detailControlPanelBarSection).visibility
        )

        val guideOutline = detailActivity.findViewById<android.view.View>(R.id.cpBarPreviewGuideOutline)
        val previewVisual = detailActivity.findViewById<android.view.View>(R.id.cpBarPreviewVisual)
        assertEquals(android.view.View.GONE, guideOutline.visibility)

        // Switch placement to Top-Left
        detailActivity.findViewById<android.view.View>(R.id.chipCpBarPlaceTopLeft).performClick()
        assertEquals(
            com.example.model.ControlPanelBarPlacement.TOP_LEFT,
            prefs.controlPanelBarConfig.value.placement
        )

        // Slider drag shows temporary guide outline ONLY while tracking touch
        val opacitySlider = detailActivity.findViewById<com.example.ui.glass.LiquidGlassRulerSlider>(R.id.sliderCpBarOpacity)
        opacitySlider.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(600, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(100, android.view.View.MeasureSpec.EXACTLY)
        )
        opacitySlider.layout(0, 0, 600, 100)

        val dragDown = android.view.MotionEvent.obtain(10L, 10L, android.view.MotionEvent.ACTION_DOWN, 200f, 50f, 0)
        val dragMove = android.view.MotionEvent.obtain(10L, 30L, android.view.MotionEvent.ACTION_MOVE, 60f, 50f, 0)
        val dragUp = android.view.MotionEvent.obtain(10L, 50L, android.view.MotionEvent.ACTION_UP, 60f, 50f, 0)
        opacitySlider.dispatchTouchEvent(dragDown)
        opacitySlider.dispatchTouchEvent(dragMove)
        assertEquals(android.view.View.VISIBLE, guideOutline.visibility)
        opacitySlider.dispatchTouchEvent(dragUp)
        assertEquals(android.view.View.GONE, guideOutline.visibility)
        dragDown.recycle()
        dragMove.recycle()
        dragUp.recycle()

        // Updating opacity to 0 makes preview visual completely transparent
        prefs.updateControlPanelBarConfig { it.copy(opacityPercent = 0) }
        val refreshMethod = com.example.ui.settings.LauncherSettingsDetailActivity::class.java.getDeclaredMethod(
            "refreshCpBarControlsState",
            com.example.model.ControlPanelBarConfig::class.java
        )
        refreshMethod.isAccessible = true
        refreshMethod.invoke(detailActivity, prefs.controlPanelBarConfig.value)
        assertEquals(0f, previewVisual.alpha, 0.001f)
    }

    @Test
    fun `recents config defaults to stack layout and persists layout mode memory status and blur packages`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val initial = prefs.recentsConfig.value
        assertEquals(com.example.model.RecentsLayoutMode.STACK, initial.layoutMode)
        assertTrue(initial.showMemoryStatus)
        assertFalse(initial.blurAppPreviews)
        assertTrue(initial.blurredPackages.isEmpty())

        prefs.updateRecentsConfig {
            it.copy(
                layoutMode = com.example.model.RecentsLayoutMode.HORIZONTALLY,
                showMemoryStatus = false,
                blurAppPreviews = true
            )
        }
        prefs.toggleBlurredRecentPackage("com.android.chrome", blurred = true)

        val updated = prefs.recentsConfig.value
        assertEquals(com.example.model.RecentsLayoutMode.HORIZONTALLY, updated.layoutMode)
        assertFalse(updated.showMemoryStatus)
        assertTrue(updated.blurAppPreviews)
        assertTrue("com.android.chrome" in updated.blurredPackages)

        // Recording recent apps deduplicates & keeps most-recent first
        val chromeItem = AppItem(
            packageName = "com.android.chrome",
            activityName = "Main",
            label = "Chrome",
            icon = null
        )
        val notesItem = AppItem(
            packageName = "com.glasshome.miniapp.quick_notes",
            activityName = "NOTES",
            label = "Quick Notes",
            icon = null,
            miniAppType = MiniAppType.QUICK_NOTES
        )
        prefs.recordRecentApp(chromeItem, launchModeTag = com.example.model.RecentAppEntry.MODE_FULLSCREEN)
        prefs.recordRecentApp(notesItem, launchModeTag = com.example.model.RecentAppEntry.MODE_POPUP)
        prefs.recordRecentApp(chromeItem, launchModeTag = com.example.model.RecentAppEntry.MODE_FULLSCREEN)
        assertEquals(2, prefs.recentApps.value.size)
        assertEquals("com.android.chrome", prefs.recentApps.value.first().packageName)

        prefs.removeRecentApp("com.android.chrome")
        assertEquals(1, prefs.recentApps.value.size)
        assertEquals("com.glasshome.miniapp.quick_notes", prefs.recentApps.value.first().packageName)

        prefs.clearRecentApps()
        assertTrue(prefs.recentApps.value.isEmpty())

        prefs.resetAllToDefaults()
        assertEquals(com.example.model.RecentsLayoutMode.STACK, prefs.recentsConfig.value.layoutMode)
        assertTrue(prefs.recentsConfig.value.showMemoryStatus)
        assertFalse(prefs.recentsConfig.value.blurAppPreviews)
    }

    @Test
    fun `launcher settings recent apps row navigates to arrange items in recents detail screen`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val settingsActivity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsActivity::class.java
        ).setup().get()

        val rowRecentApps = settingsActivity.findViewById<android.view.View>(R.id.rowRecentApps)
        assertEquals(android.view.View.VISIBLE, rowRecentApps.visibility)
        rowRecentApps.performClick()

        val startedIntent = org.robolectric.Shadows.shadowOf(settingsActivity).nextStartedActivity
        assertEquals(
            com.example.ui.recents.RecentsSettingsActivity::class.java.name,
            startedIntent.component?.className
        )

        val recentsSettings = org.robolectric.Robolectric.buildActivity(
            com.example.ui.recents.RecentsSettingsActivity::class.java,
            startedIntent
        ).setup().get()

        assertEquals(
            android.view.View.VISIBLE,
            recentsSettings.findViewById<android.view.View>(R.id.cardStyleSection).visibility
        )

        // Default is Stack
        assertEquals(com.example.model.RecentsLayoutMode.STACK, prefs.recentsConfig.value.layoutMode)

        // Switch to Standard (Horizontally) & Slide & back to Stack
        recentsSettings.findViewById<android.view.View>(R.id.cardStyleStandard).performClick()
        assertEquals(com.example.model.RecentsLayoutMode.HORIZONTALLY, prefs.recentsConfig.value.layoutMode)

        recentsSettings.findViewById<android.view.View>(R.id.cardStyleSlide).performClick()
        assertEquals(com.example.model.RecentsLayoutMode.SLIDE, prefs.recentsConfig.value.layoutMode)

        // Toggle Show memory status & All Blur Cards privacy mode
        val switchMem = recentsSettings.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.switchShowMemory
        )
        switchMem.isChecked = false
        recentsSettings.findViewById<com.google.android.material.chip.Chip>(R.id.chipPrivacyAllBlur).isChecked = true
        assertFalse(prefs.recentsConfig.value.showMemoryStatus)
        assertTrue(prefs.recentsConfig.value.blurAppPreviews)
    }

    @Test
    fun `recents overlay displays recorded apps across layout modes with blur memory and clear all`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val notesItem = AppItem(
            packageName = "${MiniAppResolver.MINI_APP_PACKAGE_PREFIX}quick_notes",
            activityName = "QUICK_NOTES",
            label = "Quick Notes",
            icon = null,
            miniAppType = MiniAppType.QUICK_NOTES
        )
        val chromeItem = AppItem(
            packageName = AppRepository.CHROME_PACKAGE,
            activityName = "Main",
            label = "Chrome",
            icon = null,
            miniAppType = MiniAppType.MINI_BROWSER,
            initialUrl = "https://www.google.com"
        )
        prefs.recordRecentApp(notesItem, launchModeTag = com.example.model.RecentAppEntry.MODE_POPUP, previewSubtitle = "Sprint Notes")
        prefs.recordRecentApp(chromeItem, launchModeTag = com.example.model.RecentAppEntry.MODE_FULLSCREEN, previewSubtitle = "https://www.google.com")
        val sampleThumb = android.graphics.Bitmap.createBitmap(160, 260, android.graphics.Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.rgb(46, 134, 222))
        }
        com.example.ui.recents.RecentsSnapshotStore.putThumbnail(
            context,
            notesItem.packageName,
            sampleThumb,
            maxRealThumbnails = 3
        )
        sampleThumb.recycle()

        val controller = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup()
        val activity = controller.get()

        val recentsPill = activity.findViewById<android.view.View>(R.id.btnOpenRecentsPill)
        val recentsOverlay = activity.findViewById<android.view.View>(R.id.recentsInclude)
        val memoryText = activity.findViewById<android.widget.TextView>(R.id.recentMemoryStatusText)
        val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recentsRecyclerView)
        val clearAllBtn = activity.findViewById<android.view.View>(R.id.btnRecentsClearAll)

        recentsPill.performClick()
        assertEquals(android.view.View.VISIBLE, recentsOverlay.visibility)
        assertEquals(android.view.View.VISIBLE, memoryText.visibility)
        assertTrue(memoryText.text.toString().contains("free of"))
        assertEquals(2, recycler.adapter?.itemCount)

        // Stack mode uses horizontal LinearLayoutManager
        assertTrue(recycler.layoutManager is androidx.recyclerview.widget.LinearLayoutManager)
        assertFalse(recycler.layoutManager is androidx.recyclerview.widget.GridLayoutManager)

        // Toggle privacy blur per-app for Chrome & re-layout RecyclerView
        prefs.toggleBlurredRecentPackage(AppRepository.CHROME_PACKAGE, blurred = true)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(1600, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 1600)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(1600, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 1600)
        val chromeCardHolder = recycler.findViewHolderForAdapterPosition(0)!!
        val notesCardHolder = recycler.findViewHolderForAdapterPosition(1)!!
        assertEquals(
            android.view.View.VISIBLE,
            chromeCardHolder.itemView.findViewById<android.view.View>(R.id.recentCardBlurOverlay).visibility
        )
        assertEquals(
            android.view.View.GONE,
            notesCardHolder.itemView.findViewById<android.view.View>(R.id.recentCardBlurOverlay).visibility
        )

        // Switch to Vertically -> uses 2-column GridLayoutManager
        prefs.updateRecentsConfig {
            it.copy(
                layoutMode = com.example.model.RecentsLayoutMode.VERTICALLY,
                showMemoryStatus = false
            )
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(recycler.layoutManager is androidx.recyclerview.widget.GridLayoutManager)
        assertEquals(2, (recycler.layoutManager as androidx.recyclerview.widget.GridLayoutManager).spanCount)
        assertEquals(android.view.View.GONE, memoryText.visibility)

        // Tap Clear All (X) -> empties recent apps, wipes disk cache, and closes Recents cleanly
        clearAllBtn.performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))
        assertTrue(prefs.recentApps.value.isEmpty())
        assertEquals(0, com.example.ui.recents.RecentsSnapshotStore.getCachedFileCount(context))

        val recentsField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("recentsController")
        recentsField.isAccessible = true
        val recentsCtrl = recentsField.get(activity) as com.example.ui.recents.RecentsController
        assertFalse(recentsCtrl.isOpen())
    }

    @Test
    fun `alpine sun wallpaper preset renders 3 layers cleanly and fingerprint config persists and resets`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val layers = com.example.ui.glass.WallpaperRenderer.generateLayeredPreset(
            com.example.model.WallpaperPreset.ALPINE_SUN,
            240,
            480
        )
        assertEquals(240, layers.farLayer.width)
        assertEquals(480, layers.midLayer.height)
        assertEquals(480, layers.foreLayer.height)
        assertEquals(0, Color.alpha(layers.foreLayer.getPixel(120, 20))) // misty sky clear behind clock
        val composite = com.example.ui.glass.WallpaperRenderer.generatePresetBitmap(
            com.example.model.WallpaperPreset.ALPINE_SUN,
            240,
            480
        )
        assertEquals(240, composite.width)
        assertEquals(480, composite.height)

        val initialFp = prefs.fingerprintLockConfig.value
        assertTrue(initialFp.enabled)
        assertFalse(initialFp.lockOnLaunch)
        assertEquals(com.example.model.FingerprintAnimationPreset.NEON_PULSE_GLOW, initialFp.preset)
        assertEquals("Sapporo", initialFp.weatherCity)

        prefs.updateFingerprintLockConfig {
            it.copy(
                enabled = false,
                lockOnLaunch = true,
                preset = com.example.model.FingerprintAnimationPreset.STARLIGHT_PARTICLE_BURST,
                weatherCity = "Zurich",
                weatherTempC = -2
            )
        }
        val updated = prefs.fingerprintLockConfig.value
        assertFalse(updated.enabled)
        assertTrue(updated.lockOnLaunch)
        assertEquals(com.example.model.FingerprintAnimationPreset.STARLIGHT_PARTICLE_BURST, updated.preset)
        assertEquals("Zurich", updated.weatherCity)
        assertEquals(-2, updated.weatherTempC)

        prefs.resetAllToDefaults()
        val resetFp = prefs.fingerprintLockConfig.value
        assertTrue(resetFp.enabled)
        assertFalse(resetFp.lockOnLaunch)
        assertEquals(com.example.model.FingerprintAnimationPreset.NEON_PULSE_GLOW, resetFp.preset)
        assertEquals("Sapporo", resetFp.weatherCity)
    }

    @Test
    fun `virtual fingerprint view supports all three presets hold unlock progression and early release cancellation`() {
        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val fpView = activity.findViewById<com.example.ui.fingerprint.VirtualFingerprintView>(
            R.id.lockFingerprintScanner
        )
        var unlockCount = 0
        fpView.setOnUnlockCompleteListener { unlockCount++ }

        val canvasBitmap = android.graphics.Bitmap.createBitmap(260, 260, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(canvasBitmap)
        fpView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(260, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(260, android.view.View.MeasureSpec.EXACTLY)
        )
        fpView.layout(0, 0, 260, 260)

        // Render every preset without errors
        com.example.model.FingerprintAnimationPreset.entries.forEach { preset ->
            fpView.setPreset(preset)
            assertEquals(preset, fpView.getPreset())
            fpView.draw(canvas)
        }

        // Early release (< 420ms hold) must NOT unlock
        val downEarly = android.view.MotionEvent.obtain(10L, 10L, android.view.MotionEvent.ACTION_DOWN, 130f, 130f, 0)
        assertTrue(fpView.dispatchTouchEvent(downEarly))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(90))
        fpView.stepClockNow()
        fpView.draw(canvas)
        val upEarly = android.view.MotionEvent.obtain(10L, 110L, android.view.MotionEvent.ACTION_UP, 130f, 130f, 0)
        fpView.dispatchTouchEvent(upEarly)
        downEarly.recycle()
        upEarly.recycle()

        assertFalse(fpView.isScanCompleted())
        assertEquals(0, unlockCount)

        // Reset and hold >= 420ms -> completes unlock and invokes callback
        fpView.resetState()
        val downFull = android.view.MotionEvent.obtain(200L, 200L, android.view.MotionEvent.ACTION_DOWN, 130f, 130f, 0)
        assertTrue(fpView.dispatchTouchEvent(downFull))
        repeat(6) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(90))
            fpView.stepClockNow()
            fpView.draw(canvas)
        }
        val upFull = android.view.MotionEvent.obtain(200L, 760L, android.view.MotionEvent.ACTION_UP, 130f, 130f, 0)
        fpView.dispatchTouchEvent(upFull)
        downFull.recycle()
        upFull.recycle()

        assertTrue(fpView.isScanCompleted())
        assertEquals(1f, fpView.getScanProgress(), 0.001f)
        assertEquals(1, unlockCount)
    }

    @Test
    fun `depth lock screen enforces strict z ordering flashlight torch fallback unlock and absorbs back press`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val lockBtn = activity.findViewById<android.view.View>(R.id.btnHomeLockPill)
        val lockRoot = activity.findViewById<android.view.View>(R.id.lockScreenInclude)
        assertEquals(android.view.View.GONE, lockRoot.visibility)

        // Tap Home Lock pill -> opens Depth Lock Screen cleanly on top
        lockBtn.performClick()
        assertEquals(android.view.View.VISIBLE, lockRoot.visibility)

        // Verify strict 3-layer Z-ordering: back < clock < fore < interactive foreground UI
        val backLayer = activity.findViewById<android.view.View>(R.id.lockWallpaperBackContainer)
        val clockLayer = activity.findViewById<android.view.View>(R.id.lockClockContainer)
        val foreLayer = activity.findViewById<android.view.View>(R.id.lockWallpaperForeContainer)
        val uiLayer = activity.findViewById<android.view.View>(R.id.lockForegroundUi)
        assertTrue(backLayer.elevation < clockLayer.elevation)
        assertTrue(clockLayer.elevation < foreLayer.elevation)
        assertTrue(foreLayer.elevation < uiLayer.elevation)

        // Glassmorphic depth clock renders without errors
        val clockView = activity.findViewById<com.example.ui.lockscreen.GlassmorphicDepthClockView>(
            R.id.lockDepthClockView
        )
        clockView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(300, android.view.View.MeasureSpec.EXACTLY)
        )
        clockView.layout(0, 0, 800, 300)
        clockView.draw(
            android.graphics.Canvas(
                android.graphics.Bitmap.createBitmap(800, 300, android.graphics.Bitmap.Config.ARGB_8888)
            )
        )

        // Back button must be absorbed while Lock Screen is active
        activity.onBackPressedDispatcher.onBackPressed()
        assertEquals(android.view.View.VISIBLE, lockRoot.visibility)

        // Lock Screen Flashlight quick action works without crashing
        activity.findViewById<android.view.View>(R.id.btnLockFlashlight).performClick()

        // Disabling fingerprint swaps scanner for clean fallback unlock button, which unlocks back to Home
        val fpContainer = activity.findViewById<android.view.View>(R.id.lockFingerprintContainer)
        val fallbackBtn = activity.findViewById<android.view.View>(R.id.btnLockFallbackUnlock)
        assertEquals(android.view.View.VISIBLE, fpContainer.visibility)
        assertEquals(android.view.View.GONE, fallbackBtn.visibility)

        prefs.updateFingerprintLockConfig { it.copy(enabled = false) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(android.view.View.GONE, fpContainer.visibility)
        assertEquals(android.view.View.VISIBLE, fallbackBtn.visibility)

        fallbackBtn.performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))
        assertEquals(android.view.View.GONE, lockRoot.visibility)
    }

    @Test
    fun `home screen displays frosted weather and analog clock widgets plus translucent search and lock pills`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val weatherWidget = activity.findViewById<com.example.ui.home.FrostedWeatherWidgetView>(
            R.id.frostedWeatherWidget
        )
        val clockWidget = activity.findViewById<com.example.ui.home.FrostedAnalogClockView>(
            R.id.frostedAnalogClockWidget
        )
        val searchPill = activity.findViewById<android.view.View>(R.id.btnHomeSearchPill)
        val lockPill = activity.findViewById<android.view.View>(R.id.btnHomeLockPill)
        val drawerView = activity.findViewById<android.view.View>(R.id.appDrawerContainer)

        assertEquals(android.view.View.VISIBLE, weatherWidget.visibility)
        assertEquals(android.view.View.VISIBLE, clockWidget.visibility)
        assertEquals(android.view.View.VISIBLE, searchPill.visibility)
        assertEquals(android.view.View.VISIBLE, lockPill.visibility)

        // Draw both frosted widgets to ensure canvas shaders/hands work cleanly
        val widgetBmp = android.graphics.Bitmap.createBitmap(420, 420, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(widgetBmp)
        weatherWidget.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(420, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(420, android.view.View.MeasureSpec.EXACTLY)
        )
        weatherWidget.layout(0, 0, 420, 420)
        weatherWidget.draw(canvas)

        clockWidget.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(420, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(420, android.view.View.MeasureSpec.EXACTLY)
        )
        clockWidget.layout(0, 0, 420, 420)
        clockWidget.draw(canvas)

        // Tapping Home Search Pill opens App Drawer
        searchPill.performClick()
        assertEquals(android.view.View.VISIBLE, drawerView.visibility)
    }

    @Test
    fun `launcher settings fingerprint row routes to detail section and syncs preset switch and live preview`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val settingsActivity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsActivity::class.java
        ).setup().get()

        val rowFingerprint = settingsActivity.findViewById<android.view.View>(R.id.rowFingerprintAnimation)
        assertEquals(android.view.View.VISIBLE, rowFingerprint.visibility)
        rowFingerprint.performClick()

        val startedIntent = org.robolectric.Shadows.shadowOf(settingsActivity).nextStartedActivity
        assertEquals(
            com.example.ui.settings.LauncherSettingsDetailActivity.SECTION_FINGERPRINT,
            startedIntent.getStringExtra(com.example.ui.settings.LauncherSettingsDetailActivity.EXTRA_SECTION)
        )

        val detailActivity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsDetailActivity::class.java,
            startedIntent
        ).setup().get()

        assertEquals(
            android.view.View.VISIBLE,
            detailActivity.findViewById<android.view.View>(R.id.detailFingerprintSection).visibility
        )

        val previewPad = detailActivity.findViewById<com.example.ui.fingerprint.VirtualFingerprintView>(
            R.id.settingsFingerprintPreview
        )
        assertEquals(
            com.example.model.FingerprintAnimationPreset.NEON_PULSE_GLOW,
            previewPad.getPreset()
        )

        // Select Liquid Ripple preset
        detailActivity.findViewById<android.view.View>(R.id.cardPresetLiquidRipple).performClick()
        assertEquals(
            com.example.model.FingerprintAnimationPreset.LIQUID_RIPPLE_WAVE,
            prefs.fingerprintLockConfig.value.preset
        )
        assertEquals(
            com.example.model.FingerprintAnimationPreset.LIQUID_RIPPLE_WAVE,
            previewPad.getPreset()
        )

        // Select Starlight Particle Burst preset
        detailActivity.findViewById<android.view.View>(R.id.cardPresetStarlightBurst).performClick()
        assertEquals(
            com.example.model.FingerprintAnimationPreset.STARLIGHT_PARTICLE_BURST,
            prefs.fingerprintLockConfig.value.preset
        )
        assertEquals(
            com.example.model.FingerprintAnimationPreset.STARLIGHT_PARTICLE_BURST,
            previewPad.getPreset()
        )

        // Toggle Enable In-Display Fingerprint & Lock on Launch switches
        val switchEnabled = detailActivity.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.switchFingerprintEnabled
        )
        val switchOnLaunch = detailActivity.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.switchLockOnLaunch
        )
        switchEnabled.isChecked = false
        switchOnLaunch.isChecked = true
        assertFalse(prefs.fingerprintLockConfig.value.enabled)
        assertTrue(prefs.fingerprintLockConfig.value.lockOnLaunch)

        // Tap Preview Depth Lock Screen button -> launches MainActivity with EXTRA_SHOW_LOCK_SCREEN = true
        detailActivity.findViewById<android.view.View>(R.id.btnPreviewLockScreen).performClick()
        val previewIntent = org.robolectric.Shadows.shadowOf(detailActivity).nextStartedActivity
        assertTrue(previewIntent.getBooleanExtra(com.example.ui.launcher.MainActivity.EXTRA_SHOW_LOCK_SCREEN, false))
    }

    @Test
    fun `control panel bar triggers on direct tap and swipe across placements and obeys lock screen config`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val rootContainer = activity.findViewById<android.widget.FrameLayout>(R.id.rootContainer)
        fun relayout() {
            rootContainer.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            rootContainer.layout(0, 0, 1080, 2400)
            activity.applyControlPanelBarConfig(prefs.controlPanelBarConfig.value)
            rootContainer.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            rootContainer.layout(0, 0, 1080, 2400)
        }
        relayout()

        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController
        val lockCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("lockScreenController")
        lockCtrlField.isAccessible = true
        val lockCtrl = lockCtrlField.get(activity) as com.example.ui.lockscreen.LockScreenController
        val hitZone = activity.findViewById<android.view.View>(R.id.controlPanelBarHitZone)

        // Verify system gesture exclusion rect is registered when visible
        assertFalse(androidx.core.view.ViewCompat.getSystemGestureExclusionRects(hitZone).isEmpty())

        // 1. Direct TAP inside TOP_RIGHT bar (100% opacity) -> single tap is strictly a NO-OP; swipe down opens Control Panel
        prefs.updateControlPanelBarConfig {
            it.copy(
                placement = com.example.model.ControlPanelBarPlacement.TOP_RIGHT,
                opacityPercent = 100
            )
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        relayout()
        val loc = IntArray(2)
        hitZone.getLocationOnScreen(loc)
        val cx = loc[0] + hitZone.width / 2f
        val cy = loc[1] + hitZone.height / 2f
        val tapDown = android.view.MotionEvent.obtain(10L, 10L, android.view.MotionEvent.ACTION_DOWN, cx, cy, 0)
        val tapUp = android.view.MotionEvent.obtain(10L, 60L, android.view.MotionEvent.ACTION_UP, cx, cy, 0)
        assertTrue(activity.dispatchTouchEvent(tapDown))
        assertTrue(activity.dispatchTouchEvent(tapUp))
        tapDown.recycle()
        tapUp.recycle()
        assertFalse(cpCtrl.isPanelOpen())

        val swipeDown = android.view.MotionEvent.obtain(70L, 70L, android.view.MotionEvent.ACTION_DOWN, cx, cy, 0)
        val swipeMove = android.view.MotionEvent.obtain(70L, 100L, android.view.MotionEvent.ACTION_MOVE, cx, cy + 260f, 0)
        val swipeUp = android.view.MotionEvent.obtain(70L, 130L, android.view.MotionEvent.ACTION_UP, cx, cy + 260f, 0)
        activity.dispatchTouchEvent(swipeDown)
        activity.dispatchTouchEvent(swipeMove)
        activity.dispatchTouchEvent(swipeUp)
        swipeDown.recycle()
        swipeMove.recycle()
        swipeUp.recycle()
        assertTrue(cpCtrl.isPanelOpen())
        cpCtrl.close()

        // 2. BOTTOM_HOME swipe-up opens Control Panel
        prefs.updateControlPanelBarConfig {
            it.copy(placement = com.example.model.ControlPanelBarPlacement.BOTTOM_HOME)
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        relayout()
        hitZone.getLocationOnScreen(loc)
        val bx = loc[0] + hitZone.width / 2f
        val by = loc[1] + hitZone.height / 2f
        val botDown = android.view.MotionEvent.obtain(100L, 100L, android.view.MotionEvent.ACTION_DOWN, bx, by, 0)
        val botMove = android.view.MotionEvent.obtain(100L, 130L, android.view.MotionEvent.ACTION_MOVE, bx, by - 160f, 0)
        val botUp = android.view.MotionEvent.obtain(100L, 160L, android.view.MotionEvent.ACTION_UP, bx, by - 160f, 0)
        activity.dispatchTouchEvent(botDown)
        activity.dispatchTouchEvent(botMove)
        activity.dispatchTouchEvent(botUp)
        botDown.recycle()
        botMove.recycle()
        botUp.recycle()
        assertTrue(cpCtrl.isPanelOpen())
        cpCtrl.close()

        // 3. Lock Screen Bar Behavior: enabled by default -> swipe-down triggers over Lock Screen (single tap remains no-op)
        prefs.updateControlPanelBarConfig {
            it.copy(
                placement = com.example.model.ControlPanelBarPlacement.TOP_LEFT,
                openControlCenterOnLockScreen = true,
                showNotificationsOnLockScreen = false,
                notificationStyle = com.example.model.NotificationDisplayStyle.COMPACT_PILL
            )
        }
        lockCtrl.showLockScreen(animated = false)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        relayout()

        val lockNotifCard = activity.findViewById<android.view.View>(R.id.lockNotificationCard)
        assertEquals(android.view.View.GONE, lockNotifCard.visibility)
        assertEquals(android.view.View.VISIBLE, hitZone.visibility)

        hitZone.getLocationOnScreen(loc)
        val lx = loc[0] + hitZone.width / 2f
        val ly = loc[1] + hitZone.height / 2f
        val lockTapDown = android.view.MotionEvent.obtain(180L, 180L, android.view.MotionEvent.ACTION_DOWN, lx, ly, 0)
        val lockTapUp = android.view.MotionEvent.obtain(180L, 210L, android.view.MotionEvent.ACTION_UP, lx, ly, 0)
        activity.dispatchTouchEvent(lockTapDown)
        activity.dispatchTouchEvent(lockTapUp)
        lockTapDown.recycle()
        lockTapUp.recycle()
        assertFalse(cpCtrl.isPanelOpen())

        val lockBarDown = android.view.MotionEvent.obtain(220L, 220L, android.view.MotionEvent.ACTION_DOWN, lx, ly, 0)
        val lockBarMove = android.view.MotionEvent.obtain(220L, 250L, android.view.MotionEvent.ACTION_MOVE, lx, ly + 260f, 0)
        val lockBarUp = android.view.MotionEvent.obtain(220L, 280L, android.view.MotionEvent.ACTION_UP, lx, ly + 260f, 0)
        activity.dispatchTouchEvent(lockBarDown)
        activity.dispatchTouchEvent(lockBarMove)
        activity.dispatchTouchEvent(lockBarUp)
        lockBarDown.recycle()
        lockBarMove.recycle()
        lockBarUp.recycle()
        assertTrue(cpCtrl.isPanelOpen())
        cpCtrl.close()

        // 4. Turning openControlCenterOnLockScreen OFF hides bar while locked
        prefs.updateControlPanelBarConfig {
            it.copy(openControlCenterOnLockScreen = false, showNotificationsOnLockScreen = true)
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        relayout()
        assertEquals(android.view.View.GONE, hitZone.visibility)
        assertEquals(android.view.View.VISIBLE, lockNotifCard.visibility)
    }

    @Test
    fun `launcher settings control panel bar toggles lock screen status bar and notification style`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val intent = android.content.Intent(
            context,
            com.example.ui.settings.LauncherSettingsDetailActivity::class.java
        ).putExtra(
            com.example.ui.settings.LauncherSettingsDetailActivity.EXTRA_SECTION,
            com.example.ui.settings.LauncherSettingsDetailActivity.SECTION_CONTROL_PANEL_BAR
        )
        val detailActivity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsDetailActivity::class.java,
            intent
        ).setup().get()

        val swLockCp = detailActivity.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.switchCpBarOnLockScreen
        )
        val swStatusBar = detailActivity.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.switchShowStatusBar
        )
        val swLockNotifs = detailActivity.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.switchLockScreenNotifications
        )
        val chipCompact = detailActivity.findViewById<com.google.android.material.chip.Chip>(
            R.id.chipNotifStyleCompact
        )

        swLockCp.isChecked = false
        swStatusBar.isChecked = false
        swLockNotifs.isChecked = false
        chipCompact.performClick()

        val cfg = prefs.controlPanelBarConfig.value
        assertFalse(cfg.openControlCenterOnLockScreen)
        assertFalse(cfg.showStatusBar)
        assertFalse(cfg.showNotificationsOnLockScreen)
        assertEquals(com.example.model.NotificationDisplayStyle.COMPACT_PILL, cfg.notificationStyle)
    }

    @Test
    fun `control panel edit mode supports remove badge restore overlay media 4x1 inline mode and live glass tuning`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController

        cpCtrl.open(initialPage = 0)
        cpCtrl.enterEditMode()

        // Measure & lay out RecyclerView so view holders bind
        val cpRecycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.cpModulesRecycler)
        cpRecycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1000, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(1800, android.view.View.MeasureSpec.EXACTLY)
        )
        cpRecycler.layout(0, 0, 1000, 1800)

        val cpAdapter = cpRecycler.adapter as com.example.ui.controlpanel.ControlPanelModulesAdapter
        val firstHolder = cpRecycler.findViewHolderForAdapterPosition(0)!!
        val removeBtn = firstHolder.itemView.findViewById<android.view.View>(R.id.edit_tile_remove_badge)
        assertEquals(android.view.View.VISIBLE, removeBtn.visibility)

        val beforeCount = prefs.controlModules.value.count { it.enabled }
        removeBtn.performClick()
        val afterRemoveCount = prefs.controlModules.value.count { it.enabled }
        assertEquals(beforeCount - 1, afterRemoveCount)

        // "+ Add a control" overlay opens 2-column grid and restores the disabled module cleanly
        activity.findViewById<android.view.View>(R.id.btnCpAddControl).performClick()
        val addOverlay = activity.findViewById<android.view.View>(R.id.cpAddControlOverlay)
        val addList = activity.findViewById<android.widget.LinearLayout>(R.id.cpAddControlList)
        assertEquals(android.view.View.VISIBLE, addOverlay.visibility)
        assertTrue(addList.childCount >= 1)
        val firstRow = addList.getChildAt(0) as android.view.ViewGroup
        assertEquals(2, firstRow.childCount)
        firstRow.getChildAt(0).performClick()
        assertEquals(beforeCount, prefs.controlModules.value.count { it.enabled })

        // Resize Media Player to 4x1 compact inline pill & confirm inline container activates
        val resizeMethod = com.example.ui.controlpanel.ControlPanelController::class.java.getDeclaredMethod(
            "resizeModule",
            com.example.model.ControlModuleType::class.java,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType
        )
        resizeMethod.isAccessible = true
        resizeMethod.invoke(cpCtrl, com.example.model.ControlModuleType.MEDIA_PLAYER, 4, 0)

        val mediaCfg = prefs.controlModules.value.first { it.type == com.example.model.ControlModuleType.MEDIA_PLAYER }
        assertEquals(4, mediaCfg.spanCols)
        assertEquals(0, mediaCfg.sizeTier)

        val mediaIdx = cpAdapter.getAdapterPositionForModule(com.example.model.ControlModuleType.MEDIA_PLAYER)
        assertTrue(mediaIdx >= 0)
        cpRecycler.scrollToPosition(mediaIdx)
        cpRecycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1000, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(1800, android.view.View.MeasureSpec.EXACTLY)
        )
        cpRecycler.layout(0, 0, 1000, 1800)
        val mediaHolder = cpRecycler.findViewHolderForAdapterPosition(mediaIdx)!!
        assertEquals(
            android.view.View.VISIBLE,
            mediaHolder.itemView.findViewById<android.view.View>(R.id.mediaSingleRowBar).visibility
        )
        assertEquals(
            android.view.View.GONE,
            mediaHolder.itemView.findViewById<android.view.View>(R.id.mediaTwoRowContainer).visibility
        )

        // Open Live Glass Tuning Drawer inside Edit Mode & drag opacity slider -> updates GlassThemeConfig
        activity.findViewById<android.view.View>(R.id.btnCpGlassTuning).performClick()
        val glassPanel = activity.findViewById<android.view.View>(R.id.cpGlassTuningPanel)
        assertEquals(android.view.View.VISIBLE, glassPanel.visibility)
        val opacitySlider = activity.findViewById<com.google.android.material.slider.Slider>(R.id.sliderCpGlassOpacity)
        val initialOpacity = prefs.glassTheme.value.panelOpacity
        opacitySlider.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(600, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(100, android.view.View.MeasureSpec.EXACTLY)
        )
        opacitySlider.layout(0, 0, 600, 100)
        val sDown = android.view.MotionEvent.obtain(10L, 10L, android.view.MotionEvent.ACTION_DOWN, 120f, 50f, 0)
        val sMove = android.view.MotionEvent.obtain(10L, 30L, android.view.MotionEvent.ACTION_MOVE, 520f, 50f, 0)
        val sUp = android.view.MotionEvent.obtain(10L, 50L, android.view.MotionEvent.ACTION_UP, 520f, 50f, 0)
        opacitySlider.dispatchTouchEvent(sDown)
        opacitySlider.dispatchTouchEvent(sMove)
        opacitySlider.dispatchTouchEvent(sUp)
        sDown.recycle()
        sMove.recycle()
        sUp.recycle()
        assertTrue(prefs.glassTheme.value.panelOpacity > initialOpacity)
        assertTrue(prefs.glassTheme.value.panelOpacity in 0.10f..0.90f)
    }

    @Test
    fun `control panel horizontal swipe and tab switcher open glassmorphic notification center cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val rootContainer = activity.findViewById<android.widget.FrameLayout>(R.id.rootContainer)
        rootContainer.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        rootContainer.layout(0, 0, 1080, 2400)

        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController

        cpCtrl.open(initialPage = 0)
        assertEquals(0, cpCtrl.getCurrentPage())

        // Switch to Notifications page via top tab pill
        activity.findViewById<android.view.View>(R.id.btnTabNotifications).performClick()
        assertEquals(1, cpCtrl.getCurrentPage())

        // Render Stencil Clock and Sparkline Views
        val stencilClock = activity.findViewById<com.example.ui.notifications.NotificationStencilClockView>(
            R.id.notifStencilClock
        )
        stencilClock.setCustomTime(20, 11)
        stencilClock.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(600, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(220, android.view.View.MeasureSpec.EXACTLY)
        )
        stencilClock.layout(0, 0, 600, 220)
        stencilClock.draw(
            android.graphics.Canvas(
                android.graphics.Bitmap.createBitmap(600, 220, android.graphics.Bitmap.Config.ARGB_8888)
            )
        )

        val sparkline = activity.findViewById<com.example.ui.notifications.MiniTrendSparklineView>(
            R.id.notifTrendSparkline
        )
        sparkline.setMetric("RAM", "3.8 GB", listOf(0.4f, 0.55f, 0.48f, 0.62f, 0.58f), isAlert = false)
        sparkline.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(360, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(120, android.view.View.MeasureSpec.EXACTLY)
        )
        sparkline.layout(0, 0, 360, 120)
        sparkline.draw(
            android.graphics.Canvas(
                android.graphics.Bitmap.createBitmap(360, 120, android.graphics.Bitmap.Config.ARGB_8888)
            )
        )

        // Verify stacked notification cards are populated in RecyclerView
        val notifRecycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.notifRecyclerView)
        assertTrue((notifRecycler.adapter?.itemCount ?: 0) >= 1)

        // Test horizontal swipe gesture back from Page 1 -> Page 0
        val pagerViewport = activity.findViewById<com.example.ui.controlpanel.HorizontalSwipePagerLayout>(
            R.id.cpPagerViewport
        )
        pagerViewport.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(1800, android.view.View.MeasureSpec.EXACTLY)
        )
        pagerViewport.layout(0, 0, 1080, 1800)
        pagerViewport.callbacks?.onHorizontalDragEnd(totalDeltaX = 360f, velocityX = 800f)
        assertEquals(0, cpCtrl.getCurrentPage())

        // Switch back to Page 1 and tap Clear All -> empties notification list cleanly
        activity.findViewById<android.view.View>(R.id.btnTabNotifications).performClick()
        activity.findViewById<android.view.View>(R.id.btnNotifClearAll).performClick()
        assertEquals(0, notifRecycler.adapter?.itemCount ?: -1)
        assertEquals(android.view.View.VISIBLE, activity.findViewById<android.view.View>(R.id.notifEmptyState).visibility)

        // Tap Close (X) -> closes Control Panel + Notification Center overlay
        activity.findViewById<android.view.View>(R.id.btnNotifClose).performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))
        assertFalse(cpCtrl.isPanelOpen())
    }

    @Test
    fun `app check initializer handles missing google services gracefully without crashing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Reset initialized state if set by earlier tests via reflection, then invoke configureAppCheck
        val initField = com.example.ai.AppCheckInitializer::class.java.getDeclaredField("initialized")
        initField.isAccessible = true
        initField.setBoolean(com.example.ai.AppCheckInitializer, false)

        com.example.ai.AppCheckInitializer.configureAppCheck(context)
        // Calling twice remains idempotent and safe when FirebaseOptions.fromResource(context) == null
        com.example.ai.AppCheckInitializer.configureAppCheck(context)
        assertTrue(com.google.firebase.FirebaseApp.getApps(context).isEmpty())
    }

    @Test
    fun `dynamic island queue manager sorts by priority cycles events ticks timers and expires transient alerts`() {
        val queue = com.example.model.DynamicIslandQueueManager(transientTtlMs = 3_200L)
        val baseTime = 10_000L

        val music = com.example.model.DynamicIslandEvent.Music(
            title = "Blinding Lights",
            artist = "The Weeknd",
            elapsedSeconds = 51,
            durationSeconds = 200,
            isPlaying = true,
            createdAtMs = baseTime
        )
        val timer = com.example.model.DynamicIslandEvent.Timer(
            title = "Making coffee",
            totalSeconds = 120,
            remainingSeconds = 2,
            isPaused = false,
            createdAtMs = baseTime + 10
        )
        val recording = com.example.model.DynamicIslandEvent.Recording(
            id = com.example.model.DynamicIslandEvent.ID_VIDEO_REC,
            isVideoMode = true,
            title = "Video Recording",
            elapsedSeconds = 13,
            isPaused = false,
            createdAtMs = baseTime + 20
        )
        val lowBattery = com.example.model.DynamicIslandEvent.SystemAlert(
            id = "alert_low_battery",
            kind = com.example.model.DynamicIslandAlertKind.LOW_BATTERY,
            title = "Low Battery",
            badgeText = "20%",
            accentColor = 0xFFEF4444.toInt(),
            isLowBattery = true,
            batteryPercent = 20,
            createdAtMs = baseTime + 30
        )

        queue.upsertEvent(music, makeCurrent = false)
        queue.upsertEvent(timer, makeCurrent = false)
        queue.upsertEvent(recording, makeCurrent = false)
        queue.upsertEvent(lowBattery, makeCurrent = true)

        val ordered = queue.allEvents()
        assertEquals(4, ordered.size)
        // Priority order: Low Battery (98) > Recording (78) > Timer (72) > Music (55)
        assertEquals("alert_low_battery", ordered[0].id)
        assertEquals(com.example.model.DynamicIslandEvent.ID_VIDEO_REC, ordered[1].id)
        assertEquals(com.example.model.DynamicIslandEvent.ID_TIMER, ordered[2].id)
        assertEquals(com.example.model.DynamicIslandEvent.ID_MUSIC, ordered[3].id)

        // Concurrent switcher cycles forward and backward
        assertEquals("alert_low_battery", queue.activeEvent()?.id)
        assertEquals(com.example.model.DynamicIslandEvent.ID_VIDEO_REC, queue.cycleNext()?.id)
        assertEquals(com.example.model.DynamicIslandEvent.ID_TIMER, queue.cycleNext()?.id)
        assertEquals(com.example.model.DynamicIslandEvent.ID_VIDEO_REC, queue.cyclePrev()?.id)

        // Tick 1 second: timer goes 2->1, recording 13->14, music 51->52
        val tick1 = queue.tickOneSecond(nowMs = baseTime + 1_000L)
        assertTrue(tick1.changed)
        assertEquals(null, tick1.finishedTimerTitle)
        assertEquals(1, (queue.allEvents().first { it is com.example.model.DynamicIslandEvent.Timer } as com.example.model.DynamicIslandEvent.Timer).remainingSeconds)
        assertEquals(14, (queue.allEvents().first { it is com.example.model.DynamicIslandEvent.Recording } as com.example.model.DynamicIslandEvent.Recording).elapsedSeconds)
        assertEquals(52, (queue.allEvents().first { it is com.example.model.DynamicIslandEvent.Music } as com.example.model.DynamicIslandEvent.Music).elapsedSeconds)

        // Tick after transient TTL expires (baseTime + 3_300L): timer hits 0 and finishes, low battery expires
        val tick2 = queue.tickOneSecond(nowMs = baseTime + 3_300L)
        assertTrue(tick2.changed)
        assertEquals("Making coffee", tick2.finishedTimerTitle)
        assertEquals(2, queue.eventCount())
        assertTrue(queue.allEvents().none { it.id == "alert_low_battery" })
    }

    @Test
    fun `dynamic island preferences clamp offsets persist flags and reset cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val initial = prefs.dynamicIslandConfig.value
        assertTrue(initial.enabled)
        assertEquals(0, initial.offsetXDp)
        assertEquals(0, initial.offsetYDp)
        assertTrue(initial.tapToExpand)
        assertTrue(initial.showIdleCutoutPill)

        prefs.updateDynamicIslandConfig {
            it.copy(
                offsetXDp = 150,
                offsetYDp = -40,
                tapToExpand = false,
                showIdleCutoutPill = false,
                triggerMusic = false
            )
        }
        val updated = prefs.dynamicIslandConfig.value
        assertEquals(80, updated.offsetXDp)
        assertEquals(-16, updated.offsetYDp)
        assertFalse(updated.tapToExpand)
        assertFalse(updated.showIdleCutoutPill)
        assertFalse(updated.triggerMusic)

        prefs.resetAllToDefaults()
        val reset = prefs.dynamicIslandConfig.value
        assertEquals(0, reset.offsetXDp)
        assertEquals(0, reset.offsetYDp)
        assertTrue(reset.tapToExpand)
        assertTrue(reset.triggerMusic)
    }

    @Test
    fun `dynamic island controller morphs cleanly across music recording timer voice and system alerts`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val field = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("dynamicIslandController")
        field.isAccessible = true
        val diCtrl = field.get(activity) as com.example.ui.island.DynamicIslandController

        val pill = activity.findViewById<android.view.View>(R.id.dynamicIslandPill)
        val compactMusic = activity.findViewById<android.view.View>(R.id.compactMusicGroup)
        val expandedMusic = activity.findViewById<android.view.View>(R.id.expandedMusicGroup)
        val compactVideo = activity.findViewById<android.view.View>(R.id.compactVideoRecGroup)
        val expandedVideo = activity.findViewById<android.view.View>(R.id.expandedVideoRecGroup)
        val compactVoice = activity.findViewById<android.view.View>(R.id.compactVoiceRecGroup)
        val expandedVoice = activity.findViewById<android.view.View>(R.id.expandedVoiceRecGroup)
        val compactTimer = activity.findViewById<android.view.View>(R.id.compactTimerGroup)
        val expandedTimer = activity.findViewById<android.view.View>(R.id.expandedTimerGroup)
        val compactAlert = activity.findViewById<android.view.View>(R.id.compactAlertGroup)
        val expandedAlert = activity.findViewById<android.view.View>(R.id.expandedAlertGroup)

        // Initially dormant idle capsule is visible
        assertEquals(com.example.model.DynamicIslandDisplayMode.DORMANT, diCtrl.getDisplayMode())
        assertEquals(android.view.View.VISIBLE, activity.findViewById<android.view.View>(R.id.dormantGroup).visibility)

        // 1. Music Pill: Compact -> Tap to Expand -> Collapse
        diCtrl.postEvent(
            com.example.model.DynamicIslandEvent.Music(
                title = "Blinding Lights",
                artist = "The Weeknd",
                elapsedSeconds = 51,
                isPlaying = true
            )
        )
        assertEquals(com.example.model.DynamicIslandDisplayMode.COMPACT, diCtrl.getDisplayMode())
        assertEquals(android.view.View.VISIBLE, compactMusic.visibility)
        assertEquals("00:51", activity.findViewById<android.widget.TextView>(R.id.compactMusicTime).text.toString())

        // Simulate quick single tap on pill
        val d1 = android.view.MotionEvent.obtain(10L, 10L, android.view.MotionEvent.ACTION_DOWN, 50f, 20f, 0)
        val u1 = android.view.MotionEvent.obtain(10L, 60L, android.view.MotionEvent.ACTION_UP, 50f, 20f, 0)
        pill.dispatchTouchEvent(d1)
        pill.dispatchTouchEvent(u1)
        d1.recycle()
        u1.recycle()

        assertTrue(diCtrl.isExpanded())
        assertEquals(android.view.View.VISIBLE, expandedMusic.visibility)
        assertEquals("Blinding Lights", activity.findViewById<android.widget.TextView>(R.id.expandedMusicTitle).text.toString())

        // Toggle play/pause inside expanded Music pill
        activity.findViewById<android.view.View>(R.id.btnExpandedMusicPlayPause).performClick()
        val updatedMusic = diCtrl.getQueueSnapshot().first { it is com.example.model.DynamicIslandEvent.Music } as com.example.model.DynamicIslandEvent.Music
        assertFalse(updatedMusic.isPlaying)

        assertTrue(diCtrl.collapseIfExpanded())
        assertEquals(com.example.model.DynamicIslandDisplayMode.COMPACT, diCtrl.getDisplayMode())

        // 2. Video Recording Pill: Compact -> Expand -> Zoom cycle + Pause + Stop
        diCtrl.handleCommand(
            com.example.data.DynamicIslandEventBus.Command.StartRecording(
                isVideoMode = true,
                title = "Video Recording"
            )
        )
        assertEquals(android.view.View.VISIBLE, compactVideo.visibility)
        val toggleMethod = com.example.ui.island.DynamicIslandController::class.java.getDeclaredMethod("toggleExpandCollapse")
        toggleMethod.isAccessible = true
        toggleMethod.invoke(diCtrl)
        assertEquals(android.view.View.VISIBLE, expandedVideo.visibility)

        activity.findViewById<android.view.View>(R.id.expandedVideoZoomRuler).performClick()
        val zoomedRec = diCtrl.getQueueSnapshot().first { it.id == com.example.model.DynamicIslandEvent.ID_VIDEO_REC } as com.example.model.DynamicIslandEvent.Recording
        assertEquals("2×", zoomedRec.zoomLabel)

        activity.findViewById<android.view.View>(R.id.btnExpandedVideoStop).performClick()
        assertTrue(diCtrl.getQueueSnapshot().none { it.id == com.example.model.DynamicIslandEvent.ID_VIDEO_REC })

        // 3. Voice Recording Pill (Record 2): Compact -> Expand -> Mic mute & Camera switch
        diCtrl.handleCommand(
            com.example.data.DynamicIslandEventBus.Command.StartRecording(
                isVideoMode = false,
                title = "Record 2"
            )
        )
        diCtrl.collapseIfExpanded()
        assertEquals(android.view.View.VISIBLE, compactVoice.visibility)
        toggleMethod.invoke(diCtrl)
        assertEquals(android.view.View.VISIBLE, expandedVoice.visibility)
        activity.findViewById<android.view.View>(R.id.btnExpandedVoiceMic).performClick()
        val mutedVoice = diCtrl.getQueueSnapshot().first { it.id == com.example.model.DynamicIslandEvent.ID_VOICE_REC } as com.example.model.DynamicIslandEvent.Recording
        assertTrue(mutedVoice.isMicMuted)
        activity.findViewById<android.view.View>(R.id.btnExpandedVoiceStop).performClick()

        // 4. Timer Pill: Compact -> Expand -> Pause & Cancel
        diCtrl.handleCommand(
            com.example.data.DynamicIslandEventBus.Command.StartSampleTimer(
                title = "Focus Timer",
                durationSeconds = 300
            )
        )
        diCtrl.collapseIfExpanded()
        assertEquals(android.view.View.VISIBLE, compactTimer.visibility)
        toggleMethod.invoke(diCtrl)
        assertEquals(android.view.View.VISIBLE, expandedTimer.visibility)
        activity.findViewById<android.view.View>(R.id.btnExpandedTimerPause).performClick()
        val pausedTimer = diCtrl.getQueueSnapshot().first { it.id == com.example.model.DynamicIslandEvent.ID_TIMER } as com.example.model.DynamicIslandEvent.Timer
        assertTrue(pausedTimer.isPaused)
        activity.findViewById<android.view.View>(R.id.btnExpandedTimerCancel).performClick()
        assertTrue(diCtrl.getQueueSnapshot().none { it.id == com.example.model.DynamicIslandEvent.ID_TIMER })

        // 5. System Alert (Low Battery 20%) renders battery view & expands cleanly
        diCtrl.handleCommand(
            com.example.data.DynamicIslandEventBus.Command.PostSystemToggle(
                kind = com.example.model.DynamicIslandAlertKind.LOW_BATTERY,
                title = "Low Battery",
                badgeText = "20%",
                isActive = true,
                accentColor = 0xFFEF4444.toInt(),
                batteryPercent = 20
            )
        )
        diCtrl.collapseIfExpanded()
        assertEquals(android.view.View.VISIBLE, compactAlert.visibility)
        assertEquals(android.view.View.VISIBLE, activity.findViewById<android.view.View>(R.id.compactAlertBattery).visibility)
        toggleMethod.invoke(diCtrl)
        assertEquals(android.view.View.VISIBLE, expandedAlert.visibility)
        activity.findViewById<android.view.View>(R.id.btnExpandedAlertDismiss).performClick()
        assertTrue(diCtrl.getQueueSnapshot().none { it.id == "alert_low_battery" })
    }

    @Test
    fun `launcher settings dynamic island row routes to detail section updates offsets triggers and emits live tests`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val settingsActivity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsActivity::class.java
        ).setup().get()

        val rowDi = settingsActivity.findViewById<android.view.View>(R.id.rowDynamicIsland)
        assertEquals(android.view.View.VISIBLE, rowDi.visibility)

        // Search filter matches "dynamic island"
        val searchInput = settingsActivity.findViewById<android.widget.EditText>(
            R.id.settingsSearchInput
        )
        searchInput.setText("dynamic island")
        assertEquals(android.view.View.VISIBLE, rowDi.visibility)

        rowDi.performClick()
        val startedIntent = org.robolectric.Shadows.shadowOf(settingsActivity).nextStartedActivity
        assertEquals(
            com.example.ui.settings.LauncherSettingsDetailActivity.SECTION_DYNAMIC_ISLAND,
            startedIntent.getStringExtra(com.example.ui.settings.LauncherSettingsDetailActivity.EXTRA_SECTION)
        )

        val detailActivity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsDetailActivity::class.java,
            startedIntent
        ).setup().get()

        assertEquals(
            android.view.View.VISIBLE,
            detailActivity.findViewById<android.view.View>(R.id.detailDynamicIslandSection).visibility
        )

        // Render DynamicIslandAlignmentPreviewView cleanly
        val previewView = detailActivity.findViewById<com.example.ui.island.DynamicIslandAlignmentPreviewView>(
            R.id.diAlignmentPreview
        )
        previewView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(160, android.view.View.MeasureSpec.EXACTLY)
        )
        previewView.layout(0, 0, 800, 160)
        previewView.draw(
            android.graphics.Canvas(
                android.graphics.Bitmap.createBitmap(800, 160, android.graphics.Bitmap.Config.ARGB_8888)
            )
        )

        // Switch expand mode to Hold to Expand
        detailActivity.findViewById<android.view.View>(R.id.chipDiLongPressExpand).performClick()
        assertFalse(prefs.dynamicIslandConfig.value.tapToExpand)

        // Update offsets & test Center on Cutout reset button
        prefs.updateDynamicIslandConfig { it.copy(offsetXDp = 24, offsetYDp = 12) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        detailActivity.findViewById<android.view.View>(R.id.btnDiResetOffset).performClick()
        assertEquals(0, prefs.dynamicIslandConfig.value.offsetXDp)
        assertEquals(0, prefs.dynamicIslandConfig.value.offsetYDp)

        // Toggle Idle Capsule & Trigger switches
        val switchIdle = detailActivity.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.switchDiIdlePill
        )
        switchIdle.isChecked = false
        assertFalse(prefs.dynamicIslandConfig.value.showIdleCutoutPill)

        // Clicking live trigger test buttons runs cleanly without throwing
        detailActivity.findViewById<android.view.View>(R.id.btnDiTestTimer).performClick()
        detailActivity.findViewById<android.view.View>(R.id.btnDiTestLowBattery).performClick()
    }

    @Test
    fun `liquid glass ruler slider replaces all launcher settings sliders and preserves bindings`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        // Launch LauncherSettingsDetailActivity for Icon Engine & Grid/Dock
        val iconIntent = com.example.ui.settings.LauncherSettingsDetailActivity.newIntent(
            context,
            com.example.ui.settings.LauncherSettingsDetailActivity.SECTION_ICON_ENGINE
        )
        val iconActivity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsDetailActivity::class.java,
            iconIntent
        ).setup().get()

        val glowSlider = iconActivity.findViewById<com.example.ui.glass.LiquidGlassRulerSlider>(R.id.sliderIconGlow)
        val specularSlider = iconActivity.findViewById<com.example.ui.glass.LiquidGlassRulerSlider>(R.id.sliderIconSpecular)
        assertTrue(glowSlider.findViewById<android.view.View>(R.id.liquid_glass_slider_root) != null)
        val glowSeekBar = glowSlider.findViewById<android.widget.SeekBar>(R.id.slider_glass_seekbar)
        assertTrue(glowSeekBar != null)

        // Simulate user drag on SeekBar & verify persistence to LauncherPreferences
        glowSlider.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(120, android.view.View.MeasureSpec.EXACTLY)
        )
        glowSlider.layout(0, 0, 800, 120)
        glowSlider.draw(
            android.graphics.Canvas(
                android.graphics.Bitmap.createBitmap(800, 120, android.graphics.Bitmap.Config.ARGB_8888)
            )
        )

        var lastCallbackVal = -1f
        var lastFromUser = false
        glowSlider.setOnValueChangedListener { v, fromUser ->
            lastCallbackVal = v
            lastFromUser = fromUser
            if (fromUser) prefs.updateGlassTheme { it.copy(iconGlowIntensity = v) }
        }
        glowSeekBar.progress = 750 // 0.75 of 0..1000
        assertEquals(0.75f, glowSlider.value, 0.02f)

        // Animated reset
        glowSlider.setValueAnimated(0.25f)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(350))
        assertEquals(0.25f, glowSlider.value, 0.02f)

        // Check Grid/Dock slider (Icon Size 48..72 step 4) & Wallpaper/Blur sliders
        val sizeSlider = iconActivity.findViewById<com.example.ui.glass.LiquidGlassRulerSlider>(R.id.sliderIconSize)
        val parallaxSlider = iconActivity.findViewById<com.example.ui.glass.LiquidGlassRulerSlider>(R.id.sliderParallaxIntensity)
        val blurSlider = iconActivity.findViewById<com.example.ui.glass.LiquidGlassRulerSlider>(R.id.sliderBackdropBlur)
        val barThickSlider = iconActivity.findViewById<com.example.ui.glass.LiquidGlassRulerSlider>(R.id.sliderCpBarThickness)
        val barLenSlider = iconActivity.findViewById<com.example.ui.glass.LiquidGlassRulerSlider>(R.id.sliderCpBarLength)
        val diXSlider = iconActivity.findViewById<com.example.ui.glass.LiquidGlassRulerSlider>(R.id.sliderDiOffsetX)
        val diYSlider = iconActivity.findViewById<com.example.ui.glass.LiquidGlassRulerSlider>(R.id.sliderDiOffsetY)

        listOf(
            glowSlider,
            specularSlider,
            sizeSlider,
            parallaxSlider,
            blurSlider,
            barThickSlider,
            barLenSlider,
            diXSlider,
            diYSlider
        ).forEach { slider ->
            assertTrue(slider.findViewById<android.view.View>(R.id.liquid_glass_slider_root) != null)
        }
        assertEquals(48f, sizeSlider.valueFrom, 0.001f)
        assertEquals(72f, sizeSlider.valueTo, 0.001f)
        assertEquals(4f, sizeSlider.stepSize, 0.001f)
        assertEquals(0f, blurSlider.valueFrom, 0.001f)
        assertEquals(36f, blurSlider.valueTo, 0.001f)
        assertFalse(lastFromUser && lastCallbackVal < 0f)
    }

    @Test
    fun `liquid glass ruler slider pointer travels full 0 to 100 range centered inside overhanging thumb`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val slider = com.example.ui.glass.LiquidGlassRulerSlider(context).apply {
            valueFrom = 0f
            valueTo = 100f
            stepSize = 1f
        }

        val canvasBitmap = android.graphics.Bitmap.createBitmap(900, 160, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(canvasBitmap)

        fun relayoutAndDraw() {
            slider.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(900, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(160, android.view.View.MeasureSpec.EXACTLY)
            )
            slider.layout(0, 0, 900, 160)
            slider.draw(canvas)
        }

        relayoutAndDraw()
        val trackStart = slider.getTrackStartX()
        val trackEnd = slider.getTrackEndX()
        assertTrue(trackEnd > trackStart + 100f)

        val seekBar = slider.findViewById<android.widget.SeekBar>(R.id.slider_glass_seekbar)
        val thumbHalf = seekBar.thumb.intrinsicWidth / 2f

        // 0% -> pointerX == trackStart, thumb.centerX == pointerX, thumb overhangs left past trackStart
        slider.value = 0f
        relayoutAndDraw()
        assertEquals(trackStart, slider.getPointerCenterX(), 1.5f)
        assertEquals(slider.getPointerCenterX(), slider.getThumbCenterX(), 1.5f)
        assertTrue(slider.getThumbCenterX() - thumbHalf < trackStart)

        // 50% -> pointerX == track midpoint, thumb.centerX == pointerX
        slider.value = 50f
        relayoutAndDraw()
        assertEquals((trackStart + trackEnd) * 0.5f, slider.getPointerCenterX(), 1.5f)
        assertEquals(slider.getPointerCenterX(), slider.getThumbCenterX(), 1.5f)

        // 100% -> pointerX == trackEnd, thumb.centerX == pointerX, thumb overhangs right past trackEnd
        slider.value = 100f
        relayoutAndDraw()
        assertEquals(trackEnd, slider.getPointerCenterX(), 1.5f)
        assertEquals(slider.getPointerCenterX(), slider.getThumbCenterX(), 1.5f)
        assertTrue(slider.getThumbCenterX() + thumbHalf > trackEnd)
    }

    @Test
    fun `control panel resize expands cleanly to full 4 columns with non-overlapping reflow`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val initial = prefs.controlModules.value
        val wifiCfg = initial.first { it.type == com.example.model.ControlModuleType.WIFI_PILL }
        val snappedFullWidth = com.example.ui.controlpanel.ControlPanelResizeHelper.computeSnappedSize(
            module = wifiCfg,
            liveWidthPx = 980f,
            liveHeightPx = 180f,
            colWidthPx = 250f,
            unitRowHeightPx = 190f,
            dxPx = 500f,
            dyPx = 0f,
            wasTap = false
        )
        assertEquals(4, snappedFullWidth.first)

        val resizedList = com.example.ui.controlpanel.ControlPanelGridEngine.resizeModule(
            modules = initial,
            type = com.example.model.ControlModuleType.WIFI_PILL,
            newSpanCols = 4,
            newSizeTier = 0
        )
        val resizedWifi = resizedList.first { it.type == com.example.model.ControlModuleType.WIFI_PILL }
        assertEquals(4, resizedWifi.spanCols)
        assertEquals(0, resizedWifi.gridCol)

        // Verify zero overlap across all enabled modules in the 4-column 2D grid
        val occupied = mutableSetOf<Pair<Int, Int>>()
        resizedList.filter { it.enabled }.forEach { mod ->
            val rSpan = mod.effectiveRowSpan()
            for (r in mod.gridRow until (mod.gridRow + rSpan)) {
                for (c in mod.gridCol until (mod.gridCol + mod.spanCols)) {
                    assertTrue("Cell ($r,$c) overlapped on ${mod.type}", occupied.add(r to c))
                }
            }
        }
    }

    @Test
    fun `control panel P and L orientation toggle appears strictly on brightness and volume sliders only`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        // Engine ignores orientation toggle for non-sliders
        val beforeWifi = prefs.controlModules.value.first { it.type == com.example.model.ControlModuleType.WIFI_PILL }
        val afterNonSliderToggle = com.example.ui.controlpanel.ControlPanelGridEngine.setSliderOrientation(
            modules = prefs.controlModules.value,
            type = com.example.model.ControlModuleType.WIFI_PILL,
            isPortrait = true
        )
        val afterWifi = afterNonSliderToggle.first { it.type == com.example.model.ControlModuleType.WIFI_PILL }
        assertEquals(beforeWifi.spanCols, afterWifi.spanCols)
        assertEquals(null, afterWifi.sliderOrientation)

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()
        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController
        cpCtrl.open(initialPage = 0)
        cpCtrl.enterEditMode()

        val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.cpModulesRecycler)
        val adapter = recycler.adapter as com.example.ui.controlpanel.ControlPanelModulesAdapter

        fun layoutGridAt(pos: Int) {
            recycler.scrollToPosition(pos)
            recycler.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(4000, android.view.View.MeasureSpec.EXACTLY)
            )
            recycler.layout(0, 0, 1080, 4000)
        }

        // Non-sliders must NEVER show rotate button
        listOf(
            com.example.model.ControlModuleType.WIFI_PILL,
            com.example.model.ControlModuleType.MEDIA_PLAYER,
            com.example.model.ControlModuleType.QUICK_MATRIX,
            com.example.model.ControlModuleType.DND_CIRCLE
        ).forEach { nonSlider ->
            val pos = adapter.getAdapterPositionForModule(nonSlider)
            assertTrue(pos >= 0)
            layoutGridAt(pos)
            val holder = recycler.findViewHolderForAdapterPosition(pos)!!
            assertEquals(
                "Unexpected rotate button on $nonSlider",
                null,
                holder.itemView.findViewById<android.view.View>(R.id.btnSliderRotate)
            )
        }

        // Brightness & Volume sliders MUST show dedicated rotate button (↻) and toggle Portrait <-> Landscape cleanly
        val brightPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.BRIGHTNESS_SLIDER)
        assertTrue(brightPos >= 0)
        layoutGridAt(brightPos)
        val brightHolder = recycler.findViewHolderForAdapterPosition(brightPos)!!
        val rotateBtn = brightHolder.itemView.findViewById<android.view.View>(R.id.btnSliderRotate)
        assertTrue(rotateBtn != null && rotateBtn.visibility == android.view.View.VISIBLE)

        // Default slider is Landscape (3x1) -> tap ↻ to switch to Portrait (1x2), then tap ↻ back to Landscape
        rotateBtn.performClick()
        val afterP = prefs.controlModules.value.first { it.type == com.example.model.ControlModuleType.BRIGHTNESS_SLIDER }
        assertTrue(afterP.isSliderPortrait())
        assertEquals(com.example.model.SliderOrientation.PORTRAIT, afterP.sliderOrientation)
        assertEquals(1, afterP.spanCols)
        assertEquals(1, afterP.sizeTier)

        val newBrightPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.BRIGHTNESS_SLIDER)
        layoutGridAt(newBrightPos)
        val brightHolder2 = recycler.findViewHolderForAdapterPosition(newBrightPos)!!
        brightHolder2.itemView.findViewById<android.view.View>(R.id.btnSliderRotate).performClick()
        val afterL = prefs.controlModules.value.first { it.type == com.example.model.ControlModuleType.BRIGHTNESS_SLIDER }
        assertFalse(afterL.isSliderPortrait())
        assertEquals(com.example.model.SliderOrientation.LANDSCAPE, afterL.sliderOrientation)
        assertTrue(afterL.spanCols in 2..4)

        val volPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.VOLUME_SLIDER)
        assertTrue(volPos >= 0)
        layoutGridAt(volPos)
        val volHolder = recycler.findViewHolderForAdapterPosition(volPos)!!
        val volRotate = volHolder.itemView.findViewById<android.view.View>(R.id.btnSliderRotate)
        assertTrue(volRotate != null && volRotate.visibility == android.view.View.VISIBLE)
    }

    @Test
    fun `edit mode drag and drop onto empty slot highlights target moves tile and vacates origin`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()
        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController
        cpCtrl.open(initialPage = 0)
        cpCtrl.enterEditMode()

        val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.cpModulesRecycler)
        val adapter = recycler.adapter as com.example.ui.controlpanel.ControlPanelModulesAdapter

        // Remove Sound Circle so its (row, col) becomes an active empty drop target
        val soundCell = adapter.getGridCells()
            .filterIsInstance<com.example.ui.controlpanel.ControlGridCell.ModuleCell>()
            .first { it.config.type == com.example.model.ControlModuleType.SOUND_CIRCLE }
        val vacatedRow = soundCell.row
        val vacatedCol = soundCell.col

        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(4000, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 4000)

        val soundPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.SOUND_CIRCLE)
        recycler.findViewHolderForAdapterPosition(soundPos)!!
            .itemView.findViewById<android.view.View>(R.id.edit_tile_remove_badge).performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))

        val emptyPos = adapter.getGridCells().indexOfFirst {
            it is com.example.ui.controlpanel.ControlGridCell.EmptySlotCell &&
                it.row == vacatedRow &&
                it.col == vacatedCol
        }
        assertTrue(emptyPos >= 0)

        recycler.scrollToPosition(emptyPos)
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(4000, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 4000)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))
        val emptyView = recycler.findViewHolderForAdapterPosition(emptyPos)!!.itemView

        fun makeDragEvent(action: Int, x: Float, y: Float, localState: Any?): android.view.DragEvent {
            val ctor = android.view.DragEvent::class.java.getDeclaredConstructor()
            ctor.isAccessible = true
            val ev = ctor.newInstance()
            val actionField = android.view.DragEvent::class.java.getDeclaredField("mAction")
            actionField.isAccessible = true
            actionField.setInt(ev, action)
            val xField = android.view.DragEvent::class.java.getDeclaredField("mX")
            xField.isAccessible = true
            xField.setFloat(ev, x)
            val yField = android.view.DragEvent::class.java.getDeclaredField("mY")
            yField.isAccessible = true
            yField.setFloat(ev, y)
            val stateField = android.view.DragEvent::class.java.getDeclaredField("mLocalState")
            stateField.isAccessible = true
            stateField.set(ev, localState)
            return ev
        }

        val dndOriginCell = adapter.getGridCells()
            .filterIsInstance<com.example.ui.controlpanel.ControlGridCell.ModuleCell>()
            .first { it.config.type == com.example.model.ControlModuleType.DND_CIRCLE }
        val dndOriginRow = dndOriginCell.row
        val dndOriginCol = dndOriginCell.col
        val emptyCenterX = (emptyView.left + emptyView.right) * 0.5f
        val emptyCenterY = (emptyView.top + emptyView.bottom) * 0.5f

        assertTrue(recycler.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DRAG_STARTED, emptyCenterX, emptyCenterY, com.example.model.ControlModuleType.DND_CIRCLE)))
        assertTrue(recycler.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DRAG_LOCATION, emptyCenterX, emptyCenterY, com.example.model.ControlModuleType.DND_CIRCLE)))
        assertTrue(
            "emptyView=${emptyView.left},${emptyView.top},${emptyView.right},${emptyView.bottom} " +
                "vis=${emptyView.visibility} alpha=${emptyView.alpha} attached=${emptyView.isAttachedToWindow} " +
                "tag=${emptyView.tag} center=($emptyCenterX,$emptyCenterY)",
            emptyView.isActivated
        )
        assertTrue(recycler.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DRAG_LOCATION, 20f, 20f, com.example.model.ControlModuleType.DND_CIRCLE)))
        assertFalse(emptyView.isActivated)
        assertTrue(recycler.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DRAG_LOCATION, emptyCenterX, emptyCenterY, com.example.model.ControlModuleType.DND_CIRCLE)))
        assertTrue(emptyView.isActivated)
        assertTrue(recycler.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DROP, emptyCenterX, emptyCenterY, com.example.model.ControlModuleType.DND_CIRCLE)))
        recycler.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DRAG_ENDED, emptyCenterX, emptyCenterY, com.example.model.ControlModuleType.DND_CIRCLE))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))

        val dndMoved = prefs.controlModules.value.first { it.type == com.example.model.ControlModuleType.DND_CIRCLE }
        assertEquals(vacatedRow, dndMoved.gridRow)
        assertEquals(vacatedCol, dndMoved.gridCol)

        // Original DND slot should now be vacated as an empty slot
        val oldSlotVacated = adapter.getGridCells().any {
            it is com.example.ui.controlpanel.ControlGridCell.EmptySlotCell &&
                it.row == dndOriginRow &&
                it.col == dndOriginCol
        }
        assertTrue(oldSlotVacated)
    }

    @Test
    fun `volume and brightness slider quick icons toggle mute and auto brightness in one tap without drag interference`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        // Use Landscape bars so horizontal sliders are directly active
        val landscapeMods = prefs.controlModules.value.map { mod ->
            when (mod.type) {
                com.example.model.ControlModuleType.BRIGHTNESS_SLIDER,
                com.example.model.ControlModuleType.VOLUME_SLIDER -> mod.copy(
                    spanCols = 4,
                    sizeTier = 0,
                    sliderOrientation = com.example.model.SliderOrientation.LANDSCAPE
                )
                else -> mod
            }
        }
        prefs.updateControlModules(landscapeMods)

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val maxVol = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val targetStreamVol = (maxVol * 0.6f).toInt().coerceAtLeast(1)
        audioManager.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, targetStreamVol, 0)

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()
        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController
        cpCtrl.open(initialPage = 0)

        val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.cpModulesRecycler)
        val adapter = recycler.adapter as com.example.ui.controlpanel.ControlPanelModulesAdapter

        val brightPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.BRIGHTNESS_SLIDER)
        val volPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.VOLUME_SLIDER)
        assertTrue(brightPos >= 0 && volPos >= 0)

        recycler.scrollToPosition(volPos)
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(4000, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 4000)

        val volSlider = recycler.findViewHolderForAdapterPosition(volPos)!!
            .itemView.findViewById<com.example.ui.glass.LiquidGlassHorizontalSliderView>(R.id.moduleHorizontalSlider)
        volSlider.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(900, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(140, android.view.View.MeasureSpec.EXACTLY)
        )
        volSlider.layout(0, 0, 900, 140)

        // Tap start icon zone (x = 40px) -> 1st tap mutes
        fun tapVolumeIcon() {
            val down = android.view.MotionEvent.obtain(100L, 100L, android.view.MotionEvent.ACTION_DOWN, 40f, 70f, 0)
            val up = android.view.MotionEvent.obtain(100L, 140L, android.view.MotionEvent.ACTION_UP, 40f, 70f, 0)
            volSlider.dispatchTouchEvent(down)
            volSlider.dispatchTouchEvent(up)
            down.recycle()
            up.recycle()
        }

        val repo = com.example.data.SystemControlRepository(context)
        assertFalse(repo.isMediaMuted())
        tapVolumeIcon()
        assertTrue(repo.isMediaMuted())
        assertEquals(0f, repo.getMediaVolumeNormalized(), 0.01f)

        // 2nd tap -> unmutes & restores prior non-zero volume
        tapVolumeIcon()
        assertFalse(repo.isMediaMuted())
        assertTrue(repo.getMediaVolumeNormalized() > 0.1f)

        // Tap brightness start icon -> toggles Auto Brightness ON then OFF
        recycler.scrollToPosition(brightPos)
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(4000, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 4000)
        val brightSlider = recycler.findViewHolderForAdapterPosition(brightPos)!!
            .itemView.findViewById<com.example.ui.glass.LiquidGlassHorizontalSliderView>(R.id.moduleHorizontalSlider)
        brightSlider.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(900, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(140, android.view.View.MeasureSpec.EXACTLY)
        )
        brightSlider.layout(0, 0, 900, 140)

        val initialAuto = repo.isAutoBrightnessEnabled()
        val bDown = android.view.MotionEvent.obtain(200L, 200L, android.view.MotionEvent.ACTION_DOWN, 40f, 70f, 0)
        val bUp = android.view.MotionEvent.obtain(200L, 240L, android.view.MotionEvent.ACTION_UP, 40f, 70f, 0)
        brightSlider.dispatchTouchEvent(bDown)
        brightSlider.dispatchTouchEvent(bUp)
        bDown.recycle()
        bUp.recycle()
        assertEquals(!initialAuto, repo.isAutoBrightnessEnabled())
    }

    @Test
    fun `horizontal slider right swipe never snaps to zero on action cancel and pager yields cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pager = com.example.ui.controlpanel.HorizontalSwipePagerLayout(context)
        val slider = com.example.ui.glass.LiquidGlassHorizontalSliderView(context)
        pager.addView(
            slider,
            android.widget.FrameLayout.LayoutParams(900, 140)
        )
        pager.callbacks = object : com.example.ui.controlpanel.HorizontalSwipePagerLayout.PagerGestureCallbacks {
            override fun canSwipeHorizontally(): Boolean = true
            override fun onHorizontalDragDelta(deltaX: Float) {}
            override fun onHorizontalDragEnd(totalDeltaX: Float, velocityX: Float) {}
        }

        pager.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(900, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(300, android.view.View.MeasureSpec.EXACTLY)
        )
        pager.layout(0, 0, 900, 300)

        val down = android.view.MotionEvent.obtain(10L, 10L, android.view.MotionEvent.ACTION_DOWN, 220f, 70f, 0)
        val move1 = android.view.MotionEvent.obtain(10L, 26L, android.view.MotionEvent.ACTION_MOVE, 680f, 70f, 0)
        assertFalse(pager.onInterceptTouchEvent(down))
        assertFalse(pager.onInterceptTouchEvent(move1))

        assertTrue(slider.dispatchTouchEvent(down))
        assertTrue(slider.dispatchTouchEvent(move1))
        val swipedProgress = slider.getProgress()
        assertTrue("Expected right-swiped progress > 0.70, got $swipedProgress", swipedProgress > 0.70f)

        // Simulate Android dispatching ACTION_CANCEL with x=0f (which used to snap slider to 0%)
        val cancelAtZero = android.view.MotionEvent.obtain(10L, 40L, android.view.MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        assertTrue(slider.dispatchTouchEvent(cancelAtZero))
        assertEquals(swipedProgress, slider.getProgress(), 0.001f)
        assertTrue(slider.getProgress() > 0.70f)

        down.recycle()
        move1.recycle()
        cancelAtZero.recycle()
    }

    @Test
    fun `full decorView drag drop swap cancel and concurrent refresh never throws ConcurrentModificationException`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()
        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController
        val decorView = activity.window.decorView
        decorView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        decorView.layout(0, 0, 1080, 2400)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))

        cpCtrl.open(initialPage = 0)
        cpCtrl.enterEditMode()
        val cpRoot = activity.findViewById<android.view.View>(R.id.controlPanelInclude)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(800))
        cpRoot.animate().cancel()
        cpRoot.translationY = 0f
        cpRoot.alpha = 1f
        decorView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        decorView.layout(0, 0, 1080, 2400)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))

        val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.cpModulesRecycler)
        val adapter = recycler.adapter as com.example.ui.controlpanel.ControlPanelModulesAdapter

        fun makeDragEvent(action: Int, x: Float, y: Float, localState: Any?): android.view.DragEvent {
            val ctor = android.view.DragEvent::class.java.getDeclaredConstructor()
            ctor.isAccessible = true
            val ev = ctor.newInstance()
            val actionField = android.view.DragEvent::class.java.getDeclaredField("mAction")
            actionField.isAccessible = true
            actionField.setInt(ev, action)
            val xField = android.view.DragEvent::class.java.getDeclaredField("mX")
            xField.isAccessible = true
            xField.setFloat(ev, x)
            val yField = android.view.DragEvent::class.java.getDeclaredField("mY")
            yField.isAccessible = true
            yField.setFloat(ev, y)
            val stateField = android.view.DragEvent::class.java.getDeclaredField("mLocalState")
            stateField.isAccessible = true
            stateField.set(ev, localState)
            return ev
        }

        fun viewCenterInDecor(view: android.view.View): Pair<Float, Float> {
            var x = view.width * 0.5f
            var y = view.height * 0.5f
            var cur: android.view.View? = view
            while (cur != null && cur !== decorView) {
                x += cur.x
                y += cur.y
                cur = cur.parent as? android.view.View
            }
            return x to y
        }

        val wifiPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.WIFI_PILL)
        val btPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.BLUETOOTH_PILL)
        assertTrue(wifiPos >= 0 && btPos >= 0)
        val wifiView = recycler.findViewHolderForAdapterPosition(wifiPos)!!.itemView
        val btView = recycler.findViewHolderForAdapterPosition(btPos)!!.itemView
        assertTrue(wifiView.width > 0 && btView.width > 0)
        val (wifiX, wifiY) = viewCenterInDecor(wifiView)
        val (btX, btY) = viewCenterInDecor(btView)

        val wifiOrderBefore = prefs.controlModules.value.first { it.type == com.example.model.ControlModuleType.WIFI_PILL }.order
        val btOrderBefore = prefs.controlModules.value.first { it.type == com.example.model.ControlModuleType.BLUETOOTH_PILL }.order

        // 1. Full DecorView drag -> edge location -> mid-drag refreshLiveStates() -> drop swap -> drag ended
        assertTrue(decorView.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DRAG_STARTED, wifiX, wifiY, com.example.model.ControlModuleType.WIFI_PILL)))
        decorView.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DRAG_LOCATION, btX, 10f, com.example.model.ControlModuleType.WIFI_PILL))
        cpCtrl.refreshLiveStates()
        decorView.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DRAG_LOCATION, btX, btY, com.example.model.ControlModuleType.WIFI_PILL))
        val dropped = decorView.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DROP, btX, btY, com.example.model.ControlModuleType.WIFI_PILL))
        assertTrue("DROP failed at ($btX,$btY) cpRoot=${cpRoot.width}x${cpRoot.height} tY=${cpRoot.translationY} rec=(${recycler.left},${recycler.top},${recycler.right},${recycler.bottom}) bt=(${btView.left},${btView.top},${btView.right},${btView.bottom})", dropped)
        decorView.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DRAG_ENDED, btX, btY, com.example.model.ControlModuleType.WIFI_PILL))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))

        val wifiOrderAfter = prefs.controlModules.value.first { it.type == com.example.model.ControlModuleType.WIFI_PILL }.order
        val btOrderAfter = prefs.controlModules.value.first { it.type == com.example.model.ControlModuleType.BLUETOOTH_PILL }.order
        assertEquals(btOrderBefore, wifiOrderAfter)
        assertEquals(wifiOrderBefore, btOrderAfter)

        // 2. Cancelled drag (no ACTION_DROP) followed immediately by another drag -> ended
        assertTrue(decorView.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DRAG_STARTED, wifiX, wifiY, com.example.model.ControlModuleType.BLUETOOTH_PILL)))
        decorView.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DRAG_ENDED, 0f, 0f, com.example.model.ControlModuleType.BLUETOOTH_PILL))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200))

        assertTrue(decorView.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DRAG_STARTED, btX, btY, com.example.model.ControlModuleType.FLASHLIGHT_PILL)))
        decorView.dispatchDragEvent(makeDragEvent(android.view.DragEvent.ACTION_DRAG_ENDED, btX, btY, com.example.model.ControlModuleType.FLASHLIGHT_PILL))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200))
    }

    @Test
    fun `home helper pill removed workspace swipe down opens panel even with bar enabled and back dismisses from both pages`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        // 1. Helper instruction label above dock must be completely removed
        val swipeHintId = activity.resources.getIdentifier("btnOpenDrawerPill", "id", activity.packageName)
        assertEquals(0, swipeHintId)
        assertEquals(0, activity.resources.getIdentifier("swipe_up_hint", "string", activity.packageName))

        val rootContainer = activity.findViewById<android.view.View>(R.id.rootContainer)
        rootContainer.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        rootContainer.layout(0, 0, 1080, 2400)

        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController

        // Control Panel Bar is enabled by default — workspace center swipe-down must still open Control Panel
        assertTrue(prefs.controlPanelBarConfig.value.enabled)
        assertFalse(cpCtrl.isPanelOpen())

        val wsDown = android.view.MotionEvent.obtain(10L, 10L, android.view.MotionEvent.ACTION_DOWN, 540f, 500f, 0)
        val wsMove = android.view.MotionEvent.obtain(10L, 30L, android.view.MotionEvent.ACTION_MOVE, 540f, 1020f, 0)
        val wsUp = android.view.MotionEvent.obtain(10L, 50L, android.view.MotionEvent.ACTION_UP, 540f, 1020f, 0)
        activity.dispatchTouchEvent(wsDown)
        activity.dispatchTouchEvent(wsMove)
        activity.dispatchTouchEvent(wsUp)
        wsDown.recycle()
        wsMove.recycle()
        wsUp.recycle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        assertTrue(cpCtrl.isPanelOpen())

        // Pressing system Back on Page 0 closes Control Panel
        activity.onBackPressedDispatcher.onBackPressed()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))
        assertFalse(cpCtrl.isPanelOpen())

        // Opening on Page 1 (Notification Center) and pressing Back also closes cleanly
        cpCtrl.open(initialPage = 1)
        assertTrue(cpCtrl.isPanelOpen())
        assertEquals(1, cpCtrl.getCurrentPage())
        activity.onBackPressedDispatcher.onBackPressed()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))
        assertFalse(cpCtrl.isPanelOpen())
    }

    @Test
    fun `swipe up on control panel dismisses overlay while yielding to vertical slider and scrollable list`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()
        val decorView = activity.window.decorView
        decorView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        decorView.layout(0, 0, 1080, 2400)

        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController
        cpCtrl.open(initialPage = 0)

        val cpRoot = activity.findViewById<com.example.ui.controlpanel.ControlPanelOverlayLayout>(R.id.controlPanelInclude)
        cpRoot.animate().cancel()
        cpRoot.translationY = 0f
        cpRoot.alpha = 1f
        cpRoot.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        cpRoot.layout(0, 0, 1080, 2400)

        // Ensure vertical slider touch yields (ControlPanelOverlayLayout must NOT intercept slider touch)
        val vertSlider = com.example.ui.glass.LiquidGlassVerticalSliderView(context)
        cpRoot.addView(vertSlider, android.widget.FrameLayout.LayoutParams(200, 400))
        vertSlider.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(200, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(400, android.view.View.MeasureSpec.EXACTLY)
        )
        vertSlider.layout(100, 300, 300, 700)
        val sDown = android.view.MotionEvent.obtain(10L, 10L, android.view.MotionEvent.ACTION_DOWN, 200f, 500f, 0)
        val sMove = android.view.MotionEvent.obtain(10L, 30L, android.view.MotionEvent.ACTION_MOVE, 200f, 340f, 0)
        assertFalse(cpRoot.onInterceptTouchEvent(sDown))
        assertFalse(cpRoot.onInterceptTouchEvent(sMove))
        sDown.recycle()
        sMove.recycle()
        cpRoot.removeView(vertSlider)

        // Swipe up cleanly inside cpRoot header/safe area -> closes Control Panel
        val swipeDown = android.view.MotionEvent.obtain(100L, 100L, android.view.MotionEvent.ACTION_DOWN, 540f, 120f, 0)
        val swipeMove1 = android.view.MotionEvent.obtain(100L, 120L, android.view.MotionEvent.ACTION_MOVE, 540f, 60f, 0)
        val swipeMove2 = android.view.MotionEvent.obtain(100L, 140L, android.view.MotionEvent.ACTION_MOVE, 540f, -180f, 0)
        val swipeUp = android.view.MotionEvent.obtain(100L, 160L, android.view.MotionEvent.ACTION_UP, 540f, -180f, 0)
        cpRoot.dispatchTouchEvent(swipeDown)
        cpRoot.dispatchTouchEvent(swipeMove1)
        cpRoot.dispatchTouchEvent(swipeMove2)
        cpRoot.dispatchTouchEvent(swipeUp)
        swipeDown.recycle()
        swipeMove1.recycle()
        swipeMove2.recycle()
        swipeUp.recycle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))

        assertFalse(cpCtrl.isPanelOpen())
    }

    @Test
    fun `connectivity tiles use real OS settings launch when restricted and no fake pref overrides remain`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        // Inject legacy override keys into LauncherPreferences; SystemControlRepository init must purge them
        prefs.setNullableBooleanPref(LauncherPreferences.KEY_STATE_WIFI, true)
        prefs.setNullableBooleanPref(LauncherPreferences.KEY_STATE_BT_OVERRIDE, true)
        prefs.setNullableBooleanPref(LauncherPreferences.KEY_STATE_MOBILE_DATA, true)

        com.example.data.SystemControlRepository(context)
        assertEquals(null, prefs.getNullableBooleanPref(LauncherPreferences.KEY_STATE_WIFI))
        assertEquals(null, prefs.getNullableBooleanPref(LauncherPreferences.KEY_STATE_BT_OVERRIDE))
        assertEquals(null, prefs.getNullableBooleanPref(LauncherPreferences.KEY_STATE_MOBILE_DATA))

        // On SDK 35 Wi-Fi toggle is restricted by OS -> single tap must NOT auto-launch Settings.Panel.ACTION_WIFI
        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()
        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController
        cpCtrl.open(initialPage = 0)

        val toggleMethod = com.example.ui.controlpanel.ControlPanelController::class.java.getDeclaredMethod(
            "handleModuleInPlaceToggle",
            com.example.model.ControlModuleType::class.java
        )
        toggleMethod.isAccessible = true
        toggleMethod.invoke(cpCtrl, com.example.model.ControlModuleType.WIFI_PILL)

        val launchedWifi = org.robolectric.Shadows.shadowOf(activity).nextStartedActivity
        org.junit.Assert.assertNotNull(launchedWifi)
    }

    @Test
    fun `edit mode clips viewport keeps badges clear covers full empty slot and sizes quick matrix across 1 2 3 rows`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        // Verify QUICK_MATRIX row spans match 1, 2, 3 rows for sizeTier 0, 1, 2
        val baseMatrix = prefs.controlModules.value.first { it.type == com.example.model.ControlModuleType.QUICK_MATRIX }
        assertEquals(1, baseMatrix.copy(sizeTier = 0).effectiveRowSpan())
        assertEquals(2, baseMatrix.copy(sizeTier = 1).effectiveRowSpan())
        assertEquals(3, baseMatrix.copy(sizeTier = 2).effectiveRowSpan())

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()
        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController
        cpCtrl.open(initialPage = 0)
        cpCtrl.enterEditMode()

        val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.cpModulesRecycler)
        val cpContent = activity.findViewById<android.view.ViewGroup>(R.id.controlPanelContent)
        assertTrue(cpContent.clipChildren)
        assertTrue(recycler.clipChildren)

        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(4000, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 4000)

        val adapter = recycler.adapter as com.example.ui.controlpanel.ControlPanelModulesAdapter

        // Clean liquid glass edit tiles hide redundant floating "Edit" pills across all modules
        val brightPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.BRIGHTNESS_SLIDER)
        val soundPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.SOUND_CIRCLE)
        val wifiPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.WIFI_PILL)

        val brightHolder = recycler.findViewHolderForAdapterPosition(brightPos)!!
        val soundHolder = recycler.findViewHolderForAdapterPosition(soundPos)!!
        val wifiHolder = recycler.findViewHolderForAdapterPosition(wifiPos)!!

        assertEquals(android.view.View.GONE, brightHolder.itemView.findViewById<android.view.View>(R.id.edit_tile_badge).visibility)
        assertEquals(android.view.View.GONE, soundHolder.itemView.findViewById<android.view.View>(R.id.edit_tile_badge).visibility)
        assertEquals(android.view.View.GONE, wifiHolder.itemView.findViewById<android.view.View>(R.id.edit_tile_badge).visibility)

        // Dedicated slider rotate button (↻) anchored beside top|start (-) badge with zero bottom overlap
        val rotateBtn = brightHolder.itemView.findViewById<android.view.View>(R.id.btnSliderRotate)
        val rotateLp = rotateBtn.layoutParams as android.widget.FrameLayout.LayoutParams
        assertEquals(android.view.Gravity.TOP or android.view.Gravity.START, rotateLp.gravity)
        assertEquals(0, rotateLp.bottomMargin)

        // Verify top-left (-) remove badge renders on top (proper z-index & child order) across tiles, cluster, & sliders
        listOf(
            com.example.model.ControlModuleType.WIFI_PILL,
            com.example.model.ControlModuleType.QUICK_MATRIX,
            com.example.model.ControlModuleType.BRIGHTNESS_SLIDER,
            com.example.model.ControlModuleType.VOLUME_SLIDER,
            com.example.model.ControlModuleType.MEDIA_PLAYER,
            com.example.model.ControlModuleType.DND_CIRCLE,
            com.example.model.ControlModuleType.SOUND_CIRCLE
        ).forEach { modType ->
            val pos = adapter.getAdapterPositionForModule(modType)
            assertTrue("Missing module $modType", pos >= 0)
            val holder = recycler.findViewHolderForAdapterPosition(pos)!!
            val root = holder.itemView as android.view.ViewGroup
            val content = root.findViewById<android.view.View>(R.id.edit_tile_content)
            val removeBadge = root.findViewById<android.view.View>(R.id.edit_tile_remove_badge)
            assertEquals(android.view.View.VISIBLE, removeBadge.visibility)
            assertTrue("Expected positive elevation on $modType remove badge", removeBadge.elevation > 0f)
            assertTrue(
                "Expected remove badge drawn in front of content on $modType",
                root.indexOfChild(removeBadge) > root.indexOfChild(content)
            )
            assertTrue("Remove badge should not be clipped left on $modType", removeBadge.left >= 0)
            assertTrue("Remove badge should not be clipped top on $modType", removeBadge.top >= 0)
        }

        // Verify EmptySlot View fills its entire measured cell cleanly with NO '+' placeholder icons
        val emptyPos = adapter.getGridCells().indexOfFirst { it is com.example.ui.controlpanel.ControlGridCell.EmptySlotCell }
        assertTrue(emptyPos >= 0)
        val emptyView = recycler.findViewHolderForAdapterPosition(emptyPos)!!.itemView as android.view.ViewGroup
        assertEquals(0, emptyView.childCount)
        val emptyLp = emptyView.layoutParams as android.view.ViewGroup.MarginLayoutParams
        assertEquals(0, emptyLp.leftMargin)
        assertEquals(0, emptyLp.topMargin)
        assertEquals(0, emptyLp.rightMargin)
        assertEquals(0, emptyLp.bottomMargin)
    }

    @Test
    fun `main activity and system observers register receivers and query network state safely on sdk 35`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sysCtrl = com.example.data.SystemControlRepository(context)
        val notifRepo = com.example.data.NotificationCenterRepository(context, sysCtrl)

        // Verify least-privilege network/Wi-Fi queries succeed without READ_PHONE_STATE or ACCESS_FINE_LOCATION
        val badge = notifRepo.getNetworkBadgeLabel()
        assertTrue(badge.isNotBlank())
        val wifiDetail = sysCtrl.getWifiDetailInfo()
        assertTrue(wifiDetail.availableNetworks.size <= 6)
        assertFalse(sysCtrl.isHotspotEnabled())

        // Verify MainActivity onStart/onStop and DynamicIslandSystemObserver start/stop work cleanly on SDK 35
        val controller = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).create().start().resume()
        controller.pause().stop().destroy()

        val observer = com.example.ui.island.DynamicIslandSystemObserver(
            context = context,
            systemControl = sysCtrl,
            configProvider = { com.example.model.DynamicIslandConfig() },
            onEvent = { _, _ -> },
            onRemoveEvent = { _ -> }
        )
        observer.start()
        observer.stop()
    }

    @Test
    fun `control panel interactive pull-down tracks progress uses soft scrim and edit header reset works cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val rootContainer = activity.findViewById<android.widget.FrameLayout>(R.id.rootContainer)
        rootContainer.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        rootContainer.layout(0, 0, 1080, 2400)

        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController

        val cpRoot = activity.findViewById<android.view.View>(R.id.controlPanelInclude)
        val backdropScrim = activity.findViewById<android.view.View>(R.id.backdropScrim)
        val chrome = activity.findViewById<android.view.View>(R.id.cpOverlayChromeContainer)

        // 1. Begin interactive pull-down -> scrub halfway -> cancel cleanly
        cpCtrl.beginInteractivePullDown(initialPage = 0)
        assertTrue(cpCtrl.isInteractivePullActive())
        assertEquals(android.view.View.VISIBLE, cpRoot.visibility)
        cpCtrl.updateInteractivePullDown(260f)
        assertTrue(chrome.scaleX < 1f)
        assertTrue(cpRoot.translationY < 0f)
        assertEquals(android.view.View.VISIBLE, backdropScrim.visibility)

        cpCtrl.finishInteractivePullDown(velocityY = 0f, commitOpen = false)
        assertFalse(cpCtrl.isInteractivePullActive())
        assertFalse(cpCtrl.isPanelOpen())
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(300))

        // 2. Pull down & commit open -> soft scrim keeps home glow softly visible (< 0x40 alpha)
        cpCtrl.beginInteractivePullDown(initialPage = 0)
        cpCtrl.updateInteractivePullDown(480f)
        cpCtrl.finishInteractivePullDown(velocityY = 900f, commitOpen = true)
        assertTrue(cpCtrl.isPanelOpen())
        val scrimColor = (backdropScrim.background as? android.graphics.drawable.ColorDrawable)?.color ?: 0
        assertTrue(android.graphics.Color.alpha(scrimColor) in 1..0x3F)

        // 3. Edit header Reset restores defaults directly and Add Picker Done dismisses cleanly
        cpCtrl.enterEditMode()
        val initialEnabled = prefs.controlModules.value.count { it.enabled }
        val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.cpModulesRecycler)
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 2400)
        recycler.findViewHolderForAdapterPosition(0)!!
            .itemView.findViewById<android.view.View>(R.id.edit_tile_remove_badge).performClick()
        assertEquals(initialEnabled - 1, prefs.controlModules.value.count { it.enabled })

        activity.findViewById<android.view.View>(R.id.btnCpEditReset).performClick()
        assertEquals(initialEnabled, prefs.controlModules.value.count { it.enabled })

        activity.findViewById<android.view.View>(R.id.btnCpAddControl).performClick()
        val addOverlay = activity.findViewById<android.view.View>(R.id.cpAddControlOverlay)
        assertEquals(android.view.View.VISIBLE, addOverlay.visibility)
        activity.findViewById<android.view.View>(R.id.btnDoneAddControl).performClick()
        assertEquals(android.view.View.GONE, addOverlay.visibility)
    }

    @Test
    fun `edit mode pills sliders media fill cell bounds without dead space and quick matrix tiles show remove badges`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        // Verify 1-row pill effectiveRowSpan stays 1 even when sizeTier >= 1, and snapped size stays 1-row
        val wifiDefault = prefs.controlModules.value.first { it.type == com.example.model.ControlModuleType.WIFI_PILL }
        assertEquals(1, wifiDefault.copy(sizeTier = 1).effectiveRowSpan())
        assertEquals(1, wifiDefault.copy(sizeTier = 2).effectiveRowSpan())
        val pillSnap = com.example.ui.controlpanel.ControlPanelResizeHelper.computeSnappedSize(
            module = wifiDefault,
            liveWidthPx = 620f,
            liveHeightPx = 320f,
            colWidthPx = 250f,
            unitRowHeightPx = 100f,
            dxPx = 120f,
            dyPx = 220f,
            wasTap = false
        )
        assertEquals(0, pillSnap.second)

        // Verify default Quick Matrix tiles & Privacy Display / Smart View / Nearby Devices / SmartThings utility pills
        val activeMatrixTypes = prefs.controlTiles.value.filter { it.enabled }.map { it.type }
        assertEquals(
            listOf(
                com.example.model.ControlTileType.LOCK_SCREEN,
                com.example.model.ControlTileType.QUICK_AIRPLANE,
                com.example.model.ControlTileType.QUICK_FLASHLIGHT,
                com.example.model.ControlTileType.QUICK_MOBILE_DATA,
                com.example.model.ControlTileType.QUICK_HOTSPOT,
                com.example.model.ControlTileType.BATTERY_SAVER,
                com.example.model.ControlTileType.QUICK_LOCATION,
                com.example.model.ControlTileType.CAST
            ),
            activeMatrixTypes
        )

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()
        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController
        cpCtrl.open(initialPage = 0)
        cpCtrl.enterEditMode()

        val recycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.cpModulesRecycler)
        recycler.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(4000, android.view.View.MeasureSpec.EXACTLY)
        )
        recycler.layout(0, 0, 1080, 4000)

        val adapter = recycler.adapter as com.example.ui.controlpanel.ControlPanelModulesAdapter

        // Verify 1-row pills fill 100% of edit_tile_content height & idle glass overlay is hidden (no double box)
        listOf(
            com.example.model.ControlModuleType.WIFI_PILL,
            com.example.model.ControlModuleType.BLUETOOTH_PILL,
            com.example.model.ControlModuleType.PRIVACY_DISPLAY_PILL,
            com.example.model.ControlModuleType.SMART_VIEW_PILL,
            com.example.model.ControlModuleType.NEARBY_DEVICES_PILL,
            com.example.model.ControlModuleType.SMART_THINGS_PILL,
            com.example.model.ControlModuleType.MOBILE_DATA_PILL,
            com.example.model.ControlModuleType.HOTSPOT_PILL
        ).forEach { pillType ->
            val pos = adapter.getAdapterPositionForModule(pillType)
            assertTrue("Missing pill $pillType", pos >= 0)
            val holder = recycler.findViewHolderForAdapterPosition(pos)!!
            val content = holder.itemView.findViewById<android.view.View>(R.id.edit_tile_content)
            val overlay = holder.itemView.findViewById<android.view.View>(R.id.edit_tile_glass_overlay)
            val card = holder.itemView.findViewById<android.view.View>(R.id.modulePillCard)
            assertEquals("Idle double-border overlay should be transparent on $pillType", 0f, overlay.alpha)
            assertTrue(content.height > 0)
            assertEquals("Pill card height must fill cell height cleanly on $pillType", content.height, card.height)
        }

        // Verify horizontal Brightness slider fills edit_tile_content height cleanly
        val brightPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.BRIGHTNESS_SLIDER)
        val brightHolder = recycler.findViewHolderForAdapterPosition(brightPos)!!
        val brightContent = brightHolder.itemView.findViewById<android.view.View>(R.id.edit_tile_content)
        val brightHoriz = brightHolder.itemView.findViewById<android.view.View>(R.id.moduleHorizontalSlider)
        assertEquals(brightContent.height, brightHoriz.height)

        // Verify Media Player defaults to 4x1 inline pill ("Play last song") filling cell height
        val mediaPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.MEDIA_PLAYER)
        val mediaHolder = recycler.findViewHolderForAdapterPosition(mediaPos)!!
        val mediaContent = mediaHolder.itemView.findViewById<android.view.View>(R.id.edit_tile_content)
        val mediaCard = mediaHolder.itemView.findViewById<android.view.View>(R.id.moduleMediaCard)
        val mediaPillTitle = mediaHolder.itemView.findViewById<android.widget.TextView>(R.id.mediaPillTitle)
        assertEquals(mediaContent.height, mediaCard.height)
        assertEquals(context.getString(R.string.cp_play_last_song), mediaPillTitle.text.toString())

        // Verify Quick Matrix tiles display top-left (-) remove badges in Edit Mode and tapping removes the tile
        val matrixPos = adapter.getAdapterPositionForModule(com.example.model.ControlModuleType.QUICK_MATRIX)
        val matrixHolder = recycler.findViewHolderForAdapterPosition(matrixPos)!!
        val matrixRv = matrixHolder.itemView.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.moduleMatrixRecycler)
        matrixRv.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1000, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(400, android.view.View.MeasureSpec.EXACTLY)
        )
        matrixRv.layout(0, 0, 1000, 400)
        val firstMatrixTile = matrixRv.findViewHolderForAdapterPosition(0)!!
        val tileRemoveBtn = firstMatrixTile.itemView.findViewById<android.view.View>(R.id.btnTileRemove)
        assertEquals(android.view.View.VISIBLE, tileRemoveBtn.visibility)
        val countBefore = prefs.controlTiles.value.count { it.enabled }
        tileRemoveBtn.performClick()
        assertEquals(countBefore - 1, prefs.controlTiles.value.count { it.enabled })
    }

    @Test
    fun `liquid glass clock view scales renders cleanly and layout prefs persist`() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        val context = android.view.ContextThemeWrapper(appContext, R.style.Theme_GlassHome)
        val prefs = LauncherPreferences.getInstance(appContext)
        prefs.resetAllToDefaults()

        val clockView = com.example.ui.home.LiquidGlassClockView(context)
        clockView.text = "7:34"
        clockView.setClockScale(1.30f)
        assertEquals(1.30f, clockView.getClockScale(), 0.01f)
        clockView.setClockScale(3.0f)
        assertEquals(1.55f, clockView.getClockScale(), 0.01f)

        clockView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(800, android.view.View.MeasureSpec.AT_MOST),
            android.view.View.MeasureSpec.makeMeasureSpec(600, android.view.View.MeasureSpec.AT_MOST)
        )
        clockView.layout(0, 0, clockView.measuredWidth, clockView.measuredHeight)
        val bmp = android.graphics.Bitmap.createBitmap(
            clockView.measuredWidth.coerceAtLeast(100),
            clockView.measuredHeight.coerceAtLeast(100),
            android.graphics.Bitmap.Config.ARGB_8888
        )
        clockView.draw(android.graphics.Canvas(bmp))
        assertFalse(bmp.isRecycled)

        prefs.updateLayoutConfig {
            it.copy(homeClockScale = 1.24f, showHomeClockWidget = false, showHomeWidgets = false)
        }
        val stored = prefs.layoutConfig.value
        assertEquals(1.24f, stored.homeClockScale, 0.01f)
        assertFalse(stored.showHomeClockWidget)
        assertFalse(stored.showHomeWidgets)

        val theme = GlassThemeConfig()
        val drawables = listOf(
            com.example.ui.glass.LiquidGlassSurfaceHelper.createEditSelectionFrameDrawable(context),
            com.example.ui.glass.LiquidGlassSurfaceHelper.createDrawerFrostDrawable(context, theme),
            com.example.ui.glass.LiquidGlassSurfaceHelper.createLiquidGlassContextMenuDrawable(context, theme),
            com.example.ui.glass.LiquidGlassSurfaceHelper.createAppVaultCardDrawable(context, theme)
        )
        val dCanvas = android.graphics.Canvas(bmp)
        drawables.forEach { d ->
            d.setBounds(0, 0, bmp.width, bmp.height)
            d.draw(dCanvas)
        }
        assertFalse(bmp.isRecycled)
    }

    @Test
    fun `home edit mode shows minus badges removes from home only and restores on exit`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val homeTopEditBar = activity.findViewById<android.view.View>(R.id.homeEditTopBar)
        val homeBottomEditBar = activity.findViewById<android.view.View>(R.id.homeEditBottomBar)
        val clockEditOverlay = activity.findViewById<android.view.View>(R.id.clockEditFrameOverlay)
        val clockResizeHandle = activity.findViewById<android.view.View>(R.id.clockResizeHandle)

        assertEquals(android.view.View.GONE, homeTopEditBar.visibility)
        assertEquals(android.view.View.GONE, homeBottomEditBar.visibility)
        assertEquals(android.view.View.GONE, clockEditOverlay.visibility)

        activity.enterHomeEditMode()
        assertEquals(android.view.View.VISIBLE, homeTopEditBar.visibility)
        assertEquals(android.view.View.VISIBLE, homeBottomEditBar.visibility)
        assertEquals(android.view.View.VISIBLE, clockEditOverlay.visibility)
        assertEquals(android.view.View.VISIBLE, clockResizeHandle.visibility)

        prefs.addToHome("com.glasshome.miniapp.calculator")
        assertTrue("com.glasshome.miniapp.calculator" in prefs.homePackages.value)
        assertTrue(prefs.removeFromHome("com.glasshome.miniapp.calculator"))
        assertFalse("com.glasshome.miniapp.calculator" in prefs.homePackages.value)

        activity.findViewById<android.view.View>(R.id.btnHomeEditDone).performClick()
        assertEquals(android.view.View.GONE, homeTopEditBar.visibility)
        assertEquals(android.view.View.GONE, homeBottomEditBar.visibility)
    }

    @Test
    fun `app drawer uses light translucent backdrop and quick menu handles app hide lock and widget actions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        // 1. Opening App Drawer uses soft translucent scrim (not heavy 0x99 opaque black)
        activity.findViewById<android.view.View>(R.id.btnHomeSearchPill).performClick()
        val scrim = activity.findViewById<android.view.View>(R.id.backdropScrim)
        val scrimColor = (scrim.background as? android.graphics.drawable.ColorDrawable)?.color ?: 0
        assertEquals(0x16091224, scrimColor)

        // 2. Context Menu App Mode: Hide App & Lock App toggles state
        val menuField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("appQuickMenuController")
        menuField.isAccessible = true
        val menuCtrl = menuField.get(activity) as com.example.ui.popup.AppQuickActionMenuController

        val sampleApp = AppItem(
            packageName = "com.glasshome.miniapp.calculator",
            activityName = "CALCULATOR",
            label = "Glass Calc",
            icon = null,
            miniAppType = MiniAppType.CALCULATOR
        )
        menuCtrl.showForAnchor(
            sampleApp,
            activity.findViewById(R.id.btnHomeSearchPill),
            isDrawerSource = true
        )
        assertTrue(menuCtrl.isMenuOpen())
        assertEquals(
            android.view.View.VISIBLE,
            activity.findViewById<android.view.View>(R.id.quickMenuAppRowsGroup).visibility
        )
        assertEquals(
            android.view.View.GONE,
            activity.findViewById<android.view.View>(R.id.quickMenuWidgetRowsGroup).visibility
        )

        activity.findViewById<android.view.View>(R.id.btnQuickMenuHide).performClick()
        assertTrue("com.glasshome.miniapp.calculator" in prefs.hiddenPackages.value)

        menuCtrl.showForAnchor(
            sampleApp,
            activity.findViewById(R.id.btnHomeSearchPill),
            isDrawerSource = true
        )
        activity.findViewById<android.view.View>(R.id.btnQuickMenuLock).performClick()
        assertTrue("com.glasshome.miniapp.calculator" in prefs.lockedPackages.value)

        // 3. Context Menu Widget Mode: Remove Widget updates layout config
        menuCtrl.showForWidget(
            com.example.ui.popup.HomeWidgetKind.WEATHER,
            "Weather",
            activity.findViewById(R.id.frostedWeatherWidget)
        )
        assertEquals(
            android.view.View.VISIBLE,
            activity.findViewById<android.view.View>(R.id.quickMenuWidgetRowsGroup).visibility
        )
        activity.findViewById<android.view.View>(R.id.btnWidgetMenuRemove).performClick()
        assertFalse(prefs.layoutConfig.value.showHomeWidgets)
    }

    @Test
    fun `app vault opens filters categories and closes via back navigation`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val vaultField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("appVaultController")
        vaultField.isAccessible = true
        val vaultCtrl = vaultField.get(activity) as com.example.ui.vault.AppVaultController

        val sampleApps = listOf(
            AppItem("com.google.android.calculator", "Calc", "Calculator", null),
            AppItem("com.google.android.keep", "Notes", "Keep Notes", null),
            AppItem("com.android.camera2", "Camera", "Camera", null),
            AppItem("com.google.android.dialer", "Dialer", "Phone", null),
            AppItem("com.android.chrome", "Browser", "Chrome", null)
        )
        vaultCtrl.updateApps(sampleApps)
        vaultCtrl.open()
        assertTrue(vaultCtrl.isOpen())

        val vaultRoot = activity.findViewById<android.view.View>(R.id.appVaultInclude)
        val catRecycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.appVaultRecycler)
        val expandedRecycler = activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.appVaultExpandedAppsRecycler)
        val searchInput = activity.findViewById<android.widget.EditText>(R.id.appVaultSearchInput)

        assertEquals(android.view.View.VISIBLE, vaultRoot.visibility)
        assertEquals(android.view.View.VISIBLE, catRecycler.visibility)
        assertTrue((catRecycler.adapter?.itemCount ?: 0) >= 4)

        searchInput.setText("Calc")
        assertEquals(android.view.View.VISIBLE, expandedRecycler.visibility)
        assertEquals(1, expandedRecycler.adapter?.itemCount)

        // First back clears search query, second back closes App Vault
        assertTrue(vaultCtrl.handleBackPressed())
        assertTrue(vaultCtrl.isOpen())
        assertEquals("", searchInput.text.toString())
        assertTrue(vaultCtrl.handleBackPressed())
        assertFalse(vaultCtrl.isOpen())
    }

    @Test
    fun `edit mode blocks workspace swipe down to control panel while horizontal swipe opens app vault`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val cpField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpField.isAccessible = true
        val cpCtrl = cpField.get(activity) as com.example.ui.controlpanel.ControlPanelController

        val vaultField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("appVaultController")
        vaultField.isAccessible = true
        val vaultCtrl = vaultField.get(activity) as com.example.ui.vault.AppVaultController

        val rootContainer = activity.findViewById<android.widget.FrameLayout>(R.id.rootContainer)
        rootContainer.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        rootContainer.layout(0, 0, 1080, 2400)

        // Enter edit mode directly via internal launcher helper
        activity.enterHomeEditMode(true)

        // Simulate downward workspace swipe in edit mode -> must NOT open Control Panel
        val now = android.os.SystemClock.uptimeMillis()
        val down = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, 540f, 700f, 0)
        val move = android.view.MotionEvent.obtain(now, now + 60, android.view.MotionEvent.ACTION_MOVE, 540f, 1100f, 0)
        val up = android.view.MotionEvent.obtain(now, now + 100, android.view.MotionEvent.ACTION_UP, 540f, 1100f, 0)
        activity.dispatchTouchEvent(down)
        activity.dispatchTouchEvent(move)
        activity.dispatchTouchEvent(up)
        down.recycle()
        move.recycle()
        up.recycle()
        assertFalse(cpCtrl.isPanelOpen())

        // Exit edit mode, then swipe right on workspace -> must open App Vault
        activity.exitHomeEditMode()

        val t2 = android.os.SystemClock.uptimeMillis()
        val hDown = android.view.MotionEvent.obtain(t2, t2, android.view.MotionEvent.ACTION_DOWN, 120f, 800f, 0)
        val hMove = android.view.MotionEvent.obtain(t2, t2 + 40, android.view.MotionEvent.ACTION_MOVE, 360f, 808f, 0)
        val hUp = android.view.MotionEvent.obtain(t2, t2 + 80, android.view.MotionEvent.ACTION_UP, 420f, 810f, 0)
        activity.dispatchTouchEvent(hDown)
        activity.dispatchTouchEvent(hMove)
        activity.dispatchTouchEvent(hUp)
        hDown.recycle()
        hMove.recycle()
        hUp.recycle()
        assertTrue(vaultCtrl.isOpen())
    }

    @Test
    fun `quick menu shows crisp anchor mirror triggers blur callback and hides on immediate close`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val qmField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("appQuickMenuController")
        qmField.isAccessible = true
        val qmCtrl = qmField.get(activity) as com.example.ui.popup.AppQuickActionMenuController

        val anchor = android.widget.FrameLayout(context).apply {
            layoutParams = android.view.ViewGroup.LayoutParams(120, 120)
        }
        val item = AppItem("com.whatsapp", "Main", "WhatsApp", null)
        prefs.addToHome(item.packageName)
        qmCtrl.showForAnchor(item, anchor, isDrawerSource = false)
        assertTrue(qmCtrl.isMenuOpen())
        assertEquals(android.view.View.VISIBLE, activity.findViewById<android.view.View>(R.id.appQuickMenuInclude).visibility)
        assertEquals(android.view.View.VISIBLE, activity.findViewById<android.view.View>(R.id.quickMenuWidgetSizeRow).visibility)

        qmCtrl.close(immediate = true)
        assertFalse(qmCtrl.isMenuOpen())
        assertEquals(android.view.View.GONE, activity.findViewById<android.view.View>(R.id.appQuickMenuInclude).visibility)
        assertEquals(1f, anchor.alpha, 0.01f)
    }

    @Test
    fun `sleep timer bridge updates countdown emits notification card and cancels cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val sysCtrl = com.example.data.SystemControlRepository(context)
        sysCtrl.startSleepTimer(15, pauseMediaOnEnd = true, dimScreenOnEnd = true)
        val started = sysCtrl.sleepTimerState.value
        assertTrue(started.isRunning)
        assertEquals(15, started.durationMinutes)
        assertTrue(started.remainingSeconds in 895..900)
        assertTrue(sysCtrl.formatSleepTimerRemaining().contains(":"))

        val notifRepo = com.example.data.NotificationCenterRepository(context, sysCtrl)
        val cards = notifRepo.loadNotifications()
        assertTrue(cards.any { it.key == com.example.data.NotificationCenterRepository.KEY_STATUS_SLEEP_TIMER })

        sysCtrl.cancelSleepTimer()
        val cancelled = sysCtrl.sleepTimerState.value
        assertFalse(cancelled.isRunning)
        assertEquals(0L, cancelled.remainingSeconds)
    }

    @Test
    fun `phase 7 resizable app widget tile persists size and shortcut slots across spans`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val whatsapp = AppItem("com.whatsapp", "Main", "WhatsApp", null)
        prefs.setAppWidgetSize(whatsapp.packageName, com.example.model.AppWidgetSizePreset.SIZE_3X1)
        prefs.assignAppWidgetShortcut(whatsapp.packageName, slotIndex = 0, actionId = "wa_camera")
        prefs.assignAppWidgetShortcut(whatsapp.packageName, slotIndex = 1, actionId = "wa_meta_ai")

        val saved = prefs.appWidgetConfigs.value[whatsapp.packageName]
        assertTrue(saved != null)
        assertEquals(com.example.model.AppWidgetSizePreset.SIZE_3X1, saved!!.sizePreset)
        assertEquals("wa_camera", saved.slotActionIds[0])
        assertEquals("wa_meta_ai", saved.slotActionIds[1])

        val adapter = com.example.ui.launcher.AppGridAdapter(
            isDockMode = false,
            onAppClick = { _, _ -> },
            onAppLongClick = { _, _ -> }
        )
        adapter.submitList(listOf(whatsapp))
        adapter.updateAppWidgetConfigs(prefs.appWidgetConfigs.value, whatsapp.packageName)

        assertEquals(3, adapter.getColumnSpanAt(0, 4))
        assertEquals(1, adapter.getItemViewType(0))

        adapter.setActiveResizingPackage(null)
        prefs.setAppWidgetSize(whatsapp.packageName, com.example.model.AppWidgetSizePreset.SIZE_1X1)
        adapter.updateAppWidgetConfigs(prefs.appWidgetConfigs.value, null)
        assertEquals(1, adapter.getColumnSpanAt(0, 4))
        assertEquals(0, adapter.getItemViewType(0))
    }

    @Test
    fun `fingerprint safe zone placement clamps strictly between clock bottom and bottom shortcuts`() {
        val extremeTopLeft = com.example.model.LockFingerprintPlacementMath.computeClampedCenterPx(
            containerWidthPx = 1080f,
            containerHeightPx = 2400f,
            clockBottomPx = 680f,
            bottomBarTopPx = 2160f,
            scannerWidthPx = 260f,
            scannerHeightPx = 240f,
            normX = -2.5f,
            normY = -1.8f,
            horizontalPaddingPx = 40f,
            topGapPx = 24f,
            bottomGapPx = 20f
        )
        assertTrue(extremeTopLeft.centerY - 120f >= 680f + 24f)
        assertTrue(extremeTopLeft.centerX - 130f >= 40f)

        val extremeBottomRight = com.example.model.LockFingerprintPlacementMath.computeClampedCenterPx(
            containerWidthPx = 1080f,
            containerHeightPx = 2400f,
            clockBottomPx = 680f,
            bottomBarTopPx = 2160f,
            scannerWidthPx = 260f,
            scannerHeightPx = 240f,
            normX = 3.0f,
            normY = 2.5f,
            horizontalPaddingPx = 40f,
            topGapPx = 24f,
            bottomGapPx = 20f
        )
        assertTrue(extremeBottomRight.centerY + 120f <= 2160f - 20f)
        assertTrue(extremeBottomRight.centerX + 130f <= 1080f - 40f)
    }

    @Test
    fun `blue silk wave preset renders 3 depth layers and settings controls placement plus edit toggle`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val layers = com.example.ui.glass.WallpaperRenderer.generateLayeredPreset(
            com.example.model.WallpaperPreset.BLUE_SILK_WAVE,
            240,
            480
        )
        assertEquals(240, layers.farLayer.width)
        assertEquals(480, layers.foreLayer.height)
        assertEquals(0, Color.alpha(layers.foreLayer.getPixel(120, 20)))

        val bioStatus = com.example.ui.lockscreen.LockBiometricBridge.queryStatus(context)
        assertTrue(bioStatus.description.isNotBlank())

        val intent = android.content.Intent(
            context,
            com.example.ui.settings.LauncherSettingsDetailActivity::class.java
        ).putExtra(
            com.example.ui.settings.LauncherSettingsDetailActivity.EXTRA_SECTION,
            com.example.ui.settings.LauncherSettingsDetailActivity.SECTION_FINGERPRINT
        )
        val detailActivity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.settings.LauncherSettingsDetailActivity::class.java,
            intent
        ).setup().get()

        val swEditOnLock = detailActivity.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.switchEditOnLockScreen
        )
        val swBioBridge = detailActivity.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(
            R.id.switchSystemBiometricBridge
        )
        val chipLeft = detailActivity.findViewById<com.google.android.material.chip.Chip>(
            R.id.chipFpPlaceLeft
        )
        val padView = detailActivity.findViewById<com.example.ui.fingerprint.FingerprintPlacementPadView>(
            R.id.fpPlacementPad
        )

        assertTrue(swEditOnLock.isChecked)
        assertTrue(swBioBridge.isChecked)
        swEditOnLock.isChecked = false
        swBioBridge.isChecked = false
        chipLeft.performClick()

        val updated = prefs.fingerprintLockConfig.value
        assertFalse(updated.editLockScreenEnabled)
        assertFalse(updated.useSystemBiometricPrompt)
        assertEquals(com.example.model.FingerprintPlacementPreset.LEFT_LOWER, updated.placementPreset)
        assertEquals(0.24f, updated.placementNormX, 0.01f)

        padView.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(600, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(400, android.view.View.MeasureSpec.EXACTLY)
        )
        padView.layout(0, 0, 600, 400)
        padView.draw(
            android.graphics.Canvas(
                android.graphics.Bitmap.createBitmap(600, 400, android.graphics.Bitmap.Config.ARGB_8888)
            )
        )
    }

    @Test
    fun `lock screen editor obeys toggle supports collections plus customize sheet minus badges and smooth unlock`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val rootContainer = activity.findViewById<android.widget.FrameLayout>(R.id.rootContainer)
        rootContainer.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        rootContainer.layout(0, 0, 1080, 2400)

        val lockCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("lockScreenController")
        lockCtrlField.isAccessible = true
        val lockCtrl = lockCtrlField.get(activity) as com.example.ui.lockscreen.LockScreenController

        lockCtrl.showLockScreen(animated = false)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        // Gate check: when editLockScreenEnabled is false, enterCollectionsEditor returns false & stays hidden
        prefs.updateFingerprintLockConfig { it.copy(editLockScreenEnabled = false) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(lockCtrl.enterCollectionsEditor())
        assertEquals(
            android.view.View.GONE,
            activity.findViewById<android.view.View>(R.id.lockCollectionsOverlay).visibility
        )

        // Enable editing -> opens Collections Carousel
        prefs.updateFingerprintLockConfig { it.copy(editLockScreenEnabled = true) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(lockCtrl.enterCollectionsEditor())
        assertTrue(lockCtrl.isInEditMode())
        assertEquals(
            android.view.View.VISIBLE,
            activity.findViewById<android.view.View>(R.id.lockCollectionsOverlay).visibility
        )

        // Tap '+' to add a new Collection preset
        val initialCount = prefs.lockCollections.value.size
        activity.findViewById<android.view.View>(R.id.btnLockAddCollection).performClick()
        assertEquals(initialCount + 1, prefs.lockCollections.value.size)

        // Tap Customize -> shows Cancel/Done, Font & Color Sheet, and '-' shortcut remove badges
        activity.findViewById<android.view.View>(R.id.btnLockCustomize).performClick()
        assertEquals(
            android.view.View.VISIBLE,
            activity.findViewById<android.view.View>(R.id.lockCustomizeTopBar).visibility
        )
        assertEquals(
            android.view.View.VISIBLE,
            activity.findViewById<android.view.View>(R.id.lockFontColorSheet).visibility
        )
        val badgeFlashlight = activity.findViewById<android.view.View>(R.id.badgeRemoveLockFlashlight)
        assertEquals(android.view.View.VISIBLE, badgeFlashlight.visibility)

        // Remove flashlight shortcut via '-' badge, pick Serif font & Solid style, shrink clock to compact pill
        badgeFlashlight.performClick()
        activity.findViewById<android.view.View>(R.id.cardLockFontSerif).performClick()
        activity.findViewById<android.view.View>(R.id.tabLockClockSolid).performClick()
        val sizeSlider = activity.findViewById<com.example.ui.glass.LiquidGlassRulerSlider>(R.id.sliderLockClockSize)
        sizeSlider.value = 0.50f
        // Invoke Done to persist customized preset
        activity.findViewById<android.view.View>(R.id.btnLockEditDone).performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val savedPreset = prefs.getActiveLockCollection()
        assertFalse(savedPreset.showFlashlight)
        assertEquals(com.example.model.LockClockFontPreset.SERIF, savedPreset.clockFont)
        assertEquals(com.example.model.LockClockStyle.SOLID, savedPreset.clockStyle)

        // Unlock cleanly to Home
        lockCtrl.unlockToHome(animated = true)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400))
        assertFalse(lockCtrl.isLocked())
        assertEquals(
            android.view.View.GONE,
            activity.findViewById<android.view.View>(R.id.lockScreenInclude).visibility
        )
    }

    @Test
    fun `auxiliary home pages persist cleanly while leaving page 0 untouched`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        prefs.addToHome("com.example.alpha")
        val page1 = prefs.addHomeExtraPage()
        assertEquals(1, page1)
        assertEquals(1, prefs.homeExtraPages.value.size)

        prefs.addPackageToHomePage(1, "com.example.beta")
        assertEquals(listOf("com.example.alpha"), prefs.homePackages.value)
        assertEquals(listOf("com.example.beta"), prefs.getPackagesForHomePage(1))

        prefs.removePackageFromHomePage(1, "com.example.beta")
        assertTrue(prefs.getPackagesForHomePage(1).isEmpty())
        assertTrue(prefs.removeHomeExtraPage(1))
        assertTrue(prefs.homeExtraPages.value.isEmpty())
        assertEquals(listOf("com.example.alpha"), prefs.homePackages.value)
    }

    @Test
    fun `app drawer spotlight keeps all apps in place supports zero match letter and clears on release`() {
        val adapter = com.example.ui.launcher.AppGridAdapter(
            isDockMode = false,
            allowEditRemove = false,
            onAppClick = { _, _ -> },
            onAppLongClick = { _, _ -> }
        )
        val apps = listOf(
            com.example.model.AppItem("com.a.cam", "Main", "Camera", null),
            com.example.model.AppItem("com.a.calc", "Main", "Calculator", null),
            com.example.model.AppItem("com.a.mail", "Main", "Mail", null)
        )
        adapter.submitList(apps)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        adapter.setSpotlightLetter('C')
        assertEquals('C', adapter.getSpotlightLetter())
        assertEquals(0, adapter.getFirstIndexForLetter('C'))
        assertEquals(3, adapter.itemCount)

        // Zero-match letter rule: Y matches no app -> -1, list stays intact
        adapter.setSpotlightLetter('Y')
        assertEquals('Y', adapter.getSpotlightLetter())
        assertEquals(-1, adapter.getFirstIndexForLetter('Y'))
        assertEquals(3, adapter.itemCount)

        // Release resets spotlight to null immediately
        adapter.setSpotlightLetter(null)
        assertEquals(null, adapter.getSpotlightLetter())
        assertEquals(3, adapter.itemCount)
    }

    @Test
    fun `live notification dismiss clears listener flow without locking key in local dismissed list`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sysCtrl = com.example.data.SystemControlRepository(context)
        val repo = com.example.data.NotificationCenterRepository(context, sysCtrl)

        val liveItem = com.example.model.GlassNotificationItem(
            key = "0|com.chat.app|42|null|1001",
            packageName = "com.chat.app",
            appName = "Chat",
            title = "Alex",
            summary = "Hey there",
            timestampMs = System.currentTimeMillis(),
            badgeCount = 1,
            isLiveSystemNotification = true,
            isDismissible = true
        )
        val dismissedField = com.example.data.NotificationCenterRepository::class.java
            .getDeclaredMethod("getDismissedKeys")
        dismissedField.isAccessible = true

        repo.dismissNotification(liveItem)
        @Suppress("UNCHECKED_CAST")
        val dismissed = dismissedField.invoke(repo) as Set<String>
        assertFalse(liveItem.key in dismissed)
    }

    @Test
    fun `floating popup launch bounds and resize helper strictly lock 16 9 aspect ratio`() {
        val ratio = PopupLaunchEngine.resolveFloatingAspectRatio()
        assertEquals(16f / 9f, ratio, 0.005f)

        val bounds = PopupLaunchEngine.calculatePopupBounds(
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            density = 3f,
            sizePreset = PopupSizePreset.MEDIUM,
            anchorCorner = PopupAnchorCorner.CENTER
        )
        val actualRatio = bounds.width().toFloat() / bounds.height().toFloat()
        assertEquals(ratio, actualRatio, 0.01f)

        // Skewed drag delta (wide drag vs short height) must still preserve ratio uniformly
        val (lockedW, lockedH) = PopupLaunchEngine.calculateAspectLockedSize(
            requestedWidth = 900,
            requestedHeight = 1000,
            aspectRatio = ratio,
            minWidth = 360,
            minHeight = 600,
            maxWidth = 980,
            maxHeight = 2000
        )
        assertEquals(ratio, lockedW.toFloat() / lockedH.toFloat(), 0.01f)
        assertTrue(lockedW in 360..980)
        assertTrue(lockedH in 300..2000)
    }

    @Test
    fun `liquid glass quick menu uses borderless rows soft coral destructive label and dismisses on outside tap`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        val qmField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("appQuickMenuController")
        qmField.isAccessible = true
        val qmCtrl = qmField.get(activity) as com.example.ui.popup.AppQuickActionMenuController

        val item = AppItem("com.whatsapp", "Main", "WhatsApp", null)
        prefs.addToHome(item.packageName)
        qmCtrl.showForAnchor(item, activity.findViewById(R.id.btnHomeSearchPill), isDrawerSource = false)
        assertTrue(qmCtrl.isMenuOpen())

        // Destructive label uses soft coral/red (#FF6B6B)
        val removeLabel = activity.findViewById<android.widget.TextView>(R.id.tvQuickMenuRemoveLabel)
        assertEquals(0xFFFF6B6B.toInt(), removeLabel.currentTextColor)

        // Tapping outside overlay dismisses cleanly
        activity.findViewById<android.view.View>(R.id.appQuickMenuInclude).performClick()
        assertFalse(qmCtrl.isMenuOpen())
    }

    @Test
    fun `home app adapter splits hold release menu from hold drag move`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var menuOpened = false
        var dragStarted = false
        val item = AppItem("com.example.demo", "Main", "Demo", null)

        val adapter = com.example.ui.launcher.AppGridAdapter(
            isDockMode = false,
            allowEditRemove = true,
            onAppClick = { _, _ -> },
            onAppLongClick = { _, _ -> menuOpened = true },
            onItemStartDrag = { _, _, _ -> dragStarted = true },
            deferLongClickUntilRelease = true
        )
        adapter.submitList(listOf(item))

        val parent = android.widget.FrameLayout(context)
        val holder = adapter.onCreateViewHolder(parent, 0)
        adapter.onBindViewHolder(holder, 0)
        val root = holder.itemView

        // Case 1: Hold & Release without moving past threshold -> opens context menu only
        val down1 = android.view.MotionEvent.obtain(100, 100, android.view.MotionEvent.ACTION_DOWN, 50f, 50f, 0)
        root.dispatchTouchEvent(down1)
        root.performLongClick()
        assertFalse(menuOpened)
        assertFalse(dragStarted)
        val up1 = android.view.MotionEvent.obtain(100, 200, android.view.MotionEvent.ACTION_UP, 52f, 52f, 0)
        root.dispatchTouchEvent(up1)
        assertTrue(menuOpened)
        assertFalse(dragStarted)
        down1.recycle()
        up1.recycle()

        // Case 2: Hold & Drag past threshold -> starts drag and suppresses context menu
        menuOpened = false
        val down2 = android.view.MotionEvent.obtain(300, 300, android.view.MotionEvent.ACTION_DOWN, 50f, 50f, 0)
        root.dispatchTouchEvent(down2)
        root.performLongClick()
        val move2 = android.view.MotionEvent.obtain(300, 360, android.view.MotionEvent.ACTION_MOVE, 160f, 160f, 0)
        root.dispatchTouchEvent(move2)
        val up2 = android.view.MotionEvent.obtain(300, 400, android.view.MotionEvent.ACTION_UP, 160f, 160f, 0)
        root.dispatchTouchEvent(up2)
        assertTrue(dragStarted)
        assertFalse(menuOpened)
        down2.recycle()
        move2.recycle()
        up2.recycle()
    }

    @Test
    fun `clock expand overflow is idempotent and deduplicates icons across page 0 and page 1`() {
        val page0 = listOf("a", "b", "c", "d", "e", "f", "f")
        val existingPage1 = listOf("e", "x", "y", "x")
        val first = com.example.ui.home.HomeAppWidgetController.computeOverflowAfterClockExpand(
            page0Packages = page0,
            existingPage1Packages = existingPage1,
            maxKeepCount = 4
        )
        assertEquals(listOf("a", "b", "c", "d"), first.newPage0)
        assertEquals(listOf("e", "f", "x", "y"), first.newPage1)
        assertEquals(2, first.movedCount)

        // Running again on the result must move 0 icons and preserve unique lists
        val second = com.example.ui.home.HomeAppWidgetController.computeOverflowAfterClockExpand(
            page0Packages = first.newPage0,
            existingPage1Packages = first.newPage1,
            maxKeepCount = 4
        )
        assertEquals(first.newPage0, second.newPage0)
        assertEquals(first.newPage1, second.newPage1)
        assertEquals(0, second.movedCount)
    }

    @Test
    fun `clock height scale offsets and depth toggle persist and clamp safely`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        prefs.updateLayoutConfig {
            it.copy(
                homeClockHeightScale = 2.9f,
                homeClockOffsetX = 95f,
                homeClockOffsetY = 140f,
                clockSubjectDepthEnabled = false
            )
        }
        val stored = prefs.layoutConfig.value
        assertEquals(1.85f, stored.homeClockHeightScale, 0.001f)
        assertEquals(95f, stored.homeClockOffsetX, 0.001f)
        assertEquals(140f, stored.homeClockOffsetY, 0.001f)
        assertFalse(stored.clockSubjectDepthEnabled)

        prefs.replacePage0AndPage1Packages(listOf("p1", "p2"), listOf("p2", "p3"))
        assertEquals(listOf("p1", "p2"), prefs.homePackages.value)
        assertEquals(listOf(listOf("p3")), prefs.homeExtraPages.value)
    }

    @Test
    fun `placed app widgets support add update clamp and remove persistence`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        val widget = com.example.model.PlacedAppWidget(
            appWidgetId = 42,
            providerComponent = "com.example.test/.SampleWidget",
            label = "Sample Widget",
            colSpan = 2,
            rowSpan = 2,
            heightDp = 140,
            pageIndex = 0
        )
        prefs.addPlacedAppWidget(widget)
        assertEquals(1, prefs.placedAppWidgets.value.size)

        prefs.updatePlacedAppWidget(42) { it.copy(colSpan = 9, heightDp = 999) }
        val updated = prefs.placedAppWidgets.value.first()
        assertEquals(4, updated.colSpan)
        assertEquals(320, updated.heightDp)

        assertTrue(prefs.removePlacedAppWidget(42))
        assertTrue(prefs.placedAppWidgets.value.isEmpty())
    }

    @Test
    fun `home app widget controller renders safe fallback card and handles lifecycle safely`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = com.example.ui.home.HomeAppWidgetController(
            context = context,
            onLaunchBindPermission = {},
            onWidgetBound = {},
            onWidgetBindFailed = {}
        )
        controller.startListening()
        val container = android.widget.LinearLayout(context)
        controller.renderPlacedWidgets(
            container = container,
            allWidgets = listOf(
                com.example.model.PlacedAppWidget(
                    appWidgetId = 777,
                    providerComponent = "com.nonexistent.pkg/.MissingWidget",
                    label = "Fallback Test",
                    colSpan = 2,
                    rowSpan = 2,
                    heightDp = 132,
                    pageIndex = 0
                )
            ),
            currentPage = 0,
            gridColumns = 4,
            isEditMode = true,
            theme = GlassThemeConfig(),
            onRemove = {},
            onResizeCommit = { _, _, _ -> }
        )
        assertEquals(android.view.View.VISIBLE, container.visibility)
        assertEquals(1, container.childCount)
        assertTrue(com.example.ui.home.HomeAppWidgetController.groupProvidersByApp(context, emptyList(), "clock").isEmpty())
        controller.stopListening()
    }

    @Test
    fun `four layer depth mode enforces strict z ordering and keeps minute behind subject when shrunk`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()
        prefs.updateLayoutConfig { it.copy(clockSubjectDepthEnabled = true) }
        prefs.updateDepthWallpaperConfig {
            it.copy(mode = com.example.model.DepthLayerMode.FOUR_LAYER)
        }
        val active = prefs.getActiveLockCollection()
        prefs.updateLockCollectionPreset(
            active.copy(hourScale = 1.65f, minuteScale = 0.45f)
        )

        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()

        activity.findViewById<android.view.View>(R.id.btnHomeLockPill).performClick()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val backLayer = activity.findViewById<android.view.View>(R.id.lockWallpaperBackContainer)
        val minuteLayer = activity.findViewById<android.view.View>(R.id.lockClockContainer)
        val foreLayer = activity.findViewById<android.view.View>(R.id.lockWallpaperForeContainer)
        val hourContainer = activity.findViewById<android.view.View>(R.id.lockClockHourContainer)
        val uiLayer = activity.findViewById<android.view.View>(R.id.lockForegroundUi)
        val hourView = activity.findViewById<android.view.View>(R.id.lockHourClockView)
        val minuteView = activity.findViewById<android.view.View>(R.id.lockMinuteClockView)

        assertEquals(android.view.View.VISIBLE, hourContainer.visibility)
        assertEquals(android.view.View.VISIBLE, minuteView.visibility)
        assertEquals(1.65f, hourView.scaleX, 0.01f)
        assertEquals(0.45f, minuteView.scaleX, 0.01f)

        // Strict Depth Honesty: Background < Minute (even when shrunk to 0.45) < Subject < Hour < UI
        assertTrue(backLayer.elevation < minuteLayer.elevation)
        assertTrue(minuteLayer.elevation < foreLayer.elevation)
        assertTrue(foreLayer.elevation < hourContainer.elevation)
        assertTrue(hourContainer.elevation < uiLayer.elevation)
    }

    @Test
    fun `depth wallpaper config and split hour minute bounds persist and clamp NaN and out of range values`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()

        prefs.updateDepthWallpaperConfig {
            com.example.model.DepthWallpaperConfig(
                mode = com.example.model.DepthLayerMode.FOUR_LAYER,
                subjectScale = Float.NaN,
                subjectRotationDeg = 120f,
                subjectOffsetXFraction = -2f,
                subjectOffsetYFraction = 0.30f,
                allowNotificationOverlapClock = false,
                upperCustomizationBudgetFraction = 0.99f
            )
        }
        val savedDepth = prefs.depthWallpaperConfig.value
        assertEquals(com.example.model.DepthLayerMode.FOUR_LAYER, savedDepth.mode)
        assertEquals(1.0f, savedDepth.subjectScale, 0.001f)
        assertEquals(45f, savedDepth.subjectRotationDeg, 0.001f)
        assertEquals(-0.45f, savedDepth.subjectOffsetXFraction, 0.001f)
        assertEquals(0.30f, savedDepth.subjectOffsetYFraction, 0.001f)
        assertFalse(savedDepth.allowNotificationOverlapClock)
        assertEquals(0.80f, savedDepth.upperCustomizationBudgetFraction, 0.001f)

        val active = prefs.getActiveLockCollection()
        prefs.updateLockCollectionPreset(
            active.copy(
                hourScale = 9.0f,
                minuteScale = 0.1f,
                hourOffsetXFraction = Float.NaN,
                minuteOffsetYFraction = 2.0f
            )
        )
        val savedPreset = prefs.getActiveLockCollection()
        assertEquals(1.85f, savedPreset.hourScale, 0.001f)
        assertEquals(0.45f, savedPreset.minuteScale, 0.001f)
        assertEquals(0f, savedPreset.hourOffsetXFraction, 0.001f)
        assertEquals(0.56f, savedPreset.minuteOffsetYFraction, 0.001f)
    }

    @Test
    fun `lock notification bounds allow clock overlap without intruding into fingerprint sensor safe zone`() {
        val density = 3f
        val containerH = 2400f
        val statusTop = 90f
        val clockBottom = 640f
        val dockClearanceTop = 1720f

        val overlapBounds = com.example.model.LockDepthGeometryMath.computeNotificationBounds(
            containerHeightPx = containerH,
            statusBarTopPx = statusTop,
            clockBottomPx = clockBottom,
            dockClearanceTopPx = dockClearanceTop,
            allowOverlapClock = true,
            density = density
        )
        val nonOverlapBounds = com.example.model.LockDepthGeometryMath.computeNotificationBounds(
            containerHeightPx = containerH,
            statusBarTopPx = statusTop,
            clockBottomPx = clockBottom,
            dockClearanceTopPx = dockClearanceTop,
            allowOverlapClock = false,
            density = density
        )

        assertTrue(overlapBounds.topPx < clockBottom.toInt())
        assertTrue(nonOverlapBounds.topPx >= clockBottom.toInt())
        assertTrue(overlapBounds.topPx + overlapBounds.maxAvailableHeightPx <= dockClearanceTop.toInt() + 1)
        assertTrue(nonOverlapBounds.topPx + nonOverlapBounds.maxAvailableHeightPx <= dockClearanceTop.toInt() + 1)

        val safeY = com.example.model.LockDepthGeometryMath.clampElementOffsetYFraction(
            requestedFraction = 0.95f,
            containerHeightPx = containerH,
            baseTopPx = 180f,
            scaledElementHeightPx = 320f,
            topSafeFloorPx = 140f,
            upperBudgetFraction = 0.80f,
            minFraction = -0.12f,
            maxFraction = 0.56f
        )
        assertTrue(safeY <= 0.56f)
        val nanSafeY = com.example.model.LockDepthGeometryMath.clampElementOffsetYFraction(
            requestedFraction = Float.NaN,
            containerHeightPx = containerH,
            baseTopPx = 180f,
            scaledElementHeightPx = 320f,
            topSafeFloorPx = 140f,
            upperBudgetFraction = 0.80f,
            minFraction = -0.12f,
            maxFraction = 0.56f
        )
        assertEquals(0f, nanSafeY, 0.001f)
    }

    @Test
    fun `home widget capacity and resize overflow moves excess page 0 icons to page 1 idempotently`() {
        val placedWidget = com.example.model.PlacedAppWidget(
            appWidgetId = 101,
            providerComponent = "com.example.test/.CalendarWidget",
            label = "Calendar",
            colSpan = 4,
            rowSpan = 2,
            heightDp = 150,
            pageIndex = 0
        )
        val keepCapacity = com.example.ui.home.HomeAppWidgetController.computePage0KeepCapacity(
            gridColumns = 4,
            gridRows = 4,
            clockHeightScale = 1.40f,
            page0Widgets = listOf(placedWidget)
        )
        assertEquals(8, keepCapacity)

        val page0 = (1..12).map { "com.example.app$it" }
        val pass1 = com.example.ui.home.HomeAppWidgetController.computeOverflowAfterClockExpand(
            page0Packages = page0,
            existingPage1Packages = listOf("com.example.extra1"),
            maxKeepCount = keepCapacity
        )
        assertEquals(8, pass1.newPage0.size)
        assertEquals(4, pass1.movedCount)
        assertEquals(5, pass1.newPage1.size)

        val pass2 = com.example.ui.home.HomeAppWidgetController.computeOverflowAfterClockExpand(
            page0Packages = pass1.newPage0,
            existingPage1Packages = pass1.newPage1,
            maxKeepCount = keepCapacity
        )
        assertEquals(0, pass2.movedCount)
        assertEquals(pass1.newPage0, pass2.newPage0)
        assertEquals(pass1.newPage1, pass2.newPage1)
    }

    @Test
    fun `control panel full width handle supports 2x clamped thickness and ignores single tap while dynamic island keeps overlap touch priority`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()
        prefs.updateControlPanelBarConfig {
            it.copy(
                enabled = true,
                placement = com.example.model.ControlPanelBarPlacement.TOP_FULL,
                thicknessDp = 64,
                lengthPercent = 100,
                opacityPercent = 90
            )
        }
        prefs.updateDynamicIslandConfig {
            it.copy(
                enabled = true,
                showIdleCutoutPill = true,
                offsetXDp = 0,
                offsetYDp = 0,
                tapToExpand = true
            )
        }

        val controller = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup()
        val activity = controller.get()

        val decorView = activity.window.decorView
        val rootContainer = activity.findViewById<android.view.ViewGroup>(R.id.rootContainer)
        fun relayout() {
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            decorView.layout(0, 0, 1080, 2400)
            activity.applyControlPanelBarConfig(prefs.controlPanelBarConfig.value)
            decorView.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
            )
            decorView.layout(0, 0, 1080, 2400)
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        relayout()

        val hitZone = activity.findViewById<android.view.View>(R.id.controlPanelBarHitZone)
        val visualBar = activity.findViewById<android.view.View>(R.id.controlPanelBarVisual)
        val islandPill = activity.findViewById<android.view.View>(R.id.dynamicIslandPill)
        val islandRoot = activity.findViewById<android.view.View>(R.id.dynamicIslandInclude)

        val cpCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("controlPanelController")
        cpCtrlField.isAccessible = true
        val cpCtrl = cpCtrlField.get(activity) as com.example.ui.controlpanel.ControlPanelController

        val diCtrlField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("dynamicIslandController")
        diCtrlField.isAccessible = true
        val diCtrl = diCtrlField.get(activity) as com.example.ui.island.DynamicIslandController

        // Full-width handle spans screen width minus safe margins & clamps height near 2x band
        assertTrue(hitZone.width >= 900)
        val density = activity.resources.displayMetrics.density
        assertTrue(visualBar.height in (48 * density).toInt()..(72 * density).toInt())
        assertTrue(islandRoot.elevation > hitZone.elevation)

        // 1. Overlapping tap inside Dynamic Island (offsetY = 0) prioritizes Dynamic Island over TOP_FULL CP bar
        val islandLoc = IntArray(2)
        islandPill.getLocationOnScreen(islandLoc)
        val ix = islandLoc[0] + islandPill.width / 2f
        val iy = islandLoc[1] + islandPill.height / 2f

        val islandTapDown = android.view.MotionEvent.obtain(10L, 10L, android.view.MotionEvent.ACTION_DOWN, ix, iy, 0)
        val islandTapUp = android.view.MotionEvent.obtain(10L, 60L, android.view.MotionEvent.ACTION_UP, ix, iy, 0)
        assertTrue(activity.dispatchTouchEvent(islandTapDown))
        assertTrue(activity.dispatchTouchEvent(islandTapUp))
        islandTapDown.recycle()
        islandTapUp.recycle()
        assertTrue(diCtrl.isExpanded())
        assertFalse(cpCtrl.isPanelOpen())

        // Collapse Island and shift vertical offset (offsetYDp = 24), then test 420ms long-press inside Island
        diCtrl.collapseIfExpanded()
        assertFalse(diCtrl.isExpanded())
        prefs.updateDynamicIslandConfig { it.copy(offsetYDp = 24, tapToExpand = false) }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        relayout()

        islandPill.getLocationOnScreen(islandLoc)
        val sx = islandLoc[0] + islandPill.width / 2f
        val sy = islandLoc[1] + islandPill.height / 2f
        val holdDown = android.view.MotionEvent.obtain(200L, 200L, android.view.MotionEvent.ACTION_DOWN, sx, sy, 0)
        activity.dispatchTouchEvent(holdDown)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            .idleFor(450, java.util.concurrent.TimeUnit.MILLISECONDS)
        val holdUp = android.view.MotionEvent.obtain(200L, 650L, android.view.MotionEvent.ACTION_UP, sx, sy, 0)
        activity.dispatchTouchEvent(holdUp)
        holdDown.recycle()
        holdUp.recycle()
        assertTrue(diCtrl.isExpanded())
        assertFalse(cpCtrl.isPanelOpen())
        diCtrl.collapseIfExpanded()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        relayout()

        // 2. Non-overlapping right section of TOP_FULL handle: single-tap is no-op, swipe down opens Control Panel
        val hitLoc = IntArray(2)
        hitZone.getLocationOnScreen(hitLoc)
        val edgeTapX = (hitLoc[0] + hitZone.width - 40f)
        val edgeTapY = (hitLoc[1] + hitZone.height / 2f)
        val edgeTapDown = android.view.MotionEvent.obtain(700L, 700L, android.view.MotionEvent.ACTION_DOWN, edgeTapX, edgeTapY, 0)
        val edgeTapUp = android.view.MotionEvent.obtain(700L, 740L, android.view.MotionEvent.ACTION_UP, edgeTapX, edgeTapY, 0)
        activity.dispatchTouchEvent(edgeTapDown)
        activity.dispatchTouchEvent(edgeTapUp)
        edgeTapDown.recycle()
        edgeTapUp.recycle()
        assertFalse(cpCtrl.isPanelOpen())

        val edgeSwipeDown = android.view.MotionEvent.obtain(800L, 800L, android.view.MotionEvent.ACTION_DOWN, edgeTapX, edgeTapY, 0)
        val edgeSwipeMove = android.view.MotionEvent.obtain(800L, 830L, android.view.MotionEvent.ACTION_MOVE, edgeTapX, edgeTapY + 260f, 0)
        val edgeSwipeUp = android.view.MotionEvent.obtain(800L, 860L, android.view.MotionEvent.ACTION_UP, edgeTapX, edgeTapY + 260f, 0)
        activity.dispatchTouchEvent(edgeSwipeDown)
        activity.dispatchTouchEvent(edgeSwipeMove)
        activity.dispatchTouchEvent(edgeSwipeUp)
        edgeSwipeDown.recycle()
        edgeSwipeMove.recycle()
        edgeSwipeUp.recycle()
        assertTrue(cpCtrl.isPanelOpen())
    }

    @Test
    fun `floating apps restore companion popups check overlay permission safely and lock resize handle aspect ratio`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = PopupLaunchEngine(context, AppRepository(context))
        val cfg = PopupWindowConfig()

        // Restored floating apps: Chrome, Drive, Photos, Facebook, TikTok Lite
        val floatingApps = listOf(
            AppItem("com.android.chrome", "Main", "Chrome", null),
            AppItem("com.google.android.apps.docs", "Main", "Drive", null),
            AppItem("com.google.android.apps.photos", "Main", "Photos", null),
            AppItem("com.facebook.katana", "Main", "Facebook", null),
            AppItem("com.zhiliaoapp.musically.go", "Main", "TikTok Lite", null)
        )
        floatingApps.forEach { app ->
            val outcome = engine.launchWithMode(app, LaunchMode.POPUP, cfg)
            assertTrue("Expected floating outcome for ${app.label}", outcome is LaunchOutcome.OpenInLauncherFloating)
            val floating = outcome as LaunchOutcome.OpenInLauncherFloating
            assertTrue(floating.isOsFreeformFallback)
            assertFalse(floating.resolved.initialUrl.isNullOrBlank())
        }

        // Overlay permission check & settings launcher must never crash
        val report = engine.inspectCapabilities(floatingApps.first(), cfg)
        assertEquals(PopupLaunchEngine.hasOverlayPermission(context), report.hasOverlayPermission)
        assertTrue(report.supportsFloatingCompanion)
        PopupLaunchEngine.openOverlayPermissionSettings(context)

        // Verify live FloatingPopupWindowController resize handle strictly preserves aspect ratio
        val prefs = LauncherPreferences.getInstance(context)
        prefs.resetAllToDefaults()
        val activity = org.robolectric.Robolectric.buildActivity(
            com.example.ui.launcher.MainActivity::class.java
        ).setup().get()
        val rootContainer = activity.findViewById<android.view.ViewGroup>(R.id.rootContainer)
        rootContainer.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.EXACTLY)
        )
        rootContainer.layout(0, 0, 1080, 2400)

        val fpField = com.example.ui.launcher.MainActivity::class.java.getDeclaredField("floatingPopupController")
        fpField.isAccessible = true
        val fpCtrl = fpField.get(activity) as com.example.ui.popup.FloatingPopupWindowController

        val chromeItem = floatingApps.first()
        val chromeResolved = com.example.model.ResolvedMiniApp(
            type = MiniAppType.MINI_BROWSER,
            title = chromeItem.label,
            initialUrl = PopupLaunchEngine.resolveFloatingWebUrl(chromeItem)
        )
        fpCtrl.showMiniApp(chromeItem, chromeResolved, startExpanded = false)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()

        val card = fpCtrl.getWindowCardView(chromeItem.packageName)!!
        val resizeHandle = card.findViewById<android.view.View>(R.id.popupResizeHandle)
        val expectedRatio = PopupLaunchEngine.resolvePortraitAspectRatio(
            activity.resources.displayMetrics.widthPixels,
            activity.resources.displayMetrics.heightPixels
        )

        val down = android.view.MotionEvent.obtain(10L, 10L, android.view.MotionEvent.ACTION_DOWN, 500f, 800f, 0)
        resizeHandle.dispatchTouchEvent(down)
        down.recycle()

        // Skewed horizontal drag + extreme overshoot move steps
        val deltas = listOf(220f to 20f, -150f to 340f, 900f to 100f)
        deltas.forEachIndexed { idx, (dx, dy) ->
            val move = android.view.MotionEvent.obtain(10L, 30L + idx * 20L, android.view.MotionEvent.ACTION_MOVE, 500f + dx, 800f + dy, 0)
            resizeHandle.dispatchTouchEvent(move)
            move.recycle()
            val lp = card.layoutParams
            assertTrue(lp.width > 0 && lp.height > 0)
            assertEquals(expectedRatio, lp.width.toFloat() / lp.height.toFloat(), 0.02f)
        }
        val up = android.view.MotionEvent.obtain(10L, 120L, android.view.MotionEvent.ACTION_UP, 1400f, 900f, 0)
        resizeHandle.dispatchTouchEvent(up)
        up.recycle()
        val finalLp = card.layoutParams
        assertEquals(expectedRatio, finalLp.width.toFloat() / finalLp.height.toFloat(), 0.02f)
    }
}


