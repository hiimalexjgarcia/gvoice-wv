package app.gvoicewv.web

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.widget.FrameLayout
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.Profile
import androidx.webkit.ProfileStore
import androidx.webkit.ScriptHandler
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.gvoicewv.call.CallBridgeAction
import app.gvoicewv.call.CallBridgeParser
import app.gvoicewv.call.CallSessionCoordinator
import app.gvoicewv.data.LayoutMode
import app.gvoicewv.data.ThemeMode
import app.gvoicewv.download.DownloadBridgeParser
import app.gvoicewv.download.DownloadEvent
import app.gvoicewv.download.DownloadFilenameResolver
import app.gvoicewv.download.MediaDownloadManager
import app.gvoicewv.notification.BridgeIncomingAction
import app.gvoicewv.notification.NotificationBridgeParser
import app.gvoicewv.notification.NotificationHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject

/**
 * Default [WebEngineController] backed by Android System WebView + AndroidX WebKit.
 */
class SystemWebViewEngine(
    private val context: Context,
    private val profileName: String = Profile.DEFAULT_PROFILE_NAME,
    private val accountLabel: String = "",
    private val accountId: String = "",
    private val onRequestNotificationPermission: () -> Unit = {},
    private val onShowFileChooser: (ValueCallback<Array<Uri>>, FileChooserSpec) -> Boolean = { _, _ -> false },
    private val onDownloadEvent: (DownloadEvent) -> Unit = {},
    private val onRequestAudioPermissions: () -> Unit = {},
) : WebEngineController {

    private val appContext: Context = context.applicationContext
    private val _state = MutableStateFlow(WebEngineUiState())
    override val state: StateFlow<WebEngineUiState> = _state.asStateFlow()

    private val mediaDownloadManager = MediaDownloadManager(
        appContext = appContext,
        onEvent = { event -> onDownloadEvent(event) },
    )

    private val voiceUiFixesCssText: String by lazy { loadAsset("web/voice_ui_fixes.css") }
    private val voiceUiFixesJsText: String by lazy { loadAsset("web/voice_ui_fixes.js") }
    private val voiceUiFixesBaseScript: String by lazy {
        buildStyleAndScriptInjector(
            styleElementId = VoiceWebScripts.UI_FIXES_STYLE_ELEMENT_ID,
            css = voiceUiFixesCssText,
            js = voiceUiFixesJsText,
        )
    }
    private val notificationPolyfillJsText: String by lazy { loadAsset("web/notification_polyfill.js") }
    private val blobDownloadHelperJsText: String by lazy { loadAsset("web/blob_download_helper.js") }
    private val callLifecycleBridgeJsText: String by lazy { loadAsset("web/call_lifecycle_bridge.js") }
    private val mobileCssText: String by lazy { loadAsset("web/mobile_layout.css") }
    private val mobileJsText: String by lazy { loadAsset("web/mobile_layout.js") }
    private val mobileInjectionScript: String by lazy {
        buildStyleAndScriptInjector(
            styleElementId = VoiceWebScripts.MOBILE_STYLE_ELEMENT_ID,
            css = mobileCssText,
            js = mobileJsText,
        )
    }
    private var voiceUiFixesScriptHandler: ScriptHandler? = null
    private var notificationPolyfillScriptHandler: ScriptHandler? = null
    private var blobDownloadScriptHandler: ScriptHandler? = null
    private var callLifecycleScriptHandler: ScriptHandler? = null
    private var mobileCssScriptHandler: ScriptHandler? = null
    private val pendingPermissionRequests = mutableMapOf<String, JavaScriptReplyProxy>()
    private val audioPermissionGate = WebAudioPermissionGate(
        recordAudioGranted = { micPermissionGranted() },
        onRequestPermissions = { onRequestAudioPermissions() },
    )
    private var currentLayoutMode: LayoutMode? = null
    private var currentThemeMode: ThemeMode = ThemeMode.SYSTEM
    private var currentEffectiveDark: Boolean = VoiceWebScripts.isNightModeActive(context)
    private var isAppForeground: Boolean = true
    private var isDestroyed = false

    val webView: WebView = createConfiguredWebView()

    /**
     * Stable container returned to Compose. The WebView is temporarily moved out of this
     * container into [backgroundWindow] when the Activity is stopped, then moved back when the
     * Activity starts again.
     */
    val hostView: FrameLayout = FrameLayout(context).apply {
        addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private val backgroundWindow = BackgroundWebViewWindow(appContext)

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(): WebView {
        val view = WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundColor(if (currentEffectiveDark) VoiceWebScripts.DARK_WEBVIEW_BG_COLOR else Color.WHITE)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                @Suppress("DEPRECATION")
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                javaScriptCanOpenWindowsAutomatically = true
                setSupportMultipleWindows(true)
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
            }

            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
                WebSettingsCompat.setWebAuthenticationSupport(
                    settings,
                    WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP,
                )
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
                WebSettingsCompat.setSafeBrowsingEnabled(settings, true)
            }
            applyWebSettingsDarkConfig(settings, currentEffectiveDark)

            webViewClient = GVoiceWebViewClient(
                updateState = { transform -> _state.update(transform) },
                openExternalBrowser = ::openInExternalBrowser,
                dispatchSystemIntent = ::dispatchSystemScheme,
                flushCookies = ::flushCookies,
                onVoicePageFinished = ::ensureOriginScriptsApplied,
            )
            webChromeClient = GVoiceChromeClient(
                updateState = { transform -> _state.update(transform) },
                onNavigateInApp = ::loadUrl,
                onOpenExternalBrowser = ::openInExternalBrowser,
                onDispatchSystemIntent = ::dispatchSystemScheme,
                computeCanGoBack = GVoiceWebViewClient.Companion::computeCanGoBack,
                onShowFileChooser = onShowFileChooser,
                onAudioPermissionRequest = ::handleWebAudioPermissionRequest,
                onAudioPermissionRequestCanceled = ::handleWebAudioPermissionRequestCanceled,
            )

            setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                handleWebViewDownload(url, userAgent, contentDisposition, mimeType)
            }
        }

        registerOrUpdateVoiceUiFixesHandler(view)
        registerOrUpdateNotificationPolyfillHandler(view)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            blobDownloadScriptHandler = WebViewCompat.addDocumentStartJavaScript(
                view,
                blobDownloadHelperJsText,
                setOf(OriginPolicy.VOICE_ORIGIN),
            )
            callLifecycleScriptHandler = WebViewCompat.addDocumentStartJavaScript(
                view,
                callLifecycleBridgeJsText,
                setOf(OriginPolicy.VOICE_ORIGIN),
            )
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(
                view,
                JS_BRIDGE_NAME,
                setOf(OriginPolicy.VOICE_ORIGIN),
            ) { _, message, sourceOrigin, isMainFrame, replyProxy ->
                onBridgePostMessage(message, sourceOrigin, isMainFrame, replyProxy)
            }
            WebViewCompat.addWebMessageListener(
                view,
                JS_DOWNLOAD_BRIDGE_NAME,
                setOf(OriginPolicy.VOICE_ORIGIN),
            ) { _, message, sourceOrigin, isMainFrame, _ ->
                onDownloadBridgePostMessage(message, sourceOrigin, isMainFrame)
            }
            WebViewCompat.addWebMessageListener(
                view,
                JS_CALL_BRIDGE_NAME,
                setOf(OriginPolicy.VOICE_ORIGIN),
            ) { _, message, sourceOrigin, isMainFrame, _ ->
                onCallBridgePostMessage(message, sourceOrigin, isMainFrame)
            }
        }

        bindProfile(view)
        cookieManager().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }

        return view
    }

    override fun loadUrl(url: String) {
        if (isDestroyed) return
        val dest = OriginPolicy.classify(url)
        if (dest != OriginPolicy.Destination.VOICE_APP &&
            dest != OriginPolicy.Destination.GOOGLE_AUTH_OR_INFRA
        ) {
            return
        }
        _state.update { it.copy(pageError = null, isLoading = true, currentUrl = url) }
        webView.loadUrl(url)
    }

    override fun reload() {
        if (isDestroyed) return
        _state.update { it.copy(pageError = null, isLoading = true) }
        if (webView.url.isNullOrBlank()) {
            webView.loadUrl(_state.value.currentUrl)
        } else {
            webView.reload()
        }
    }

    override fun goBack(): Boolean {
        if (isDestroyed || !GVoiceWebViewClient.computeCanGoBack(webView)) return false
        webView.goBack()
        return true
    }

    override fun setLayoutMode(mode: LayoutMode) {
        val previousMode = currentLayoutMode
        if (isDestroyed || previousMode == mode) return
        currentLayoutMode = mode

        when (mode) {
            LayoutMode.MOBILE_OPTIMIZED -> {
                if (mobileCssScriptHandler == null &&
                    WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                ) {
                    mobileCssScriptHandler = WebViewCompat.addDocumentStartJavaScript(
                        webView,
                        mobileInjectionScript,
                        setOf(OriginPolicy.VOICE_ORIGIN),
                    )
                }
                if (OriginPolicy.classify(_state.value.currentUrl) == OriginPolicy.Destination.VOICE_APP) {
                    webView.evaluateJavascript(mobileInjectionScript, null)
                }
            }

            LayoutMode.DESKTOP_WIDE -> {
                removeMobileScriptHandler()
                if (OriginPolicy.classify(_state.value.currentUrl) == OriginPolicy.Destination.VOICE_APP) {
                    webView.evaluateJavascript("window.__gvoiceWvDisableMobile?.();", null)
                }
                if (previousMode != null) {
                    reload()
                }
            }
        }
    }

    override fun setTheme(themeMode: ThemeMode, effectiveDark: Boolean) {
        if (isDestroyed) return
        val changed = currentThemeMode != themeMode || currentEffectiveDark != effectiveDark
        currentThemeMode = themeMode
        currentEffectiveDark = effectiveDark

        webView.setBackgroundColor(if (effectiveDark) VoiceWebScripts.DARK_WEBVIEW_BG_COLOR else Color.WHITE)
        applyWebSettingsDarkConfig(webView.settings, effectiveDark)

        if (changed) {
            registerOrUpdateVoiceUiFixesHandler(webView)
        }

        val activeUrl = webView.url ?: _state.value.currentUrl
        if (OriginPolicy.classify(activeUrl) == OriginPolicy.Destination.VOICE_APP) {
            webView.evaluateJavascript(VoiceWebScripts.buildThemeApplyJsCall(themeMode, effectiveDark), null)
        }
    }

    override fun dismissAuthBlockedBanner() {
        _state.update { it.copy(authBlockedMessage = null) }
    }

    override fun flushCookies() {
        runCatching { cookieManager().flush() }
    }

    /**
     * Binds this engine's [WebView] to [profileName] so the session gets an isolated cookie
     * jar and storage. On engines without multi-profile support the WebView stays on the
     * process-wide default profile, matching the single-account behavior.
     */
    private fun bindProfile(targetView: WebView) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            WebViewCompat.setProfile(targetView, profileName)
        }
    }

    private fun cookieManager(): CookieManager =
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            ProfileStore.getInstance().getOrCreateProfile(profileName).getCookieManager()
        } else {
            CookieManager.getInstance()
        }

    /**
     * Moves the WebView back into the Activity container as the active (full-size) view.
     * Safe to call when the WebView was never moved out.
     */
    fun moveWebViewToHost() {
        if (isDestroyed) return
        backgroundWindow.detach(webView)
        webView.alpha = 1f
        if (webView.parent !== hostView) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            hostView.addView(
                webView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        } else {
            // Already in hostView but may be parked tiny; ensure full-size and on top.
            val lp = webView.layoutParams as? FrameLayout.LayoutParams
            if (lp == null || lp.width != ViewGroup.LayoutParams.MATCH_PARENT || lp.height != ViewGroup.LayoutParams.MATCH_PARENT) {
                webView.layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
            webView.bringToFront()
        }
    }

    /**
     * Keeps the WebView attached to the Activity host view but tiny (1px) so Chromium treats it
     * as visible. Used as a fallback when overlay permission is unavailable, so non-active accounts
     * can keep syncing while another account is shown.
     */
    fun parkInHostView() {
        if (isDestroyed) return
        backgroundWindow.detach(webView)
        val onePx = 1
        if (webView.parent !== hostView) {
            (webView.parent as? ViewGroup)?.removeView(webView)
            hostView.addView(
                webView,
                FrameLayout.LayoutParams(onePx, onePx),
            )
        } else {
            webView.layoutParams = FrameLayout.LayoutParams(onePx, onePx)
        }
        webView.alpha = 0.01f
    }

    /**
     * Moves the WebView into the small overlay window so Chromium keeps the page visible while
     * the Activity is stopped. Returns `false` when overlay permission has not been granted.
     */
    fun moveWebViewToBackgroundWindow(): Boolean {
        if (isDestroyed) return false
        if (backgroundWindow.isAttached) return true
        return backgroundWindow.attach(webView)
    }

    fun detachWebViewFromBackgroundWindow() {
        backgroundWindow.detach(webView)
    }

    var alpha: Float
        get() = webView.alpha
        set(value) { webView.alpha = value }

    fun detachWebViewFromHost() {
        if (webView.parent === hostView) {
            hostView.removeView(webView)
        }
    }

    fun canUseBackgroundWindow(): Boolean = backgroundWindow.canHost()

    override fun destroy() {
        if (isDestroyed) return
        isDestroyed = true
        pendingPermissionRequests.clear()
        denyAndClearAudioPermissionRequests()
        CallSessionCoordinator.onIncomingCallEnded(appContext, accountId)
        CallSessionCoordinator.onCallEnded(appContext, accountId)
        mediaDownloadManager.close()
        removeMobileScriptHandler()
        removeScriptHandler(voiceUiFixesScriptHandler)
        voiceUiFixesScriptHandler = null
        removeScriptHandler(notificationPolyfillScriptHandler)
        notificationPolyfillScriptHandler = null
        removeScriptHandler(blobDownloadScriptHandler)
        blobDownloadScriptHandler = null
        removeScriptHandler(callLifecycleScriptHandler)
        callLifecycleScriptHandler = null
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.removeWebMessageListener(webView, JS_BRIDGE_NAME)
            WebViewCompat.removeWebMessageListener(webView, JS_DOWNLOAD_BRIDGE_NAME)
            WebViewCompat.removeWebMessageListener(webView, JS_CALL_BRIDGE_NAME)
        }
        backgroundWindow.detach(webView)
        (webView.parent as? ViewGroup)?.removeView(webView)
        (hostView.parent as? ViewGroup)?.removeView(hostView)
        webView.stopLoading()
        webView.setDownloadListener(null)
        webView.webChromeClient = null
        webView.destroy()
    }

    fun onAudioPermissionsResult(recordAudioGranted: Boolean) {
        if (isDestroyed) {
            audioPermissionGate.denyAll()
            return
        }
        audioPermissionGate.resolvePending(recordAudioGranted)
        syncMicrophonePermission()
    }

    fun requestEndActiveCall(onResult: (Boolean) -> Unit) {
        evaluateVoiceBooleanJs("window.__gvoiceWvEndActiveCall?.();", onResult)
    }

    fun answerIncomingCall(onResult: (Boolean) -> Unit = {}) {
        evaluateVoiceBooleanJs("window.__gvoiceWvAnswerIncomingCall?.();", onResult)
    }

    fun declineIncomingCall(onResult: (Boolean) -> Unit = {}) {
        evaluateVoiceBooleanJs("window.__gvoiceWvDeclineIncomingCall?.();", onResult)
    }

    private fun evaluateVoiceBooleanJs(expression: String, onResult: (Boolean) -> Unit) {
        if (isDestroyed) {
            onResult(false)
            return
        }
        val activeUrl = webView.url ?: _state.value.currentUrl
        if (OriginPolicy.classify(activeUrl) != OriginPolicy.Destination.VOICE_APP) {
            onResult(false)
            return
        }
        webView.evaluateJavascript(expression) { result ->
            onResult(result == "true")
        }
    }

    /**
     * Syncs native Activity foreground/background state into the embedded WebView so
     * `document.hasFocus()` and window `focus`/`blur` events stay accurate for incoming
     * call notifications.
     */
    fun setAppForeground(isForeground: Boolean) {
        if (isDestroyed) return
        isAppForeground = isForeground
        registerOrUpdateNotificationPolyfillHandler(webView)
        val activeUrl = webView.url ?: _state.value.currentUrl
        if (OriginPolicy.classify(activeUrl) == OriginPolicy.Destination.VOICE_APP) {
            webView.evaluateJavascript(
                "window.__gvoiceWvSetAppForeground?.($isForeground);",
                null,
            )
        }
    }

    fun syncNotificationPermission() {
        if (isDestroyed) return
        val permState = NotificationHelper.jsPermissionState(appContext)
        registerOrUpdateNotificationPolyfillHandler(webView)
        if (pendingPermissionRequests.isNotEmpty()) {
            val pending = pendingPermissionRequests.toMap()
            pendingPermissionRequests.clear()
            pending.forEach { (reqId, proxy) ->
                replyPermission(proxy, reqId, permState)
            }
        }
        val activeUrl = webView.url ?: _state.value.currentUrl
        if (OriginPolicy.classify(activeUrl) == OriginPolicy.Destination.VOICE_APP) {
            webView.evaluateJavascript(
                "window.__gvoiceWvSetNotificationPermission?.(\"$permState\");",
                null,
            )
        }
    }

    /**
     * Pushes Android's `RECORD_AUDIO` grant state into both the document-start
     * polyfill script and the live Google Voice page so `navigator.permissions.query`
     * reflects `"granted"` once granted in the host app.
     */
    fun syncMicrophonePermission() {
        if (isDestroyed) return
        val micState = micPermissionJsState()
        registerOrUpdateNotificationPolyfillHandler(webView)
        val activeUrl = webView.url ?: _state.value.currentUrl
        if (OriginPolicy.classify(activeUrl) == OriginPolicy.Destination.VOICE_APP) {
            webView.evaluateJavascript(
                "window.__gvoiceWvSetMicrophonePermission?.(\"$micState\");",
                null,
            )
        }
    }

    fun handleNotificationOpen(notifKey: String?, categoryName: String?) {
        if (isDestroyed) return
        val fallbackUrl = NotificationBridgeParser.fallbackUrlFor(categoryName)
        val activeUrl = webView.url ?: _state.value.currentUrl
        if (notifKey.isNullOrBlank() || OriginPolicy.classify(activeUrl) != OriginPolicy.Destination.VOICE_APP) {
            loadUrl(fallbackUrl)
            return
        }
        val escapedKey = JSONObject.quote(notifKey)
        webView.evaluateJavascript("window.__gvoiceWvDispatchNotificationClick?.($escapedKey)") { result ->
            if (result != "true") {
                loadUrl(fallbackUrl)
            }
        }
    }

    private fun applyWebSettingsDarkConfig(settings: WebSettings, isDark: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, isDark)
            }
        } else {
            @Suppress("DEPRECATION")
            if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK_STRATEGY)) {
                WebSettingsCompat.setForceDarkStrategy(
                    settings,
                    WebSettingsCompat.DARK_STRATEGY_WEB_THEME_DARKENING_ONLY,
                )
            }
            @Suppress("DEPRECATION")
            if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
                WebSettingsCompat.setForceDark(
                    settings,
                    if (isDark) WebSettingsCompat.FORCE_DARK_ON else WebSettingsCompat.FORCE_DARK_OFF,
                )
            }
        }
    }

    private fun registerOrUpdateVoiceUiFixesHandler(targetView: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        removeScriptHandler(voiceUiFixesScriptHandler)
        voiceUiFixesScriptHandler = WebViewCompat.addDocumentStartJavaScript(
            targetView,
            buildVoiceUiFixesScript(currentThemeMode, currentEffectiveDark),
            setOf(OriginPolicy.VOICE_ORIGIN),
        )
    }

    private fun ensureOriginScriptsApplied(targetView: WebView) {
        if (isDestroyed) return
        // Clear the one-time init guard so the polyfill fully re-installs on every Voice page
        // load, including account switches where the SPA reloads without a new document context
        // but Google Voice's code may have replaced window.Notification with its own stub.
        targetView.evaluateJavascript("window.__gvoiceWvNotifPolyfillInit = false;", null)
        targetView.evaluateJavascript(buildNotificationPolyfillScript(), null)
        targetView.evaluateJavascript(blobDownloadHelperJsText, null)
        targetView.evaluateJavascript(callLifecycleBridgeJsText, null)
        targetView.evaluateJavascript(
            buildVoiceUiFixesScript(currentThemeMode, currentEffectiveDark),
            null,
        )
        if (currentLayoutMode == LayoutMode.MOBILE_OPTIMIZED) {
            targetView.evaluateJavascript(mobileInjectionScript, null)
        }
    }

    private fun registerOrUpdateNotificationPolyfillHandler(targetView: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        removeScriptHandler(notificationPolyfillScriptHandler)
        notificationPolyfillScriptHandler = WebViewCompat.addDocumentStartJavaScript(
            targetView,
            buildNotificationPolyfillScript(),
            setOf(OriginPolicy.VOICE_ORIGIN),
        )
    }

    private fun micPermissionGranted(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun micPermissionJsState(): String =
        if (micPermissionGranted()) "granted" else "prompt"

    private fun buildNotificationPolyfillScript(): String {
        val permLiteral = "\"${NotificationHelper.jsPermissionState(appContext)}\""
        val micPermLiteral = "\"${micPermissionJsState()}\""
        return "window.__gvoiceWvNotifPerm = $permLiteral;\n" +
            "window.__gvoiceWvMicPerm = $micPermLiteral;\n" +
            "window.__gvoiceWvAppForeground = $isAppForeground;\n" +
            notificationPolyfillJsText
    }

    private fun onBridgePostMessage(
        message: WebMessageCompat,
        sourceOrigin: Uri,
        isMainFrame: Boolean,
        replyProxy: JavaScriptReplyProxy,
    ) {
        if (isDestroyed || !isMainFrame) return
        if (OriginPolicy.classify(sourceOrigin.toString()) != OriginPolicy.Destination.VOICE_APP) return
        val payload = message.data ?: return
        val action = NotificationBridgeParser.parse(payload) ?: return

        when (action) {
            is BridgeIncomingAction.ShowNotification -> {
                NotificationHelper.showWebNotification(
                    context = appContext,
                    action = action,
                    accountLabel = accountLabel,
                    accountId = accountId,
                    decline = { declineIncomingCall() },
                )
            }

            is BridgeIncomingAction.CloseNotification -> {
                NotificationHelper.cancelWebNotification(appContext, action.tag, accountId)
                CallSessionCoordinator.onWebNotificationClosed(appContext, action.tag)
            }

            is BridgeIncomingAction.RequestPermission -> {
                if (NotificationHelper.canPostNotifications(appContext) ||
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                ) {
                    replyPermission(replyProxy, action.requestId, NotificationHelper.jsPermissionState(appContext))
                } else {
                    pendingPermissionRequests[action.requestId] = replyProxy
                    onRequestNotificationPermission()
                }
            }
        }
    }

    private fun onDownloadBridgePostMessage(
        message: WebMessageCompat,
        sourceOrigin: Uri,
        isMainFrame: Boolean,
    ) {
        if (isDestroyed || !isMainFrame) return
        if (OriginPolicy.classify(sourceOrigin.toString()) != OriginPolicy.Destination.VOICE_APP) return
        val payload = message.data ?: return
        val action = DownloadBridgeParser.parse(payload) ?: return
        mediaDownloadManager.handleBridgeAction(action)
    }

    private fun onCallBridgePostMessage(
        message: WebMessageCompat,
        sourceOrigin: Uri,
        isMainFrame: Boolean,
    ) {
        if (isDestroyed || !isMainFrame) return
        if (OriginPolicy.classify(sourceOrigin.toString()) != OriginPolicy.Destination.VOICE_APP) return
        val payload = message.data ?: return
        when (val action = CallBridgeParser.parse(payload)) {
            CallBridgeAction.CallStarted -> CallSessionCoordinator.onCallStarted(appContext, accountId, accountLabel)
            CallBridgeAction.CallEnded -> CallSessionCoordinator.onCallEnded(appContext, accountId)
            is CallBridgeAction.IncomingCallStarted -> {
                CallSessionCoordinator.onIncomingCallStarted(
                    context = appContext,
                    accountId = accountId,
                    accountLabel = accountLabel,
                    callerTitle = action.callerTitle,
                    callerSubtitle = action.callerSubtitle,
                    decline = { declineIncomingCall() },
                )
            }
            CallBridgeAction.IncomingCallEnded -> CallSessionCoordinator.onIncomingCallEnded(appContext, accountId)
            null -> Unit
        }
    }

    private fun handleWebAudioPermissionRequest(request: PermissionRequest) {
        if (isDestroyed) {
            runCatching { request.deny() }
            return
        }
        audioPermissionGate.onRequest(request)
    }

    private fun handleWebAudioPermissionRequestCanceled(request: PermissionRequest) {
        audioPermissionGate.onCanceled(request)
    }

    private fun denyAndClearAudioPermissionRequests() {
        audioPermissionGate.denyAll()
    }

    private fun handleWebViewDownload(
        rawUrl: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
    ) {
        if (isDestroyed) return
        val targetUrl = rawUrl?.trim().orEmpty()
        if (targetUrl.isEmpty()) return

        val activeUrl = webView.url ?: _state.value.currentUrl
        val isVoiceActive = OriginPolicy.classify(activeUrl) == OriginPolicy.Destination.VOICE_APP

        when {
            targetUrl.startsWith("blob:", ignoreCase = true) -> {
                if (!isVoiceActive) return
                val suggestedName = if (!contentDisposition.isNullOrBlank()) {
                    DownloadFilenameResolver.resolve(null, contentDisposition, mimeType)
                } else {
                    ""
                }
                val jsCall =
                    "window.__gvoiceWvExportBlob?.(${JSONObject.quote(targetUrl)}, ${JSONObject.quote(suggestedName)}, ${JSONObject.quote(mimeType.orEmpty())});"
                webView.evaluateJavascript(jsCall, null)
            }

            targetUrl.startsWith("data:", ignoreCase = true) -> {
                if (!isVoiceActive) return
                mediaDownloadManager.saveDataUri(targetUrl, contentDisposition, mimeType)
            }

            else -> {
                val dest = OriginPolicy.classify(targetUrl)
                if (dest != OriginPolicy.Destination.VOICE_APP &&
                    dest != OriginPolicy.Destination.GOOGLE_AUTH_OR_INFRA &&
                    dest != OriginPolicy.Destination.EXTERNAL_BROWSER
                ) {
                    return
                }
                mediaDownloadManager.enqueueHttpsDownload(
                    url = targetUrl,
                    userAgent = userAgent,
                    contentDisposition = contentDisposition,
                    mimeType = mimeType,
                )
            }
        }
    }

    private fun replyPermission(
        replyProxy: JavaScriptReplyProxy,
        requestId: String,
        permState: String,
    ) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        val payload = JSONObject()
            .put("type", "permission")
            .put("requestId", requestId)
            .put("permission", permState)
            .toString()
        runCatching { replyProxy.postMessage(payload) }
    }

    private fun buildVoiceUiFixesScript(themeMode: ThemeMode, effectiveDark: Boolean): String {
        val modeLiteral = "\"${VoiceWebScripts.toJsThemeMode(themeMode)}\""
        return "window.__gvoiceWvDesiredTheme = { mode: $modeLiteral, dark: $effectiveDark };\n$voiceUiFixesBaseScript"
    }

    private fun removeMobileScriptHandler() {
        removeScriptHandler(mobileCssScriptHandler)
        mobileCssScriptHandler = null
    }

    private fun removeScriptHandler(handler: ScriptHandler?) {
        if (handler != null && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            handler.remove()
        }
    }

    private fun openInExternalBrowser(url: String) {
        val uri = url.toUri()
        val isActivityContext = hasActivityContext()
        val launchedCustomTab = runCatching {
            val customTabsIntent = CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
            if (!isActivityContext) {
                customTabsIntent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            customTabsIntent.launchUrl(context, uri)
        }.isSuccess
        if (!launchedCustomTab) {
            runCatching {
                val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    if (!isActivityContext) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(viewIntent)
            }
        }
    }

    private fun dispatchSystemScheme(url: String) {
        val uri = url.toUri()
        val action = if (uri.scheme.equals("tel", ignoreCase = true)) {
            Intent.ACTION_DIAL
        } else {
            Intent.ACTION_VIEW
        }
        val isActivityContext = hasActivityContext()
        runCatching {
            val schemeIntent = Intent(action, uri).apply {
                if (!isActivityContext) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(schemeIntent)
        }
    }

    private fun hasActivityContext(): Boolean {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return true
            current = current.baseContext
        }
        return current is Activity
    }

    private fun loadAsset(assetPath: String): String =
        VoiceWebScripts.loadAssetText(appContext, assetPath)

    private fun buildStyleAndScriptInjector(
        styleElementId: String,
        css: String,
        js: String,
    ): String = VoiceWebScripts.buildStyleAndScriptInjector(styleElementId, css, js)

    companion object {
        private const val JS_BRIDGE_NAME = "GVoiceNativeBridge"
        private const val JS_DOWNLOAD_BRIDGE_NAME = "GVoiceDownloadBridge"
        private const val JS_CALL_BRIDGE_NAME = "GVoiceCallBridge"
    }
}
