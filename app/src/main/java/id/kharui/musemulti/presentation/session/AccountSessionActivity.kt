package id.kharui.musemulti.presentation.session

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import id.kharui.musemulti.KharuiMuseApp
import id.kharui.musemulti.data.local.RouteStateStore
import id.kharui.musemulti.data.ops.AppNotifications
import id.kharui.musemulti.domain.model.RouteState
import id.kharui.musemulti.domain.model.RouteStatus
import id.kharui.musemulti.presentation.session.download.BlobDownloadBridge
import id.kharui.musemulti.presentation.session.download.InAppDownloader
import id.kharui.musemulti.presentation.session.download.SessionDownloads
import java.io.ByteArrayInputStream
import java.util.concurrent.Executors

/**
 * Sesi satu akun pada proses :slotN dengan data directory WebView sendiri.
 * Layar tetap native View karena WebView Compose terbukti blank untuk muse.ai.
 */
abstract class AccountSessionActivity : ComponentActivity() {
    protected abstract val slot: Int

    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newCachedThreadPool()
    private var webView: WebView? = null
    private var popupWebView: WebView? = null
    private var popupDialog: AlertDialog? = null
    private lateinit var blobBridge: BlobDownloadBridge
    private lateinit var routeIndicator: TextView
    private lateinit var blockedOverlay: LinearLayout
    private lateinit var blockedMessage: TextView
    private var privacyHandler: ScriptHandler? = null
    private var popupPrivacyHandler: ScriptHandler? = null
    private var lastPrivacyScript: String? = null

    @Volatile private var routeState: RouteState = RouteState()
    @Volatile private var unlocked: Boolean = true
    @Volatile private var pageLoadedOnce: Boolean = false
    @Volatile private var reloadWhenUnblocked: Boolean = false
    @Volatile private var shareNextDownload: Boolean = false
    // Host halaman terakhir, diperbarui di thread UI. Bridge JS berjalan di
    // thread lain dan tidak boleh membaca webView.url langsung.
    @Volatile private var currentPageHost: String? = "muse.ai"
    private var sleepRequested: Boolean = false
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingPermissionRequest: PermissionRequest? = null
    private var pendingPermissionResources: Array<String> = emptyArray()
    private var lastTouchAt: Long = 0L

