package com.example.ui.miniapp

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.text.Editable
import android.text.TextWatcher
import android.text.format.Formatter
import android.util.Log
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.AppRepository
import com.example.data.DynamicIslandEventBus
import com.example.data.LauncherPreferences
import com.example.data.MiniAppResolver
import com.example.data.SystemControlRepository
import com.example.databinding.MiniappBrowserBinding
import com.example.databinding.MiniappCalculatorBinding
import com.example.databinding.MiniappCameraBinding
import com.example.databinding.MiniappDialerBinding
import com.example.databinding.MiniappFilesBinding
import com.example.databinding.MiniappFlashlightBinding
import com.example.databinding.MiniappMusicBinding
import com.example.databinding.MiniappNotesBinding
import com.example.model.AppItem
import com.example.model.DynamicIslandEvent
import com.example.model.MiniAppType
import com.example.ui.glass.LiquidGlassSurfaceHelper
import com.example.ui.glass.LiquidGlassTouchHelper
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.roundToInt

data class MiniAppMenuAction(
    val id: String,
    val label: String,
    @DrawableRes val iconRes: Int,
    val onSelect: () -> Unit
)

data class MiniAppSession(
    val rootView: View,
    val menuActionsProvider: () -> List<MiniAppMenuAction> = { emptyList() },
    val onDispose: () -> Unit = {}
)

object MiniAppContentFactory {

    fun create(
        context: Context,
        parent: ViewGroup,
        type: MiniAppType,
        initialUrl: String?,
        prefs: LauncherPreferences,
        systemControl: SystemControlRepository,
        appRepo: AppRepository,
        installedAppsProvider: () -> List<AppItem>,
        requestCameraPermission: ((onGranted: () -> Unit) -> Unit)? = null
    ): MiniAppSession {
        val inflater = LayoutInflater.from(context)
        return when (type) {
            MiniAppType.MINI_BROWSER -> createBrowserSession(inflater, parent, initialUrl)
            MiniAppType.QUICK_NOTES -> createNotesSession(context, inflater, parent, prefs)
            MiniAppType.MINI_DIALER -> createDialerSession(context, inflater, parent, systemControl)
            MiniAppType.FLASHLIGHT_UTILITY -> createFlashlightSession(context, inflater, parent, systemControl)
            MiniAppType.MINI_CAMERA -> createCameraSession(
                context = context,
                inflater = inflater,
                parent = parent,
                systemControl = systemControl,
                requestCameraPermission = requestCameraPermission
            )
            MiniAppType.CALCULATOR -> createCalculatorSession(context, inflater, parent)
            MiniAppType.MUSIC_PLAYER -> createMusicSession(context, inflater, parent, systemControl)
            MiniAppType.FILE_VIEWER -> createFilesSession(context, inflater, parent, appRepo, installedAppsProvider)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createBrowserSession(
        inflater: LayoutInflater,
        parent: ViewGroup,
        initialUrl: String?
    ): MiniAppSession {
        val binding = MiniappBrowserBinding.inflate(inflater, parent, false)
        val context = binding.root.context
        var isDisposed = false
        var currentUrl = normalizeUrlOrSearch(initialUrl ?: GLASS_START_URL)
        var activeWebView: WebView? = binding.miniBrowserWebView
        val visitedHistory = mutableListOf<String>()

        fun recordHistory(url: String) {
            if (url.isBlank() ||
                url == "about:blank" ||
                url.equals(GLASS_START_URL, ignoreCase = true) ||
                url.startsWith("https://glasshome.local/", ignoreCase = true)
            ) {
                return
            }
            visitedHistory.remove(url)
            visitedHistory.add(0, url)
            if (visitedHistory.size > 20) {
                visitedHistory.removeAt(visitedHistory.lastIndex)
            }
        }

        fun destroyWebViewSafely(webView: WebView?) {
            if (webView == null) return
            try {
                webView.stopLoading()
                webView.webChromeClient = null
                webView.loadUrl("about:blank")
                webView.clearHistory()
                (webView.parent as? ViewGroup)?.removeView(webView)
                webView.removeAllViews()
                webView.destroy()
            } catch (_: Exception) {
            }
        }

        fun loadTargetInWebView(webView: WebView, target: String) {
            currentUrl = target
            binding.browserFallbackPanel.visibility = View.GONE
            webView.visibility = View.VISIBLE
            if (target.equals(GLASS_START_URL, ignoreCase = true)) {
                webView.loadDataWithBaseURL(
                    "https://glasshome.local/",
                    buildGlassStartHtml(),
                    "text/html",
                    "UTF-8",
                    null
                )
            } else {
                recordHistory(target)
                webView.loadUrl(target)
            }
        }

        fun configureWebView(webView: WebView) {
            // Force software layer on WebView to avoid hardware GL / rendernode crashes in virtualized environments
            webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            webView.setBackgroundColor(Color.parseColor("#0B1120"))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                try {
                    webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                } catch (_: Exception) {
                }
            }
            webView.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = true
                allowFileAccess = false
                allowContentAccess = false
                loadWithOverviewMode = true
                useWideViewPort = true
                builtInZoomControls = true
                displayZoomControls = false
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    safeBrowsingEnabled = false
                }
            }

            webView.webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (isDisposed) return
                    if (newProgress in 1..99) {
                        binding.browserProgressBar.visibility = View.VISIBLE
                        binding.browserProgressBar.progress = newProgress
                    } else {
                        binding.browserProgressBar.visibility = View.GONE
                    }
                }
            }

            webView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (url.startsWith("https://glasshome.local/", ignoreCase = true)) {
                        return false
                    }
                    return !(url.startsWith("https://") || url.startsWith("http://"))
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (isDisposed || url.isNullOrBlank()) return
                    if (url.startsWith("https://glasshome.local/", ignoreCase = true) || url == "about:blank") {
                        return
                    }
                    currentUrl = url
                    recordHistory(url)
                }

                @RequiresApi(Build.VERSION_CODES.O)
                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    Log.w(
                        "MiniBrowser",
                        "WebView renderer terminated (didCrash=${detail?.didCrash()}); switching to safe recovery."
                    )
                    if (view === activeWebView) {
                        activeWebView = null
                    }
                    destroyWebViewSafely(view)
                    if (!isDisposed) {
                        binding.browserProgressBar.visibility = View.GONE
                        binding.browserFallbackPanel.visibility = View.VISIBLE
                    }
                    // Returning true prevents the host launcher process from being killed
                    return true
                }
            }
        }

        fun recreateAndLoad(target: String) {
            if (isDisposed) return
            val w = activeWebView ?: WebView(context).also { fresh ->
                fresh.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                binding.browserContentFrame.addView(fresh, 0)
                configureWebView(fresh)
                activeWebView = fresh
            }
            loadTargetInWebView(w, target)
        }

        val navigateAction: (String) -> Unit = { raw ->
            recreateAndLoad(normalizeUrlOrSearch(raw))
        }

        val showUrlPromptDialog = {
            val density = context.resources.displayMetrics.density
            val input = EditText(context).apply {
                hint = context.getString(R.string.mini_browser_url_hint)
                setSingleLine(true)
                imeOptions = EditorInfo.IME_ACTION_GO
                if (!currentUrl.equals(GLASS_START_URL, ignoreCase = true)) {
                    setText(currentUrl)
                    setSelection(text?.length ?: 0)
                }
            }
            val container = FrameLayout(context).apply {
                val pad = (18 * density).roundToInt()
                setPadding(pad, (8 * density).roundToInt(), pad, 0)
                addView(input)
            }
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.popup_menu_search_url)
                .setView(container)
                .setPositiveButton(R.string.mini_browser_go) { _, _ ->
                    navigateAction(input.text?.toString().orEmpty())
                }
                .setNegativeButton(R.string.action_cancel, null)
                .show()
        }

        val showBookmarksDialog = {
            val labels = arrayOf("Glass Start Page", "Google", "YouTube", "Wikipedia", "GitHub")
            val urls = arrayOf(
                GLASS_START_URL,
                "https://www.google.com",
                "https://m.youtube.com",
                "https://en.m.wikipedia.org",
                "https://github.com"
            )
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.popup_menu_bookmarks)
                .setItems(labels) { _, which ->
                    recreateAndLoad(urls[which])
                }
                .show()
        }

        val showHistoryDialog = {
            if (visitedHistory.isEmpty()) {
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.popup_menu_history)
                    .setMessage(R.string.popup_history_empty)
                    .setPositiveButton(R.string.action_done, null)
                    .show()
            } else {
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.popup_menu_history)
                    .setItems(visitedHistory.toTypedArray()) { _, which ->
                        recreateAndLoad(visitedHistory[which])
                    }
                    .show()
            }
        }

        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnBrowserRetrySafe, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnBrowserStartPage)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnBrowserOpenExternal)

        binding.btnBrowserRetrySafe.setOnClickListener {
            val retryUrl = if (currentUrl.equals(GLASS_START_URL, ignoreCase = true)) {
                "https://www.google.com"
            } else {
                currentUrl
            }
            recreateAndLoad(retryUrl)
        }
        binding.btnBrowserStartPage.setOnClickListener {
            recreateAndLoad(GLASS_START_URL)
        }
        binding.btnBrowserOpenExternal.setOnClickListener {
            val externalTarget = if (currentUrl.startsWith("http", ignoreCase = true)) {
                currentUrl
            } else {
                "https://www.google.com"
            }
            try {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(externalTarget)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            } catch (_: Exception) {
            }
        }

        activeWebView?.let { w ->
            configureWebView(w)
            loadTargetInWebView(w, currentUrl)
        }

        val menuProvider: () -> List<MiniAppMenuAction> = {
            listOf(
                MiniAppMenuAction("url", context.getString(R.string.popup_menu_search_url), R.drawable.ic_search) {
                    showUrlPromptDialog()
                },
                MiniAppMenuAction("bookmarks", context.getString(R.string.popup_menu_bookmarks), R.drawable.ic_globe) {
                    showBookmarksDialog()
                },
                MiniAppMenuAction("history", context.getString(R.string.popup_menu_history), R.drawable.ic_history) {
                    showHistoryDialog()
                },
                MiniAppMenuAction("refresh", context.getString(R.string.popup_menu_refresh), R.drawable.ic_refresh) {
                    val w = activeWebView
                    if (w != null && !currentUrl.equals(GLASS_START_URL, ignoreCase = true)) {
                        w.reload()
                    } else {
                        recreateAndLoad(currentUrl)
                    }
                },
                MiniAppMenuAction("back", context.getString(R.string.popup_menu_back), R.drawable.ic_back_arrow) {
                    val w = activeWebView
                    if (w != null && w.canGoBack()) {
                        w.goBack()
                    } else {
                        recreateAndLoad(GLASS_START_URL)
                    }
                },
                MiniAppMenuAction("forward", context.getString(R.string.popup_menu_forward), R.drawable.ic_arrow_up) {
                    val w = activeWebView
                    if (w != null && w.canGoForward()) {
                        w.goForward()
                    }
                }
            )
        }

        return MiniAppSession(
            rootView = binding.root,
            menuActionsProvider = menuProvider,
            onDispose = {
                isDisposed = true
                val toDestroy = activeWebView
                activeWebView = null
                destroyWebViewSafely(toDestroy)
            }
        )
    }

    private fun createDialerSession(
        context: Context,
        inflater: LayoutInflater,
        parent: ViewGroup,
        systemControl: SystemControlRepository
    ): MiniAppSession {
        val binding = MiniappDialerBinding.inflate(inflater, parent, false)
        var currentNumber = ""

        val render = {
            binding.dialerNumberText.text = currentNumber
        }

        val keys = listOf(
            binding.dialKey0 to "0",
            binding.dialKey1 to "1",
            binding.dialKey2 to "2",
            binding.dialKey3 to "3",
            binding.dialKey4 to "4",
            binding.dialKey5 to "5",
            binding.dialKey6 to "6",
            binding.dialKey7 to "7",
            binding.dialKey8 to "8",
            binding.dialKey9 to "9",
            binding.dialKeyStar to "*",
            binding.dialKeyHash to "#"
        )
        keys.forEach { (view, digit) ->
            LiquidGlassTouchHelper.attachPressEffect(view, cornerRadiusDp = 99f, pressedScale = 0.94f)
            view.setOnClickListener {
                if (currentNumber.length < 24) {
                    currentNumber += digit
                    render()
                }
            }
        }

        LiquidGlassTouchHelper.attachPressEffect(binding.btnDialerCall, cornerRadiusDp = 99f, pressedScale = 0.95f)
        binding.btnDialerBackspace.setOnClickListener {
            if (currentNumber.isNotEmpty()) {
                currentNumber = currentNumber.dropLast(1)
                render()
            }
        }
        binding.btnDialerBackspace.setOnLongClickListener {
            currentNumber = ""
            render()
            true
        }
        binding.btnDialerCall.setOnClickListener {
            systemControl.openDialer(currentNumber)
        }

        val menuProvider: () -> List<MiniAppMenuAction> = {
            listOf(
                MiniAppMenuAction("clear_num", context.getString(R.string.popup_menu_clear_dialer), R.drawable.ic_close) {
                    currentNumber = ""
                    render()
                },
                MiniAppMenuAction("open_phone", context.getString(R.string.popup_menu_open_phone), R.drawable.ic_phone) {
                    systemControl.openDialer(currentNumber)
                }
            )
        }

        render()
        return MiniAppSession(binding.root, menuActionsProvider = menuProvider)
    }

    private fun createFlashlightSession(
        context: Context,
        inflater: LayoutInflater,
        parent: ViewGroup,
        systemControl: SystemControlRepository
    ): MiniAppSession {
        val binding = MiniappFlashlightBinding.inflate(inflater, parent, false)
        val mainHandler = Handler(Looper.getMainLooper())
        var isScreenLightOn = false
        var isSosActive = false
        var isDisposed = false

        val updateUi = {
            val torchOn = systemControl.isFlashlightOn()
            val lit = torchOn || isScreenLightOn
            binding.flashlightScreenGlow.visibility = if (isScreenLightOn) View.VISIBLE else View.GONE
            binding.flashlightOrb.setBackgroundResource(
                if (lit) R.drawable.bg_glass_circle_active_white else R.drawable.bg_glass_circle
            )
            binding.flashlightOrbIcon.setColorFilter(if (lit) 0xFF0F172A.toInt() else Color.WHITE)
            binding.flashlightStatusText.setText(
                if (lit) R.string.flashlight_status_on else R.string.flashlight_status_off
            )
            binding.flashlightStatusText.setTextColor(if (isScreenLightOn) 0xFF0F172A.toInt() else Color.WHITE)
            binding.btnFlashlightSos.setBackgroundResource(
                if (isSosActive) R.drawable.bg_glass_circle_active_blue else R.drawable.bg_popup_control_pill
            )
            binding.btnFlashlightScreenLight.setBackgroundResource(
                if (isScreenLightOn) R.drawable.bg_glass_circle_active_blue else R.drawable.bg_popup_control_pill
            )
        }

        val sosRunnable = object : Runnable {
            override fun run() {
                if (isDisposed || !isSosActive) return
                val toggled = systemControl.toggleFlashlight()
                if (toggled == null) {
                    isScreenLightOn = !isScreenLightOn
                }
                updateUi()
                mainHandler.postDelayed(this, 320L)
            }
        }

        val stopSos = {
            isSosActive = false
            mainHandler.removeCallbacks(sosRunnable)
        }

        val togglePrimaryTorch = {
            stopSos()
            val result = systemControl.toggleFlashlight()
            if (result == null) {
                isScreenLightOn = !isScreenLightOn
                Toast.makeText(context, R.string.cp_torch_unavailable, Toast.LENGTH_SHORT).show()
            }
            updateUi()
        }

        val toggleSos = {
            isSosActive = !isSosActive
            mainHandler.removeCallbacks(sosRunnable)
            if (isSosActive) {
                mainHandler.post(sosRunnable)
            }
            updateUi()
        }

        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnFlashlightToggle, isPrimary = true)
        LiquidGlassTouchHelper.attachPressEffect(binding.flashlightOrb, isCircle = true, pressedScale = 0.94f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnFlashlightToggle, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnFlashlightScreenLight, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnFlashlightSos, cornerRadiusDp = 99f, pressedScale = 0.95f)

        binding.flashlightOrb.setOnClickListener { togglePrimaryTorch() }
        binding.btnFlashlightToggle.setOnClickListener { togglePrimaryTorch() }
        binding.btnFlashlightScreenLight.setOnClickListener {
            stopSos()
            isScreenLightOn = !isScreenLightOn
            updateUi()
        }
        binding.btnFlashlightSos.setOnClickListener { toggleSos() }

        val menuProvider: () -> List<MiniAppMenuAction> = {
            listOf(
                MiniAppMenuAction("sos", context.getString(R.string.popup_menu_toggle_sos), R.drawable.ic_flashlight) {
                    toggleSos()
                },
                MiniAppMenuAction("screen_light", context.getString(R.string.flashlight_screen_light), R.drawable.ic_sun_brightness) {
                    stopSos()
                    isScreenLightOn = !isScreenLightOn
                    updateUi()
                }
            )
        }

        updateUi()
        return MiniAppSession(
            rootView = binding.root,
            menuActionsProvider = menuProvider,
            onDispose = {
                isDisposed = true
                stopSos()
                if (systemControl.isFlashlightOn()) {
                    systemControl.toggleFlashlight()
                }
            }
        )
    }

    @SuppressLint("MissingPermission")
    private fun createCameraSession(
        context: Context,
        inflater: LayoutInflater,
        parent: ViewGroup,
        systemControl: SystemControlRepository,
        requestCameraPermission: ((onGranted: () -> Unit) -> Unit)?
    ): MiniAppSession {
        val binding = MiniappCameraBinding.inflate(inflater, parent, false)
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        val mainHandler = Handler(Looper.getMainLooper())

        var useFrontFacing = false
        var activeDevice: CameraDevice? = null
        var activeSession: CameraCaptureSession? = null
        var previewSurface: Surface? = null
        var isDisposed = false

        fun closeCamera() {
            try {
                activeSession?.close()
            } catch (_: Exception) {
            }
            activeSession = null
            try {
                activeDevice?.close()
            } catch (_: Exception) {
            }
            activeDevice = null
            try {
                previewSurface?.release()
            } catch (_: Exception) {
            }
            previewSurface = null
        }

        fun hasCameraPermission(): Boolean {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        }

        fun resolveCameraId(): String? {
            val mgr = cameraManager ?: return null
            val desiredFacing = if (useFrontFacing) {
                CameraCharacteristics.LENS_FACING_FRONT
            } else {
                CameraCharacteristics.LENS_FACING_BACK
            }
            return try {
                mgr.cameraIdList.firstOrNull { id ->
                    mgr.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == desiredFacing
                } ?: mgr.cameraIdList.firstOrNull()
            } catch (_: Exception) {
                null
            }
        }

        fun openCameraPreview(surfaceTexture: SurfaceTexture) {
            if (isDisposed || !hasCameraPermission()) return
            closeCamera()
            val mgr = cameraManager ?: return
            val camId = resolveCameraId() ?: return
            try {
                surfaceTexture.setDefaultBufferSize(1280, 720)
                val surface = Surface(surfaceTexture)
                previewSurface = surface
                mgr.openCamera(camId, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (isDisposed) {
                            camera.close()
                            return
                        }
                        activeDevice = camera
                        try {
                            val reqBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                addTarget(surface)
                            }
                            @Suppress("DEPRECATION")
                            camera.createCaptureSession(
                                listOf(surface),
                                object : CameraCaptureSession.StateCallback() {
                                    override fun onConfigured(session: CameraCaptureSession) {
                                        if (isDisposed) {
                                            session.close()
                                            return
                                        }
                                        activeSession = session
                                        try {
                                            session.setRepeatingRequest(reqBuilder.build(), null, mainHandler)
                                        } catch (_: Exception) {
                                        }
                                    }

                                    override fun onConfigureFailed(session: CameraCaptureSession) = Unit
                                },
                                mainHandler
                            )
                        } catch (_: Exception) {
                        }
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        if (activeDevice === camera) activeDevice = null
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        if (activeDevice === camera) activeDevice = null
                    }
                }, mainHandler)
            } catch (_: Exception) {
            }
        }

        fun syncCameraState() {
            if (isDisposed) return
            if (hasCameraPermission()) {
                binding.cameraPermissionGate.visibility = View.GONE
                val st = binding.cameraPreviewTexture.surfaceTexture
                if (binding.cameraPreviewTexture.isAvailable && st != null) {
                    openCameraPreview(st)
                }
            } else {
                closeCamera()
                binding.cameraPermissionGate.visibility = View.VISIBLE
            }
        }

        binding.cameraPreviewTexture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                if (hasCameraPermission()) {
                    openCameraPreview(surface)
                }
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                closeCamera()
                return true
            }

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
        }

        val flipCamera = {
            useFrontFacing = !useFrontFacing
            val st = binding.cameraPreviewTexture.surfaceTexture
            if (hasCameraPermission() && binding.cameraPreviewTexture.isAvailable && st != null) {
                openCameraPreview(st)
            }
        }

        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnCameraEnablePermission, isPrimary = true)
        LiquidGlassSurfaceHelper.styleGlassButton(binding.btnCameraOpenSystem)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnCameraFlip, isCircle = true, pressedScale = 0.92f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnCameraShutter, isCircle = true, pressedScale = 0.92f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnCameraSystem, isCircle = true, pressedScale = 0.92f)

        binding.btnCameraEnablePermission.setOnClickListener {
            if (requestCameraPermission != null) {
                requestCameraPermission { syncCameraState() }
            } else {
                systemControl.openCamera()
            }
        }
        binding.btnCameraOpenSystem.setOnClickListener { systemControl.openCamera() }
        binding.btnCameraSystem.setOnClickListener { systemControl.openCamera() }
        binding.btnCameraFlip.setOnClickListener { flipCamera() }

        binding.btnCameraShutter.setOnClickListener {
            if (!hasCameraPermission()) {
                syncCameraState()
                return@setOnClickListener
            }
            binding.cameraCaptureFlash.visibility = View.VISIBLE
            binding.cameraCaptureFlash.alpha = 0.85f
            binding.cameraCaptureFlash.animate()
                .alpha(0f)
                .setDuration(180L)
                .withEndAction { binding.cameraCaptureFlash.visibility = View.GONE }
                .start()
            Toast.makeText(context, R.string.camera_captured_toast, Toast.LENGTH_SHORT).show()
        }

        val menuProvider: () -> List<MiniAppMenuAction> = {
            listOf(
                MiniAppMenuAction("flip", context.getString(R.string.popup_menu_flip_camera), R.drawable.ic_flip_camera) {
                    flipCamera()
                },
                MiniAppMenuAction("rec_island", context.getString(R.string.di_test_video_rec_btn), R.drawable.ic_videocam) {
                    DynamicIslandEventBus.emit(
                        DynamicIslandEventBus.Command.StartRecording(
                            isVideoMode = true,
                            title = context.getString(R.string.di_video_record_title)
                        )
                    )
                },
                MiniAppMenuAction("sys_cam", context.getString(R.string.camera_open_system), R.drawable.ic_camera) {
                    systemControl.openCamera()
                }
            )
        }

        syncCameraState()
        return MiniAppSession(
            rootView = binding.root,
            menuActionsProvider = menuProvider,
            onDispose = {
                isDisposed = true
                closeCamera()
            }
        )
    }

    private fun createCalculatorSession(
        context: Context,
        inflater: LayoutInflater,
        parent: ViewGroup
    ): MiniAppSession {
        val binding = MiniappCalculatorBinding.inflate(inflater, parent, false)
        val engine = MiniCalculatorEngine()

        val refresh = {
            binding.calcExpressionText.text = engine.expressionLabel
            binding.calcDisplayText.text = engine.currentDisplay
        }

        val digitMap = mapOf(
            binding.btnCalc0 to "0",
            binding.btnCalc1 to "1",
            binding.btnCalc2 to "2",
            binding.btnCalc3 to "3",
            binding.btnCalc4 to "4",
            binding.btnCalc5 to "5",
            binding.btnCalc6 to "6",
            binding.btnCalc7 to "7",
            binding.btnCalc8 to "8",
            binding.btnCalc9 to "9"
        )
        digitMap.forEach { (view, digit) ->
            LiquidGlassTouchHelper.attachPressEffect(view, cornerRadiusDp = 99f, pressedScale = 0.94f)
            view.setOnClickListener {
                engine.inputDigit(digit)
                refresh()
            }
        }

        listOf(
            binding.btnCalcDot,
            binding.btnCalcAdd,
            binding.btnCalcSub,
            binding.btnCalcMul,
            binding.btnCalcDiv,
            binding.btnCalcEq,
            binding.btnCalcClear,
            binding.btnCalcBack,
            binding.btnCalcPercent,
            binding.btnCalcSign
        ).forEach { btn ->
            LiquidGlassTouchHelper.attachPressEffect(btn, cornerRadiusDp = 99f, pressedScale = 0.94f)
        }

        binding.btnCalcDot.setOnClickListener {
            engine.inputDot()
            refresh()
        }
        binding.btnCalcAdd.setOnClickListener {
            engine.inputOperator("+")
            refresh()
        }
        binding.btnCalcSub.setOnClickListener {
            engine.inputOperator("-")
            refresh()
        }
        binding.btnCalcMul.setOnClickListener {
            engine.inputOperator("×")
            refresh()
        }
        binding.btnCalcDiv.setOnClickListener {
            engine.inputOperator("÷")
            refresh()
        }
        binding.btnCalcEq.setOnClickListener {
            engine.evaluate()
            refresh()
        }
        binding.btnCalcClear.setOnClickListener {
            engine.clear()
            refresh()
        }
        binding.btnCalcBack.setOnClickListener {
            engine.backspace()
            refresh()
        }
        binding.btnCalcPercent.setOnClickListener {
            engine.percent()
            refresh()
        }
        binding.btnCalcSign.setOnClickListener {
            engine.toggleSign()
            refresh()
        }

        val menuProvider: () -> List<MiniAppMenuAction> = {
            listOf(
                MiniAppMenuAction("copy_calc", context.getString(R.string.popup_menu_copy_result), R.drawable.ic_note) {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Calculator Result", engine.currentDisplay))
                    Toast.makeText(context, R.string.mini_notes_copied, Toast.LENGTH_SHORT).show()
                },
                MiniAppMenuAction("clear_calc", context.getString(R.string.popup_menu_clear_calc), R.drawable.ic_close) {
                    engine.clear()
                    refresh()
                }
            )
        }

        refresh()
        return MiniAppSession(binding.root, menuActionsProvider = menuProvider)
    }

    private fun createNotesSession(
        context: Context,
        inflater: LayoutInflater,
        parent: ViewGroup,
        prefs: LauncherPreferences
    ): MiniAppSession {
        val binding = MiniappNotesBinding.inflate(inflater, parent, false)
        binding.notesTitleInput.setText(prefs.getQuickNoteTitle())
        binding.notesBodyInput.setText(prefs.getQuickNoteBody())

        val updateStatus = {
            val len = binding.notesBodyInput.text?.length ?: 0
            binding.notesStatusText.text = "Saved • $len chars"
        }

        val copyNote = {
            val text = buildString {
                val t = binding.notesTitleInput.text?.toString()?.trim().orEmpty()
                val b = binding.notesBodyInput.text?.toString()?.trim().orEmpty()
                if (t.isNotEmpty()) append(t).append("\n")
                append(b)
            }
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("Glass Note", text))
            Toast.makeText(context, R.string.mini_notes_copied, Toast.LENGTH_SHORT).show()
        }

        val clearNote = {
            binding.notesBodyInput.setText("")
            Toast.makeText(context, R.string.mini_notes_cleared, Toast.LENGTH_SHORT).show()
        }

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                prefs.setQuickNote(
                    binding.notesTitleInput.text?.toString().orEmpty(),
                    binding.notesBodyInput.text?.toString().orEmpty()
                )
                updateStatus()
            }
        }
        binding.notesTitleInput.addTextChangedListener(watcher)
        binding.notesBodyInput.addTextChangedListener(watcher)

        LiquidGlassTouchHelper.attachPressEffect(binding.btnNotesCopy, cornerRadiusDp = 99f, pressedScale = 0.95f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnNotesClear, cornerRadiusDp = 99f, pressedScale = 0.95f)
        binding.btnNotesCopy.setOnClickListener { copyNote() }
        binding.btnNotesClear.setOnClickListener { clearNote() }

        val menuProvider: () -> List<MiniAppMenuAction> = {
            listOf(
                MiniAppMenuAction("copy_note", context.getString(R.string.popup_menu_copy_note), R.drawable.ic_note) {
                    copyNote()
                },
                MiniAppMenuAction("clear_note", context.getString(R.string.popup_menu_clear_note), R.drawable.ic_close) {
                    clearNote()
                }
            )
        }

        updateStatus()
        return MiniAppSession(binding.root, menuActionsProvider = menuProvider)
    }

    private fun createMusicSession(
        context: Context,
        inflater: LayoutInflater,
        parent: ViewGroup,
        systemControl: SystemControlRepository
    ): MiniAppSession {
        val binding = MiniappMusicBinding.inflate(inflater, parent, false)
        val syncState = {
            val playing = systemControl.isMusicPlaying()
            binding.btnMusicPlayPause.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            binding.musicStatusSub.setText(if (playing) R.string.cp_playing_audio else R.string.mini_music_subtitle)
            binding.musicVolumeSlider.value = systemControl.getMediaVolumeNormalized().coerceIn(0f, 1f)
        }

        LiquidGlassSurfaceHelper.styleGlassSlider(binding.musicVolumeSlider)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnMusicPrev, isCircle = true, pressedScale = 0.92f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnMusicPlayPause, isCircle = true, pressedScale = 0.92f)
        LiquidGlassTouchHelper.attachPressEffect(binding.btnMusicNext, isCircle = true, pressedScale = 0.92f)

        binding.btnMusicPrev.setOnClickListener {
            systemControl.dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            binding.root.postDelayed({
                syncState()
                DynamicIslandEventBus.emit(
                    DynamicIslandEventBus.Command.PostEvent(
                        DynamicIslandEvent.Music(
                            title = context.getString(R.string.cp_playing_audio),
                            artist = context.getString(R.string.mini_app_music),
                            sourcePackage = "${MiniAppResolver.MINI_APP_PACKAGE_PREFIX}${MiniAppType.MUSIC_PLAYER.key}",
                            isPlaying = true
                        )
                    )
                )
            }, 160L)
        }
        binding.btnMusicPlayPause.setOnClickListener {
            systemControl.dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            binding.root.postDelayed({
                syncState()
                val playing = systemControl.isMusicPlaying()
                DynamicIslandEventBus.emit(
                    DynamicIslandEventBus.Command.PostEvent(
                        DynamicIslandEvent.Music(
                            title = context.getString(if (playing) R.string.cp_playing_audio else R.string.cp_not_playing),
                            artist = context.getString(R.string.mini_app_music),
                            sourcePackage = "${MiniAppResolver.MINI_APP_PACKAGE_PREFIX}${MiniAppType.MUSIC_PLAYER.key}",
                            isPlaying = playing
                        )
                    )
                )
            }, 160L)
        }
        binding.btnMusicNext.setOnClickListener {
            systemControl.dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            binding.root.postDelayed({
                syncState()
                DynamicIslandEventBus.emit(
                    DynamicIslandEventBus.Command.PostEvent(
                        DynamicIslandEvent.Music(
                            title = context.getString(R.string.cp_playing_audio),
                            artist = context.getString(R.string.mini_app_music),
                            sourcePackage = "${MiniAppResolver.MINI_APP_PACKAGE_PREFIX}${MiniAppType.MUSIC_PLAYER.key}",
                            isPlaying = true
                        )
                    )
                )
            }, 160L)
        }
        binding.musicVolumeSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                systemControl.setMediaVolumeNormalized(value)
            }
        }

        val menuProvider: () -> List<MiniAppMenuAction> = {
            listOf(
                MiniAppMenuAction("music_toggle", context.getString(R.string.cp_play_pause_cd), R.drawable.ic_play) {
                    systemControl.dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                    binding.root.postDelayed(syncState, 160L)
                },
                MiniAppMenuAction("music_prev", context.getString(R.string.cp_prev_cd), R.drawable.ic_skip_previous) {
                    systemControl.dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                    binding.root.postDelayed(syncState, 160L)
                },
                MiniAppMenuAction("music_next", context.getString(R.string.cp_next_cd), R.drawable.ic_skip_next) {
                    systemControl.dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
                    binding.root.postDelayed(syncState, 160L)
                },
                MiniAppMenuAction("sound_out", context.getString(R.string.popup_menu_sound_output), R.drawable.ic_volume) {
                    systemControl.openMediaOutputSettings()
                }
            )
        }

        syncState()
        return MiniAppSession(binding.root, menuActionsProvider = menuProvider)
    }

    private fun createFilesSession(
        context: Context,
        inflater: LayoutInflater,
        parent: ViewGroup,
        appRepo: AppRepository,
        installedAppsProvider: () -> List<AppItem>
    ): MiniAppSession {
        val binding = MiniappFilesBinding.inflate(inflater, parent, false)

        try {
            val stat = StatFs(Environment.getDataDirectory().path)
            val total = stat.totalBytes
            val free = stat.availableBytes
            val usedPct = if (total > 0) (((total - free).toFloat() / total.toFloat()) * 100f).roundToInt() else 0
            binding.filesStorageProgress.progress = usedPct.coerceIn(0, 100)
            binding.filesStorageSummary.text = context.getString(
                R.string.mini_files_storage_fmt,
                Formatter.formatShortFileSize(context, free),
                Formatter.formatShortFileSize(context, total)
            )
        } catch (_: Exception) {
            binding.filesStorageSummary.text = "Storage metrics unavailable"
        }

        val density = context.resources.displayMetrics.density
        val renderList = { query: String ->
            binding.filesListContainer.removeAllViews()
            val apps = installedAppsProvider()
                .filter { !it.isBuiltInMiniApp && !it.isLauncherSettingsApp }
                .filter {
                    query.isBlank() ||
                        it.label.contains(query, ignoreCase = true) ||
                        it.packageName.contains(query, ignoreCase = true)
                }
                .take(40)

            apps.forEach { app ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding((10 * density).roundToInt(), (8 * density).roundToInt(), (10 * density).roundToInt(), (8 * density).roundToInt())
                    setBackgroundResource(R.drawable.bg_popup_control_pill)
                    isClickable = true
                    isFocusable = true
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = (6 * density).roundToInt()
                    }
                    LiquidGlassTouchHelper.attachPressEffect(this, cornerRadiusDp = 99f, pressedScale = 0.97f)
                    setOnClickListener {
                        appRepo.openAppInfo(app.packageName)
                    }
                }
                val textCol = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val title = TextView(context).apply {
                    text = app.label
                    setTextColor(Color.WHITE)
                    textSize = 13f
                    maxLines = 1
                }
                val pkg = TextView(context).apply {
                    text = app.packageName
                    setTextColor(0xFFA5B4FC.toInt())
                    textSize = 11f
                    maxLines = 1
                }
                val infoTag = TextView(context).apply {
                    text = "Info"
                    setTextColor(0xFF7CE8FF.toInt())
                    textSize = 11.5f
                    setPadding((8 * density).roundToInt(), (4 * density).roundToInt(), (4 * density).roundToInt(), (4 * density).roundToInt())
                }
                textCol.addView(title)
                textCol.addView(pkg)
                row.addView(textCol)
                row.addView(infoTag)
                binding.filesListContainer.addView(row)
            }
        }

        binding.filesSearchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderList(s?.toString()?.trim().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        val menuProvider: () -> List<MiniAppMenuAction> = {
            listOf(
                MiniAppMenuAction("refresh_files", context.getString(R.string.popup_menu_refresh_list), R.drawable.ic_refresh) {
                    renderList(binding.filesSearchInput.text?.toString()?.trim().orEmpty())
                },
                MiniAppMenuAction("storage_sys", context.getString(R.string.popup_menu_storage_settings), R.drawable.ic_folder) {
                    try {
                        context.startActivity(
                            Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                    } catch (_: Exception) {
                    }
                }
            )
        }

        renderList("")
        return MiniAppSession(binding.root, menuActionsProvider = menuProvider)
    }

    const val GLASS_START_URL = "about:glass"

    fun normalizeUrlOrSearch(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "https://www.google.com"
        if (trimmed.equals(GLASS_START_URL, ignoreCase = true)) return GLASS_START_URL
        if (trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
            return trimmed
        }
        return if (trimmed.contains('.') && !trimmed.contains(' ')) {
            "https://$trimmed"
        } else {
            val encoded = java.net.URLEncoder.encode(trimmed, "UTF-8")
            "https://www.google.com/search?q=$encoded"
        }
    }

    fun buildGlassStartHtml(): String = """
        <!doctype html>
        <html>
        <head>
        <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1"/>
        <style>
          body { margin:0; padding:18px 14px; background:linear-gradient(155deg,#0f172a,#1e293b); color:#f8fafc; font-family:sans-serif; }
          .hero { background:rgba(255,255,255,0.08); border:1px solid rgba(255,255,255,0.22); border-radius:20px; padding:16px; margin-bottom:14px; }
          h2 { margin:0 0 6px 0; font-size:17px; color:#e0f2fe; }
          p { margin:0; font-size:12.5px; color:#cbd5e1; line-height:1.4; }
          .grid { display:grid; grid-template-columns:1fr 1fr; gap:10px; }
          a.card { display:block; text-decoration:none; background:rgba(255,255,255,0.10); border:1px solid rgba(255,255,255,0.22); border-radius:16px; padding:13px 12px; color:#ffffff; font-weight:600; font-size:13.5px; }
          a.card span { display:block; font-weight:400; font-size:11px; color:#93c5fd; margin-top:3px; }
        </style>
        </head>
        <body>
          <div class="hero">
            <h2>Glass Mini Browser</h2>
            <p>Tap the top-right ⋮ menu for Search / Enter URL, Bookmarks, History, and Refresh.</p>
          </div>
          <div class="grid">
            <a class="card" href="https://www.google.com">Google<span>Web Search</span></a>
            <a class="card" href="https://m.youtube.com">YouTube<span>Mobile Video</span></a>
            <a class="card" href="https://en.m.wikipedia.org">Wikipedia<span>Encyclopedia</span></a>
            <a class="card" href="https://github.com">GitHub<span>Code &amp; Repos</span></a>
          </div>
        </body>
        </html>
    """.trimIndent()
}