    private val routeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshRouteState(fromBroadcast = true)
        }
    }

    private val container get() = (application as KharuiMuseApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        WebViewDataDirectory.applyOnce(slot)
        super.onCreate(savedInstanceState)
        window.statusBarColor = SESSION_BACKGROUND
        window.navigationBarColor = SESSION_SURFACE
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        val alias = container.registryDataSource.aliasFor(slot)
        routeState = container.routeStateStore.effectiveForSession()
        unlocked = !container.appLockStore.isEnabled()
        blobBridge = BlobDownloadBridge(
            context = this,
            slot = slot,
            canDownload = { unlocked && !routeState.blocked && AccountEmail.isMuseHost(currentPageHost) },
            onResult = { message ->
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                if (shareNextDownload && message.startsWith("Unduhan selesai")) {
                    shareNextDownload = false
                    shareLatestDownload()
                }
            },
            onDownloadRequest = { url, filename ->
                val disposition = filename?.takeIf { it.isNotBlank() }
                    ?.let { "attachment; filename=\"$it\"" }
                handleDownload(url, webView?.settings?.userAgentString, disposition, null)
            },
        )

        val wipe = container.registryDataSource.hasWipeFlag(slot)
        if (wipe) clearSessionData()
        touchAccount(force = true)

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val popup = popupWebView
                    when {
                        popup != null && popup.canGoBack() -> popup.goBack()
                        popup != null -> closePopup()
                        webView?.canGoBack() == true && !routeState.blocked -> webView?.goBack()
                        else -> finish()
                    }
                }
            },
        )

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(SESSION_BACKGROUND)
        }
        content.addView(buildTopBar(alias))
        content.addView(View(this).apply {
            setBackgroundColor(SESSION_OUTLINE_VARIANT)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1),
            )
        })
        val view = createWebView(wipe)
        view.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f,
        )
        content.addView(view)

        val root = FrameLayout(this).apply {
            setBackgroundColor(SESSION_BACKGROUND)
            addView(content)
        }
        blockedOverlay = buildBlockedOverlay()
        root.addView(
            blockedOverlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
        setContentView(root)

        ContextCompat.registerReceiver(
            this,
            routeReceiver,
            IntentFilter(RouteStateStore.ACTION_ROUTE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        applyRouteState(initial = true)
        if (!unlocked) showPinDialog()
    }

    private fun buildTopBar(alias: String): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            setPadding(dp(16), dp(8), dp(8), dp(8))
            setBackgroundColor(SESSION_SURFACE)
        }
        val titleColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleColumn.addView(TextView(this).apply {
            text = alias
            setTextColor(SESSION_ON_SURFACE)
            textSize = 17f
            maxLines = 1
        })
        routeIndicator = TextView(this).apply {
            setTextColor(SESSION_PRIMARY)
            textSize = 11f
            maxLines = 1
        }
        titleColumn.addView(routeIndicator)
        bar.addView(titleColumn)
        bar.addView(barButton("⇄") { finish() }.apply {
            textSize = 20f
            contentDescription = "Ganti Akun"
        })
        bar.addView(barButton("↻") {
            if (canLoad()) webView?.reload() else toastBlocked()
        })
        val menuButton = barButton("⋮") { }
        menuButton.setOnClickListener { showSessionMenu(menuButton) }
        bar.addView(menuButton)
        return bar
    }

    private fun buildBlockedOverlay(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(28))
            setBackgroundColor(SESSION_BACKGROUND)
            visibility = View.GONE
            addView(TextView(this@AccountSessionActivity).apply {
                text = "Trafik diblokir"
                setTextColor(SESSION_ON_SURFACE)
                textSize = 22f
                gravity = Gravity.CENTER
            })
            blockedMessage = TextView(this@AccountSessionActivity).apply {
                setTextColor(SESSION_ON_SURFACE_VARIANT)
                textSize = 15f
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(20))
            }
            addView(blockedMessage)
            addView(Button(this@AccountSessionActivity).apply {
                text = "Kembali ke pengelola"
                isAllCaps = false
                setTextColor(SESSION_ON_PRIMARY)
                background = primaryButtonBackground()
                minHeight = dp(48)
                setPadding(dp(20), dp(10), dp(20), dp(10))
                setOnClickListener { finish() }
            })
        }
    }

    private fun barButton(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(SESSION_PRIMARY)
            textSize = 18f
            gravity = Gravity.CENTER
            minWidth = dp(48)
            minHeight = dp(48)
            isFocusable = true
            isClickable = true
            val selectable = android.util.TypedValue()
            if (theme.resolveAttribute(
                    android.R.attr.selectableItemBackgroundBorderless,
                    selectable,
                    true,
                )
            ) {
                setBackgroundResource(selectable.resourceId)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun primaryButtonBackground(): StateListDrawable {
        fun shape(color: Int) = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(24).toFloat()
            setColor(color)
        }
        return StateListDrawable().apply {
            addState(
                intArrayOf(-android.R.attr.state_enabled),
                shape(SESSION_DISABLED_CONTAINER),
            )
            addState(
                intArrayOf(android.R.attr.state_pressed),
                shape(SESSION_PRIMARY_PRESSED),
            )
            addState(
                intArrayOf(android.R.attr.state_focused),
                shape(SESSION_PRIMARY_PRESSED),
            )
            addState(intArrayOf(), shape(SESSION_PRIMARY))
        }
    }

    private fun showSessionMenu(anchor: TextView) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, MENU_HOME, 0, "Beranda")
        menu.menu.add(0, MENU_BROWSER, 1, "Buka di Browser")
        menu.menu.add(0, MENU_MEDIA, 2, "Cabut izin mikrofon/kamera")
        menu.menu.add(0, MENU_SLEEP, 3, "Tidurkan akun")
        menu.menu.add(0, MENU_CLEAR, 4, "Hapus Data Sesi")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_HOME -> if (canLoad()) webView?.loadUrl(HOME_URL) else toastBlocked()
                MENU_BROWSER -> {
                    if (routeState.desiredOn) {
                        Toast.makeText(
                            this,
                            "Browser sistem berada di luar VPN KharuiMuse, jadi tidak dibuka saat VPN diinginkan.",
                            Toast.LENGTH_LONG,
                        ).show()
                    } else {
                        val url = webView?.url ?: HOME_URL
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    }
                }
                MENU_MEDIA -> {
                    container.settingsDataSource.clearMediaDecisions(slot)
                    Toast.makeText(this, "Izin media akun ini dicabut.", Toast.LENGTH_SHORT).show()
                }
                MENU_SLEEP -> sleepAccount()
                MENU_CLEAR -> {
                    clearSessionData()
                    container.registryDataSource.updateAccount(slot) {
                        it.copy(sessionStatus = AccountSessionStatus.SIGNED_OUT, lastActiveAt = System.currentTimeMillis())
                    }
                    if (canLoad()) {
                        webView?.apply {
                            clearCache(true)
                            clearHistory()
                            clearFormData()
                            loadUrl(HOME_URL)
                        }
                    }
                    Toast.makeText(this, "Data sesi dihapus.", Toast.LENGTH_SHORT).show()
                }
            }
            true
        }
        menu.show()
    }

    private fun sleepAccount() {
        sleepRequested = true
        container.registryDataSource.updateAccount(slot) {
            it.copy(sleeping = true, lastActiveAt = System.currentTimeMillis())
        }
        Toast.makeText(this, "Akun ditidurkan. Sesi tetap tersimpan.", Toast.LENGTH_SHORT).show()
        finish()
        handler.postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 350L)
    }

    private fun showPinDialog() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "PIN"
            setTextColor(SESSION_ON_SURFACE)
            setHintTextColor(SESSION_ON_SURFACE_VARIANT)
            setBackgroundColor(SESSION_SURFACE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        AlertDialog.Builder(this)
            .setTitle("KharuiMuse terkunci")
            .setMessage("Masukkan PIN untuk membuka sesi akun ini.")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("Buka") { _, _ ->
                if (container.appLockStore.verifyPin(input.text.toString())) {
                    unlocked = true
                    applyRouteState(initial = false)
                } else {
                    Toast.makeText(this, "PIN salah.", Toast.LENGTH_SHORT).show()
                    showPinDialog()
                }
            }
            .setNegativeButton("Kembali") { _, _ -> finish() }
            .show()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(wipe: Boolean): WebView {
        val view = WebView(this)
        webView = view
        configureWebView(view, isPopup = false)
        if (wipe) {
            view.clearCache(true)
            view.clearHistory()
            view.clearFormData()
            container.registryDataSource.clearWipeFlag(slot)
        }
        return view
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(view: WebView, isPopup: Boolean) {
        view.setBackgroundColor(SESSION_SURFACE)
        with(view.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            setSupportZoom(false)
            builtInZoomControls = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setGeolocationEnabled(false)
            userAgentString = userAgentString
                .replace("; wv)", ")")
                .replace(Regex("""Version/\d+(\.\d+)*\s+"""), "")
        }
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(view, true)
        view.webViewClient = SessionWebViewClient(isPopup)
        view.webChromeClient = SessionWebChromeClient(isPopup)
        view.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            handleDownload(url, userAgent, contentDisposition, mimeType)
        }
        view.addJavascriptInterface(blobBridge, BRIDGE_NAME)
        installPrivacyScript(view, isPopup)
        installLongPress(view)
    }

    private fun currentPrivacyScript(): String {
        val settings = container.settingsDataSource.load()
        val profile = container.vpnProfileStore.list()
            .firstOrNull { it.id == settings.selectedProfileId }
            ?: container.vpnProfileStore.list().firstOrNull()
        val effective = PrivacyIsolation.effective(
            settings.isolation,
            profile?.timeZone,
            profile?.language,
        )
        return HOOK_JS + "\n" + PrivacyIsolation.script(effective)
    }

    private fun installPrivacyScript(view: WebView, isPopup: Boolean) {
        val script = currentPrivacyScript()
        lastPrivacyScript = script
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            val handler = WebViewCompat.addDocumentStartJavaScript(view, script, setOf("*"))
            if (isPopup) {
                popupPrivacyHandler?.remove()
                popupPrivacyHandler = handler
            } else {
                privacyHandler?.remove()
                privacyHandler = handler
            }
        }
    }

    private fun refreshPrivacyScript(reload: Boolean) {
        val script = currentPrivacyScript()
        if (script == lastPrivacyScript) return
        webView?.let { installPrivacyScript(it, isPopup = false) }
        popupWebView?.let { installPrivacyScript(it, isPopup = true) }
        if (reload && canLoad()) webView?.reload()
    }

    private inner class SessionWebViewClient(
        private val isPopup: Boolean,
    ) : WebViewClient() {
        override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?,
        ): WebResourceResponse? {
            refreshRouteStateCacheOnly()
            if (!unlocked || routeState.blocked) {
                return WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    503,
                    "Blocked",
                    emptyMap(),
                    ByteArrayInputStream(ByteArray(0)),
                )
            }
            return null
        }

        @Suppress("DEPRECATION")
        override fun shouldOverrideUrlLoading(view: WebView, url: String?): Boolean {
            if (url == null) return false
            if (!canLoad()) {
                toastBlocked()
                return true
            }
            if (url.startsWith("http://") || url.startsWith("https://")) return false
            if (url.startsWith("intent://")) {
                // Jangan lempar sesi ke aplikasi/browser luar.
                return true
            }
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            return true
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            currentPageHost = hostOf(url)
            if (!canLoad()) {
                view?.stopLoading()
                return
            }
            view?.evaluateJavascript(HOOK_JS, null)
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                view?.evaluateJavascript(currentPrivacyScript(), null)
            }
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            currentPageHost = hostOf(url)
            if (view == null || !canLoad()) return
            pageLoadedOnce = true
            CookieManager.getInstance().flush()
            view.evaluateJavascript(HOOK_JS, null)
            touchAccount()
            updateSessionStatusFromUrl(url)
            schedulePageProbes(view)
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest?,
            error: WebResourceError?,
        ) {
            super.onReceivedError(view, request, error)
            if (request?.isForMainFrame == true && canLoad()) {
                Toast.makeText(
                    this@AccountSessionActivity,
                    "Gagal memuat: ${error?.description ?: "kesalahan jaringan"}",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    private inner class SessionWebChromeClient(
        private val isPopup: Boolean,
    ) : WebChromeClient() {
        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: android.os.Message?,
        ): Boolean {
            if (!canLoad()) {
                toastBlocked()
                return false
            }
            val popup = WebView(this@AccountSessionActivity)
            configureWebView(popup, isPopup = true)
            popupWebView = popup
            popupDialog = AlertDialog.Builder(this@AccountSessionActivity)
                .setView(popup)
                .setOnDismissListener { closePopup() }
                .show()
            val transport = resultMsg?.obj as? WebView.WebViewTransport
            transport?.webView = popup
            resultMsg?.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView?) {
            closePopup()
            if (canLoad()) webView?.reload()
        }

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?,
        ): Boolean {
            this@AccountSessionActivity.filePathCallback?.onReceiveValue(null)
            this@AccountSessionActivity.filePathCallback = filePathCallback
            val intent = fileChooserParams?.createIntent()
            if (intent == null) {
                this@AccountSessionActivity.filePathCallback = null
                return false
            }
            return runCatching {
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQUEST_FILE_CHOOSER)
                true
            }.getOrDefault(false)
        }

        override fun onGeolocationPermissionsShowPrompt(
            origin: String?,
            callback: GeolocationPermissions.Callback?,
        ) {
            callback?.invoke(origin, false, false)
        }

        override fun onPermissionRequest(request: PermissionRequest?) {
            if (request == null) return
            handleMediaPermission(request)
        }

        override fun onPermissionRequestCanceled(request: PermissionRequest?) {
            if (pendingPermissionRequest == request) {
                pendingPermissionRequest = null
                pendingPermissionResources = emptyArray()
            }
        }
    }

    private fun closePopup() {
        popupDialog?.setOnDismissListener(null)
        popupDialog?.dismiss()
        popupDialog = null
        popupPrivacyHandler?.remove()
        popupPrivacyHandler = null
        popupWebView?.destroy()
        popupWebView = null
    }

    private fun handleMediaPermission(request: PermissionRequest) {
        val host = request.origin?.host
        val kinds = MediaPermissionPolicy.kindsForResources(request.resources)
        if (kinds.isEmpty() || !canLoad()) {
            request.deny()
            return
        }
        val decisions = kinds.associateWith { kind ->
            MediaPermissionPolicy.decide(
                host,
                kind,
                container.settingsDataSource.mediaDecision(slot, host.orEmpty(), kind),
            )
        }
        if (decisions.values.any { it == MediaAction.DENY_HOST || it == MediaAction.DENY_STORED }) {
            request.deny()
            return
        }
        val promptKinds = decisions.filterValues { it == MediaAction.PROMPT }.keys
        if (promptKinds.isEmpty()) {
            grantMediaIfRuntimeAllowed(request, request.resources)
            return
        }
        val label = promptKinds.joinToString(" dan ") {
            if (it == MediaKind.MICROPHONE) "mikrofon" else "kamera"
        }
        AlertDialog.Builder(this)
            .setTitle("Izinkan $label?")
            .setMessage("Halaman Muse pada akun ini meminta $label. Geolocation dan WebRTC tetap diblokir.")
            .setPositiveButton("Sekali") { _, _ ->
                grantMediaIfRuntimeAllowed(request, request.resources)
            }
            .setNeutralButton("Selalu untuk akun ini") { _, _ ->
                promptKinds.forEach { kind ->
                    container.settingsDataSource.setMediaDecision(
                        slot,
                        host.orEmpty(),
                        kind,
                        StoredMediaDecision.ALWAYS,
                    )
                }
                grantMediaIfRuntimeAllowed(request, request.resources)
            }
            .setNegativeButton("Blokir") { _, _ ->
                promptKinds.forEach { kind ->
                    container.settingsDataSource.setMediaDecision(
                        slot,
                        host.orEmpty(),
                        kind,
                        StoredMediaDecision.BLOCKED,
                    )
                }
                request.deny()
            }
            .setOnCancelListener { request.deny() }
            .show()
    }

    private fun grantMediaIfRuntimeAllowed(request: PermissionRequest, resources: Array<String>) {
        val kinds = MediaPermissionPolicy.kindsForResources(resources)
        val needed = mutableListOf<String>()
        if (MediaKind.MICROPHONE in kinds &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) needed += Manifest.permission.RECORD_AUDIO
        if (MediaKind.CAMERA in kinds &&
            checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        ) needed += Manifest.permission.CAMERA
        if (needed.isEmpty()) {
            request.grant(resources)
        } else {
            pendingPermissionRequest = request
            pendingPermissionResources = resources
            requestPermissions(needed.toTypedArray(), REQUEST_MEDIA)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MEDIA) {
            val request = pendingPermissionRequest
            val resources = pendingPermissionResources
            pendingPermissionRequest = null
            pendingPermissionResources = emptyArray()
            if (request != null && grantResults.isNotEmpty() &&
                grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            ) {
                request.grant(resources)
            } else {
                request?.deny()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_FILE_CHOOSER) {
            val result = if (resultCode == RESULT_OK) {
                WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            } else null
            filePathCallback?.onReceiveValue(result)
            filePathCallback = null
        }
    }

    private fun handleDownload(
        url: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
    ) {
        if (url == null) return
        if (!canLoad()) {
            toastBlocked()
            return
        }
        when {
            url.startsWith("blob:") || url.startsWith("data:") -> {
                if (Build.VERSION.SDK_INT < 29 && !blobBridge.hasLegacyStoragePermission()) {
                    requestPermissions(
                        arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                        REQUEST_STORAGE,
                    )
                }
                webView?.evaluateJavascript(SessionDownloads.buildBlobFetchJs(url, mimeType), null)
            }
            url.startsWith("http://") || url.startsWith("https://") -> {
                downloadHttp(url, userAgent, contentDisposition, mimeType, shareAfter = shareNextDownload)
                shareNextDownload = false
            }
            else -> Toast.makeText(this, "Unduhan tidak didukung untuk URL ini.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun downloadHttp(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        shareAfter: Boolean,
    ) {
        Toast.makeText(this, "Mengunduh…", Toast.LENGTH_SHORT).show()
        val cookie = CookieManager.getInstance().getCookie(url)
        io.execute {
            try {
                val result = InAppDownloader.download(
                    context = applicationContext,
                    url = url,
                    userAgent = userAgent,
                    contentDisposition = contentDisposition,
                    mimeType = mimeType,
                    cookieHeader = cookie,
                    slot = slot,
                )
                AppNotifications.notifyDownload(applicationContext, result.fileName, result.uri, result.mime)
                handler.post {
                    Toast.makeText(this, "Unduhan selesai: ${result.fileName}\nTersimpan di ${result.location}", Toast.LENGTH_LONG).show()
                    if (shareAfter) shareUri(result.uri, result.mime)
                }
            } catch (e: Exception) {
                handler.post {
                    Toast.makeText(
                        this,
                        "Unduhan gagal: ${e.message ?: "kesalahan tidak dikenal"}",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    private fun installLongPress(view: WebView) {
        view.setOnLongClickListener {
            if (!canLoad()) return@setOnLongClickListener false
            val hit = view.hitTestResult
            val extra = hit.extra
            val isMedia = hit.type == WebView.HitTestResult.IMAGE_TYPE ||
                hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE ||
                extra?.contains(".mp4", ignoreCase = true) == true ||
                extra?.contains(".webm", ignoreCase = true) == true ||
                extra?.contains(".mov", ignoreCase = true) == true
            if (!isMedia || extra.isNullOrBlank()) return@setOnLongClickListener false
            AlertDialog.Builder(this)
                .setTitle("Media")
                .setItems(arrayOf("Simpan ke HP", "Simpan lalu bagikan", "Batal")) { _, which ->
                    when (which) {
                        0 -> handleDownload(extra, view.settings.userAgentString, null, guessMime(extra))
                        1 -> {
                            shareNextDownload = true
                            handleDownload(extra, view.settings.userAgentString, null, guessMime(extra))
                        }
                    }
                }
                .show()
            true
        }
    }

    private fun guessMime(url: String): String? {
        val lower = url.substringBefore('?').lowercase()
        return when {
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".gif") -> "image/gif"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".mp4") -> "video/mp4"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".mov") -> "video/quicktime"
            else -> null
        }
    }

    private fun shareLatestDownload() {
        val latest = container.recentDownloadsStore.list().firstOrNull() ?: return
        latest.uri?.let { shareUri(Uri.parse(it), latest.mime) }
    }

    private fun shareUri(uri: Uri, mime: String?) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime ?: "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(intent, "Bagikan file")) }
    }

    private fun schedulePageProbes(view: WebView) {
        handler.postDelayed({ if (canLoad()) maybeAutofillEmail(view) }, 900L)
        handler.postDelayed({ if (canLoad()) probeSessionStatus(view) }, 1_200L)
        handler.postDelayed({ if (canLoad()) probeSessionStatus(view) }, 3_500L)
    }

    private fun maybeAutofillEmail(view: WebView) {
        val settings = container.settingsDataSource.load()
        val email = container.emailStore.get(slot)
        if (!AccountEmail.shouldAutofill(
                host = hostOf(view.url),
                email = email,
                enabled = slot in settings.emailAutofillSlots,
                blocked = routeState.blocked,
            )
        ) return
        view.evaluateJavascript(AccountEmail.autofillScript(email), null)
    }

    private fun probeSessionStatus(view: WebView) {
        if (!AccountEmail.isMuseHost(hostOf(view.url))) return
        view.evaluateJavascript(SessionStatusDetector.probeScript()) { raw ->
            val cleaned = raw?.trim()?.trim('"')?.replace("\\\"", "\"") ?: return@evaluateJavascript
            val parts = cleaned.split(',')
            if (parts.size != 4) return@evaluateJavascript
            val status = SessionStatusDetector.fromSignals(
                hasEmailInput = parts[0] == "1",
                hasPasswordInput = parts[1] == "1",
                hasSignInAction = parts[2] == "1",
                hasComposer = parts[3] == "1",
            )
            if (status != AccountSessionStatus.UNKNOWN) {
                container.registryDataSource.updateAccount(slot) {
                    it.copy(sessionStatus = status, lastActiveAt = System.currentTimeMillis())
                }
            }
        }
    }

    private fun updateSessionStatusFromUrl(url: String?) {
        val status = SessionStatusDetector.fromUrl(url)
        if (status != AccountSessionStatus.UNKNOWN) {
            container.registryDataSource.updateAccount(slot) {
                it.copy(sessionStatus = status, lastActiveAt = System.currentTimeMillis())
            }
        }
    }

    private fun touchAccount(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastTouchAt < 60_000L) return
        lastTouchAt = now
        container.registryDataSource.updateAccount(slot) {
            it.copy(lastActiveAt = now, sleeping = false)
        }
    }

    private fun refreshRouteStateCacheOnly() {
        routeState = container.routeStateStore.effectiveForSession()
    }

    private fun refreshRouteState(fromBroadcast: Boolean) {
        val previous = routeState
        refreshRouteStateCacheOnly()
        if (previous.blocked && !routeState.blocked) reloadWhenUnblocked = true
        applyRouteState(initial = false)
    }

    private fun applyRouteState(initial: Boolean) {
        routeIndicator.setTextColor(
            when (routeState.status) {
                RouteStatus.CONNECTED -> SESSION_SUCCESS
                RouteStatus.CONNECTING -> SESSION_WARNING
                RouteStatus.FAILED -> SESSION_ERROR
                RouteStatus.DIRECT -> SESSION_ON_SURFACE_VARIANT
            },
        )
        routeIndicator.text = when (routeState.status) {
            RouteStatus.DIRECT -> "Langsung • IP asli"
            RouteStatus.CONNECTING -> "VPN menyambung • diblokir"
            RouteStatus.CONNECTED -> "VPN terhubung • ${routeState.profileName ?: "profil aktif"}"
            RouteStatus.FAILED -> "VPN gagal • diblokir"
        }
        if (!unlocked || routeState.blocked) {
            blockedMessage.text = if (!unlocked) {
                "Sesi terkunci."
            } else {
                routeState.message
            }
            blockedOverlay.visibility = View.VISIBLE
            blockedOverlay.bringToFront()
            webView?.stopLoading()
            popupWebView?.stopLoading()
            if (!initial) reloadWhenUnblocked = true
            return
        }
        blockedOverlay.visibility = View.GONE
        refreshPrivacyScript(reload = false)
        val view = webView ?: return
        if (!pageLoadedOnce || view.url == null) {
            view.loadUrl(HOME_URL)
        } else if (reloadWhenUnblocked) {
            reloadWhenUnblocked = false
            view.reload()
        }
    }

    private fun canLoad(): Boolean {
        refreshRouteStateCacheOnly()
        return unlocked && !routeState.blocked
    }

    private fun toastBlocked() {
        Toast.makeText(
            this,
            "Trafik diblokir sampai VPN terbukti terhubung.",
            Toast.LENGTH_LONG,
        ).show()
    }

    private fun hostOf(url: String?): String? = runCatching { Uri.parse(url).host }.getOrNull()

    private fun clearSessionData() {
        val cookies = CookieManager.getInstance()
        cookies.removeAllCookies(null)
        cookies.flush()
        WebStorage.getInstance().deleteAllData()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onPause() {
        super.onPause()
        webView?.onPause()
        popupWebView?.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onResume() {
        super.onResume()
        webView?.onResume()
        popupWebView?.onResume()
        touchAccount()
        refreshRouteState(fromBroadcast = false)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(routeReceiver) }
        handler.removeCallbacksAndMessages(null)
        closePopup()
        privacyHandler?.remove()
        webView?.destroy()
        webView = null
        io.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val HOOK_JS = """
(function(){
  if (window.__khHooked) return;
  window.__khHooked = true;
  window.__khBlobs = window.__khBlobs || {};
  var origCreate = URL.createObjectURL.bind(URL);
  var origRevoke = URL.revokeObjectURL.bind(URL);
  URL.createObjectURL = function(obj) {
    var u = origCreate(obj);
    try {
      if (obj instanceof Blob) {
        window.__khBlobs[u] = obj;
        var keys = Object.keys(window.__khBlobs);
        while (keys.length > 5) {
          var k = keys.shift();
          try { origRevoke(k); } catch (e) {}
          delete window.__khBlobs[k];
        }
      }
    } catch (e) {}
    return u;
  };
  URL.revokeObjectURL = function(u) {
    if (window.__khBlobs && window.__khBlobs[u]) return;
    return origRevoke(u);
  };
  async function saveBlob(blob, name) {
    try { KharuiDL.log('Menyimpan ' + (name || 'unduhan') + ' (' + Math.round(blob.size/1024) + ' KB)…'); } catch (e) {}
    var id = '';
    try {
      id = KharuiDL.begin(name || 'unduhan', blob.type || '', blob.size);
      if (!id) { KharuiDL.fail('unduhan diblokir sampai VPN terbukti terhubung'); return; }
      var chunkSize = 192 * 1024;
      for (var offset = 0; offset < blob.size; offset += chunkSize) {
        var buffer = await blob.slice(offset, offset + chunkSize).arrayBuffer();
        var bytes = new Uint8Array(buffer);
        var binary = '';
        for (var i = 0; i < bytes.length; i += 32768) {
          binary += String.fromCharCode.apply(null, bytes.subarray(i, i + 32768));
        }
        if (!KharuiDL.chunk(id, btoa(binary))) {
          throw new Error('potongan file gagal diterima aplikasi');
        }
      }
      KharuiDL.finish(id);
    } catch (e) {
      try { if (id) KharuiDL.abort(id); } catch (ignored) {}
      KharuiDL.fail('' + e);
    }
  }
  window.__khSaveBlob = saveBlob;
  function handleDownload(href, name) {
    try { KharuiDL.log('KharuiMuse menangkap unduhan (' + href.split(':')[0] + ')…'); } catch (e) {}
    window.__khLastDownload = { url: href, name: (name || '').trim(), ts: Date.now() };
    if (href.indexOf('blob:') === 0 || href.indexOf('data:') === 0) {
      var reg = (window.__khBlobs && window.__khBlobs[href]) || null;
      if (reg) saveBlob(reg, name);
      else fetch(href).then(function(r) { return r.blob(); })
        .then(function(b) { saveBlob(b, name); })
        .catch(function(e) { KharuiDL.fail('' + e); });
    } else {
      KharuiDL.requestDownload(href, name || '');
    }
  }
  function isDownload(href, dl) {
    return dl !== null || href.indexOf('blob:') === 0 || href.indexOf('data:') === 0;
  }
  document.addEventListener('click', function(ev) {
    try {
      var a = ev.target && ev.target.closest ? ev.target.closest('a[href]') : null;
      if (!a) return;
      var dl = a.getAttribute('download');
      var href = a.href || '';
      if (isDownload(href, dl)) {
        ev.preventDefault();
        ev.stopPropagation();
        handleDownload(href, (dl || '').trim());
      }
    } catch (e) {}
  }, true);
  // Banyak aplikasi web membuat <a download> sementara yang tidak pernah
  // ditempel ke dokumen lalu memanggil a.click(). Klik seperti itu tidak
  // sampai ke listener dokumen dan tidak memicu DownloadListener WebView,
  // jadi cegat langsung di prototipe anchor.
  var origAnchorClick = HTMLAnchorElement.prototype.click;
  HTMLAnchorElement.prototype.click = function() {
    try {
      var dl = this.getAttribute('download');
      var href = this.href || '';
      if (isDownload(href, dl)) {
        handleDownload(href, (dl || '').trim());
        return;
      }
    } catch (e) {}
    return origAnchorClick.call(this);
  };
  var origOpen = window.open;
  window.open = function(url) {
    try {
      var href = url ? String(url) : '';
      if (href.indexOf('blob:') === 0 || href.indexOf('data:') === 0) {
        handleDownload(href, '');
        return null;
      }
    } catch (e) {}
    return origOpen.apply(window, arguments);
  };
  window.showSaveFilePicker = function(options) {
    var suggested = (options && options.suggestedName) || 'unduhan';
    var chunks = [];
    return Promise.resolve({
      name: suggested,
      createWritable: function() {
        return Promise.resolve({
          write: function(data) {
            chunks.push(data && data.data ? data.data : data);
            return Promise.resolve();
          },
          close: function() {
            saveBlob(new Blob(chunks), suggested);
            return Promise.resolve();
          },
          abort: function() { return Promise.resolve(); }
        });
      }
    });
  };
  if (navigator.share) {
    var origShare = navigator.share.bind(navigator);
    navigator.share = function(data) {
      try {
        if (data && data.files && data.files.length) {
          for (var i = 0; i < data.files.length; i++) {
            saveBlob(data.files[i], data.files[i].name || 'unduhan');
          }
          return Promise.resolve();
        }
      } catch (e) {}
      return origShare(data);
    };
  }
})();
"""
        // Chrome sesi native memakai palet light yang sama dengan Compose.
        // Konten website di WebView tidak diubah.
        private val SESSION_BACKGROUND = Color.rgb(247, 249, 252)
        private val SESSION_SURFACE = Color.WHITE
        private val SESSION_ON_SURFACE = Color.rgb(22, 32, 51)
        private val SESSION_ON_SURFACE_VARIANT = Color.rgb(67, 83, 106)
        private val SESSION_PRIMARY = Color.rgb(29, 85, 184)
        private val SESSION_PRIMARY_PRESSED = Color.rgb(23, 69, 143)
        private val SESSION_ON_PRIMARY = Color.WHITE
        private val SESSION_DISABLED_CONTAINER = Color.rgb(214, 225, 238)
        private val SESSION_OUTLINE_VARIANT = Color.rgb(195, 206, 221)
        private val SESSION_SUCCESS = Color.rgb(20, 108, 67)
        private val SESSION_WARNING = Color.rgb(122, 74, 0)
        private val SESSION_ERROR = Color.rgb(179, 38, 30)

        const val HOME_URL = "https://muse.ai"
        private const val BRIDGE_NAME = "KharuiDL"
        private const val REQUEST_STORAGE = 7
        private const val REQUEST_MEDIA = 8
        private const val REQUEST_FILE_CHOOSER = 9
        private const val MENU_HOME = 1
        private const val MENU_BROWSER = 2
        private const val MENU_MEDIA = 3
        private const val MENU_SLEEP = 4
        private const val MENU_CLEAR = 5
    }
}