class MiniCalculatorEngine {
    var currentDisplay: String = "0"
        private set
    var expressionLabel: String = ""
        private set

    private var pendingLeft: BigDecimal? = null
    private var pendingOp: String? = null
    private var clearOnNextDigit = false

    fun inputDigit(digit: String) {
        if (clearOnNextDigit || currentDisplay == "Error") {
            currentDisplay = digit
            clearOnNextDigit = false
        } else if (currentDisplay == "0") {
            currentDisplay = digit
        } else if (currentDisplay.length < 16) {
            currentDisplay += digit
        }
    }

    fun inputDot() {
        if (clearOnNextDigit || currentDisplay == "Error") {
            currentDisplay = "0."
            clearOnNextDigit = false
        } else if (!currentDisplay.contains('.')) {
            currentDisplay += "."
        }
    }

    fun inputOperator(op: String) {
        val value = currentDisplay.toBigDecimalOrNull() ?: return
        if (pendingLeft != null && pendingOp != null && !clearOnNextDigit) {
            val computed = compute(pendingLeft!!, value, pendingOp!!) ?: run {
                setError()
                return
            }
            pendingLeft = computed
            currentDisplay = formatNumber(computed)
        } else {
            pendingLeft = value
        }
        pendingOp = op
        expressionLabel = "${formatNumber(pendingLeft!!)} $op"
        clearOnNextDigit = true
    }

    fun evaluate() {
        val left = pendingLeft ?: return
        val op = pendingOp ?: return
        val right = currentDisplay.toBigDecimalOrNull() ?: return
        val result = compute(left, right, op) ?: run {
            setError()
            return
        }
        expressionLabel = "${formatNumber(left)} $op ${formatNumber(right)} ="
        currentDisplay = formatNumber(result)
        pendingLeft = null
        pendingOp = null
        clearOnNextDigit = true
    }

    fun percent() {
        val value = currentDisplay.toBigDecimalOrNull() ?: return
        val divided = value.divide(BigDecimal(100), MathContext.DECIMAL64)
        currentDisplay = formatNumber(divided)
        clearOnNextDigit = true
    }

    fun toggleSign() {
        if (currentDisplay == "0" || currentDisplay == "Error") return
        currentDisplay = if (currentDisplay.startsWith("-")) {
            currentDisplay.substring(1)
        } else {
            "-$currentDisplay"
        }
    }

    fun backspace() {
        if (clearOnNextDigit || currentDisplay == "Error") {
            currentDisplay = "0"
            clearOnNextDigit = false
            return
        }
        currentDisplay = if (currentDisplay.length <= 1 || (currentDisplay.length == 2 && currentDisplay.startsWith("-"))) {
            "0"
        } else {
            currentDisplay.dropLast(1)
        }
    }

    fun clear() {
        currentDisplay = "0"
        expressionLabel = ""
        pendingLeft = null
        pendingOp = null
        clearOnNextDigit = false
    }

    private fun compute(left: BigDecimal, right: BigDecimal, op: String): BigDecimal? {
        return try {
            when (op) {
                "+" -> left.add(right, MathContext.DECIMAL64)
                "-" -> left.subtract(right, MathContext.DECIMAL64)
                "×" -> left.multiply(right, MathContext.DECIMAL64)
                "÷" -> if (right.compareTo(BigDecimal.ZERO) == 0) null else left.divide(right, MathContext.DECIMAL64)
                else -> right
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun setError() {
        currentDisplay = "Error"
        expressionLabel = ""
        pendingLeft = null
        pendingOp = null
        clearOnNextDigit = true
    }

    private fun formatNumber(value: BigDecimal): String {
        val stripped = value.stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) "0" else stripped.toPlainString()
    }
}
