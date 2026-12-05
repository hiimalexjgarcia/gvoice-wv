package app.gvoicewv

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.webkit.ValueCallback
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.gvoicewv.call.CallSessionCoordinator
import app.gvoicewv.account.Account
import app.gvoicewv.account.AccountRegistry
import app.gvoicewv.data.AppPreferences
import app.gvoicewv.data.ThemeMode
import app.gvoicewv.data.WrapperSettings
import app.gvoicewv.download.DownloadEvent
import app.gvoicewv.download.DownloadFailureReason
import app.gvoicewv.intent.InboundRoute
import app.gvoicewv.intent.IntentRouter
import app.gvoicewv.network.ConnectivityMonitor
import app.gvoicewv.notification.KeepAliveService
import app.gvoicewv.notification.NotificationHelper
import app.gvoicewv.ui.GVoiceAppScreen
import app.gvoicewv.ui.GVoiceTheme
import app.gvoicewv.web.FileChooserSpec
import app.gvoicewv.web.OriginPolicy
import app.gvoicewv.web.SystemWebViewEngine
import app.gvoicewv.web.VisualMediaFilter
import app.gvoicewv.web.VoiceWebScripts
import app.gvoicewv.web.WebEngineHost
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/**
 * Single-activity host for GVoice WV, preserving the embedded WebView across configuration
 * changes and routing inbound DIAL, SENDTO, and SEND intents into Google Voice.
 */
class MainActivity : ComponentActivity() {

    private data class UiNotice(
        val message: String,
        val actionLabel: String? = null,
        val onAction: (() -> Unit)? = null,
    )

    private lateinit var appPreferences: AppPreferences
    private lateinit var accountRegistry: AccountRegistry
    private lateinit var webEngine: SystemWebViewEngine
    private lateinit var connectivityMonitor: ConnectivityMonitor

    private val settingsState = mutableStateOf(WrapperSettings())
    private val accountsState = mutableStateOf<List<Account>>(emptyList())
    private val activeAccountIdState = mutableStateOf(Account.DEFAULT_ID)
    private val systemNightState = mutableStateOf(false)
    private val notificationsAllowedState = mutableStateOf(false)
    private val ignoringBatteryState = mutableStateOf(true)
    private val displayOverOtherAppsState = mutableStateOf(true)
    private val snackbarEvents = MutableSharedFlow<UiNotice>(extraBufferCapacity = 8)
    private var prefsLoaded = false
    private var initialLoadStarted = false
    private var openSettingsIfNotifDenied = false
    private var pendingFilePathCallback: ValueCallback<Array<Uri>>? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val shouldOpenSettings = !granted &&
                openSettingsIfNotifDenied &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            openSettingsIfNotifDenied = false
            refreshNotificationAndBatteryStates()
            if (shouldOpenSettings) {
                openAppNotificationSettings()
            }
        }

    private val pickSingleVisualMediaLauncher =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            deliverFileChooserResult(if (uri != null) arrayOf(uri) else null)
        }

    private val pickMultipleVisualMediaLauncher =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
            deliverFileChooserResult(uris.takeIf { it.isNotEmpty() }?.toTypedArray())
        }

    private val getSingleContentLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            deliverFileChooserResult(if (uri != null) arrayOf(uri) else null)
        }

    private val getMultipleContentsLauncher =
        registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
            deliverFileChooserResult(uris.takeIf { it.isNotEmpty() }?.toTypedArray())
        }

    private val audioPermissionsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val recordAudioGranted = grants[Manifest.permission.RECORD_AUDIO] == true ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (::webEngine.isInitialized) {
                webEngine.onAudioPermissionsResult(recordAudioGranted)
            }
            if (!recordAudioGranted) {
                val showRationale = shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
                snackbarEvents.tryEmit(
                    UiNotice(
                        message = getString(R.string.mic_permission_required),
                        actionLabel = if (!showRationale) getString(R.string.open_settings_action) else null,
                        onAction = if (!showRationale) ::openAppDetailsSettings else null,
                    ),
                )
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { !prefsLoaded }

        super.onCreate(savedInstanceState)
        if (intent?.action == NotificationHelper.ACTION_INCOMING_CALL_FULL_SCREEN ||
            intent?.action == NotificationHelper.ACTION_ANSWER_INCOMING_CALL
        ) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        enableEdgeToEdge()
        NotificationHelper.ensureChannels(this)

        appPreferences = AppPreferences(applicationContext)
        accountRegistry = AccountRegistry(applicationContext)
        connectivityMonitor = ConnectivityMonitor(applicationContext)
        systemNightState.value = VoiceWebScripts.isNightModeActive(this)
        notificationsAllowedState.value = NotificationHelper.canPostNotifications(this)
        ignoringBatteryState.value = isIgnoringBatteryOptimizations()
        displayOverOtherAppsState.value = Settings.canDrawOverlays(this)
        webEngine = WebEngineHost.attach(
            activity = this,
            labels = accountsState.value.associate { it.id to it.label },
            onRequestNotificationPermission = { requestNotificationsPermission(fromUserButton = false) },
            onShowFileChooser = ::launchFileChooser,
            onDownloadEvent = ::handleDownloadEvent,
            onRequestAudioPermissions = ::requestAudioPermissions,
        )
        webEngine.syncNotificationPermission()
        webEngine.syncMicrophonePermission()

        lifecycleScope.launch {
            accountRegistry.accounts.collect { accounts ->
                accountsState.value = accounts
                WebEngineHost.setAccountLabels(accounts.associate { it.id to it.label })
            }
        }
        lifecycleScope.launch {
            accountRegistry.activeAccountId.collect { accountId ->
                if (accountId != activeAccountIdState.value) {
                    switchAccount(accountId)
                }
            }
        }

        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        WebEngineHost.moveToHost()
                        CallSessionCoordinator.setAppForeground(true)
                        WebEngineHost.setAppForeground(true)
                        // Keep non-active accounts "visible" in overlay windows so they keep
                        // receiving messages/calls while the user views another account.
                        if (Settings.canDrawOverlays(this)) {
                            WebEngineHost.moveInactiveToBackgroundWindow()
                        }
                        displayOverOtherAppsState.value = Settings.canDrawOverlays(this)
                    }

                    Lifecycle.Event.ON_STOP -> {
                        CallSessionCoordinator.setAppForeground(false)
                        WebEngineHost.setAppForeground(false)
                        WebEngineHost.flushAllCookies()
                        if (shouldKeepAliveInBackground()) {
                            // Keep ALL accounts syncing (including the active one) while minimized.
                            WebEngineHost.moveAllToBackgroundWindow()
                        }
                    }

                    else -> Unit
                }
            },
        )

        addOnNewIntentListener { newIntent ->
            setIntent(newIntent)
            handleInboundIntent(newIntent)
        }

        lifecycleScope.launch {
            var wasOnline: Boolean? = null
            connectivityMonitor.isOnline.collect { online ->
                if (wasOnline == false && online && webEngine.state.value.pageError != null) {
                    webEngine.reload()
                }
                wasOnline = online
            }
        }

        lifecycleScope.launch {
            appPreferences.settings.collect { settings ->
                settingsState.value = settings
                webEngine.setLayoutMode(settings.layoutMode)
                applyThemeToSystemAndEngine(
                    themeMode = settings.themeMode,
                    effectiveDark = isEffectiveDark(settings.themeMode, systemNightState.value),
                )
                KeepAliveService.sync(
                    applicationContext,
                    settings.backgroundNotifications && notificationsAllowedState.value,
                )
                if (!initialLoadStarted) {
                    initialLoadStarted = true
                    prefsLoaded = true
                    if (webEngine.webView.url.isNullOrBlank() || isExplicitInboundAction(intent)) {
                        handleInboundIntent(intent)
                    }
                }
            }
        }

        setContent {
            val settings by settingsState
            val systemNight by systemNightState
            val notificationsAllowed by notificationsAllowedState
            val ignoringBattery by ignoringBatteryState
            val effectiveDark = isEffectiveDark(settings.themeMode, systemNight)

            GVoiceTheme(darkTheme = effectiveDark) {
                key(activeAccountIdState.value) {
                val uiState by webEngine.state.collectAsStateWithLifecycle()
                val isOnline by connectivityMonitor.isOnline.collectAsStateWithLifecycle()
                val callUiState by CallSessionCoordinator.state.collectAsStateWithLifecycle()
                val snackbarHostState = remember { SnackbarHostState() }
                val showOverLockScreen = callUiState.isCallActive || callUiState.incomingCall != null

                LaunchedEffect(showOverLockScreen) {
                    setShowWhenLocked(showOverLockScreen)
                    setTurnScreenOn(showOverLockScreen)
                }

                LaunchedEffect(Unit) {
                    snackbarEvents.collect { notice ->
                        val result = snackbarHostState.showSnackbar(
                            message = notice.message,
                            actionLabel = notice.actionLabel,
                            withDismissAction = notice.actionLabel != null,
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            notice.onAction?.invoke()
                        }
                    }
                }

                BackHandler(enabled = uiState.canGoBack) {
                    webEngine.goBack()
                }

                GVoiceAppScreen(
                    uiState = uiState,
                    isOnline = isOnline,
                    settings = settings,
                    accounts = accountsState.value,
                    activeAccountId = activeAccountIdState.value,
                    onSelectAccount = { id -> lifecycleScope.launch { accountRegistry.setActive(id) } },
                    onAddAccount = { label -> lifecycleScope.launch { accountRegistry.addAccount(label) } },
                    onRemoveAccount = { id ->
                        lifecycleScope.launch {
                            WebEngineHost.removeAccount(id)
                            accountRegistry.removeAccount(id)
                        }
                    },
                    onToggleAccountNotifications = { id, enabled ->
                        lifecycleScope.launch { accountRegistry.setNotificationsEnabled(id, enabled) }
                    },
                    onRenameAccount = { id, name ->
                        lifecycleScope.launch {
                            accountRegistry.renameAccount(id, name)
                            WebEngineHost.setAccountLabels(accountsState.value.map {
                                if (it.id == id) it.copy(label = name.trim().ifBlank { it.label }) else it
                            }.associate { it.id to it.label })
                        }
                    },
                    notificationsAllowed = notificationsAllowed,
                    ignoringBatteryOptimizations = ignoringBattery,
                    canUseBackgroundWindow = displayOverOtherAppsState.value,
                    callUiState = callUiState,
                    snackbarHostState = snackbarHostState,
                    onSelectLayoutMode = { mode ->
                        lifecycleScope.launch {
                            appPreferences.setLayoutMode(mode)
                        }
                    },
                    onSelectThemeMode = { mode ->
                        lifecycleScope.launch {
                            appPreferences.setThemeMode(mode)
                        }
                    },
                    onToggleBackgroundNotifications = { enabled ->
                        lifecycleScope.launch {
                            appPreferences.setBackgroundNotifications(enabled)
                        }
                        if (enabled && !notificationsAllowedState.value) {
                            requestNotificationsPermission(fromUserButton = true)
                        }
                    },
                    onRequestNotificationPermission = {
                        requestNotificationsPermission(fromUserButton = true)
                    },
                    onOpenBatterySettings = ::openBatteryOptimizationSettings,
                    onOpenOverlaySettings = ::openOverlaySettings,
                    onToggleCallSpeaker = { CallSessionCoordinator.toggleSpeaker(applicationContext) },
                    onSelectCallRoute = { route -> CallSessionCoordinator.selectRoute(applicationContext, route) },
                    onEndActiveCall = { CallSessionCoordinator.requestEndCall(applicationContext) },
                    onQuickNavigate = { url -> webEngine.loadUrl(url) },
                    onReload = { webEngine.reload() },
                    onOpenExternalBrowser = ::openExternalUrl,
                    onDismissAuthBanner = { webEngine.dismissAuthBlockedBanner() },
                    webContent = { modifier ->
                        AndroidView(
                            factory = { webEngine.hostView },
                            modifier = modifier,
                        )
                    },
                )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationAndBatteryStates()
        displayOverOtherAppsState.value = Settings.canDrawOverlays(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val isNight = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        systemNightState.value = isNight
        applyThemeToSystemAndEngine(
            themeMode = settingsState.value.themeMode,
            effectiveDark = isEffectiveDark(settingsState.value.themeMode, isNight),
        )
    }

    override fun onDestroy() {
        pendingFilePathCallback?.onReceiveValue(null)
        pendingFilePathCallback = null
        if (::connectivityMonitor.isInitialized) {
            connectivityMonitor.unregister()
        }
        if (::webEngine.isInitialized) {
            WebEngineHost.detach(
                activity = this,
                keepAliveInBackground = isChangingConfigurations ||
                    settingsState.value.backgroundNotifications ||
                    CallSessionCoordinator.state.value.isCallActive ||
                    CallSessionCoordinator.state.value.incomingCall != null,
            )
        }
        super.onDestroy()
    }

    private fun shouldKeepAliveInBackground(): Boolean =
        settingsState.value.backgroundNotifications && notificationsAllowedState.value

    /**
     * Switches the foreground WebView to [accountId]'s already-loaded session and re-applies the
     * current layout, theme, and permission state so the newly shown account renders correctly.
     */
    private fun switchAccount(accountId: String) {
        if (!::webEngine.isInitialized) return
        webEngine = WebEngineHost.switchAccount(accountId)
        activeAccountIdState.value = accountId
        val settings = settingsState.value
        webEngine.setLayoutMode(settings.layoutMode)
        webEngine.setTheme(settings.themeMode, isEffectiveDark(settings.themeMode, systemNightState.value))
        WebEngineHost.setAppForeground(true)
        webEngine.syncNotificationPermission()
        webEngine.syncMicrophonePermission()
        // Keep other signed-in accounts "live" in overlay windows so they receive messages/calls.
        if (Settings.canDrawOverlays(this)) {
            WebEngineHost.moveInactiveToBackgroundWindow()
        }
    }

    private fun isEffectiveDark(themeMode: ThemeMode, systemNight: Boolean): Boolean =
        when (themeMode) {
            ThemeMode.SYSTEM -> systemNight
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }

    private fun applyThemeToSystemAndEngine(themeMode: ThemeMode, effectiveDark: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !effectiveDark
        controller.isAppearanceLightNavigationBars = !effectiveDark
        webEngine.setTheme(themeMode, effectiveDark)
    }

    private fun handleInboundIntent(incoming: Intent?) {
        when (incoming?.action) {
            NotificationHelper.ACTION_OPEN_NOTIFICATION -> {
                val notifKey = incoming.getStringExtra(NotificationHelper.EXTRA_NOTIF_KEY)
                val tag = incoming.getStringExtra(NotificationHelper.EXTRA_NOTIF_TAG)
                val categoryName = incoming.getStringExtra(NotificationHelper.EXTRA_NOTIF_CATEGORY)
                val notifAccount = incoming.getStringExtra(NotificationHelper.EXTRA_NOTIF_ACCOUNT)
                if (!notifAccount.isNullOrBlank()) {
                    switchAccount(notifAccount)
                }
                NotificationHelper.cancelWebNotification(this, tag, notifAccount)
                webEngine.handleNotificationOpen(notifKey, categoryName)
                return
            }

            NotificationHelper.ACTION_INCOMING_CALL_FULL_SCREEN -> {
                CallSessionCoordinator.state.value.accountId?.let { switchAccount(it) }
                if (webEngine.webView.url.isNullOrBlank()) {
                    webEngine.loadUrl(OriginPolicy.VOICE_HOME_URL)
                }
                return
            }

            NotificationHelper.ACTION_ANSWER_INCOMING_CALL -> {
                val ringingAccountId = CallSessionCoordinator.state.value.accountId
                CallSessionCoordinator.dismissIncomingCallNotification(this)
                if (ringingAccountId != null) {
                    switchAccount(ringingAccountId)
                }
                if (webEngine.webView.url.isNullOrBlank()) {
                    webEngine.loadUrl(OriginPolicy.VOICE_HOME_URL)
                }
                CallSessionCoordinator.answerIncomingCall(this)
                return
            }
        }

        val sharedText = incoming?.getStringExtra(Intent.EXTRA_TEXT)
            ?: incoming?.getStringExtra("sms_body")

        when (val route = IntentRouter.route(incoming?.action, incoming?.dataString, sharedText)) {
            is InboundRoute.OpenSection -> {
                webEngine.loadUrl(route.targetUrl)
            }
            is InboundRoute.Dial -> {
                webEngine.loadUrl(route.targetUrl)
            }
            is InboundRoute.ComposeMessage -> {
                webEngine.loadUrl(route.targetUrl)
                route.clipboardPrefill?.let { text ->
                    copyToClipboard(text)
                    val notice = if (!route.recipient.isNullOrBlank()) {
                        "${getString(R.string.clipboard_prefill_message)} (${route.recipient})"
                    } else {
                        getString(R.string.clipboard_prefill_message)
                    }
                    snackbarEvents.tryEmit(UiNotice(notice))
                }
            }
            InboundRoute.Default -> {
                webEngine.loadUrl(InboundRoute.Default.TARGET_URL)
            }
        }
    }

    private fun isExplicitInboundAction(incoming: Intent?): Boolean {
        val action = incoming?.action
        if (action == NotificationHelper.ACTION_OPEN_NOTIFICATION ||
            action == NotificationHelper.ACTION_INCOMING_CALL_FULL_SCREEN ||
            action == NotificationHelper.ACTION_ANSWER_INCOMING_CALL
        ) {
            return true
        }
        val sharedText = incoming?.getStringExtra(Intent.EXTRA_TEXT)
            ?: incoming?.getStringExtra("sms_body")
        return IntentRouter.route(incoming?.action, incoming?.dataString, sharedText) !is InboundRoute.Default
    }

    private fun refreshNotificationAndBatteryStates() {
        val allowed = NotificationHelper.canPostNotifications(this)
        notificationsAllowedState.value = allowed
        ignoringBatteryState.value = isIgnoringBatteryOptimizations()
        if (::webEngine.isInitialized) {
            webEngine.syncNotificationPermission()
            webEngine.syncMicrophonePermission()
        }
        if (prefsLoaded) {
            KeepAliveService.sync(
                applicationContext,
                settingsState.value.backgroundNotifications && allowed,
            )
        }
    }

    private fun requestNotificationsPermission(fromUserButton: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                refreshNotificationAndBatteryStates()
            } else {
                openSettingsIfNotifDenied = fromUserButton
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else if (!NotificationHelper.canPostNotifications(this)) {
            openAppNotificationSettings()
        } else {
            refreshNotificationAndBatteryStates()
        }
    }

    private fun requestAudioPermissions() {
        val toRequest = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            toRequest.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            toRequest.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (toRequest.isEmpty()) {
            webEngine.onAudioPermissionsResult(true)
        } else {
            audioPermissionsLauncher.launch(toRequest.toTypedArray())
        }
    }

    private fun openAppNotificationSettings() {
        val settingsIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
        val opened = runCatching { startActivity(settingsIntent) }.isSuccess
        if (!opened) {
            openAppDetailsSettings()
        }
    }

    private fun openBatteryOptimizationSettings() {
        val batteryIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        val opened = runCatching { startActivity(batteryIntent) }.isSuccess
        if (!opened) {
            openAppDetailsSettings()
        }
    }

    private fun openAppDetailsSettings() {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = "package:$packageName".toUri()
                },
            )
        }
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            "package:$packageName".toUri(),
        )
        val opened = runCatching { startActivity(intent) }.isSuccess
        if (!opened) {
            openAppDetailsSettings()
        }
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return powerManager.isIgnoringBatteryOptimizations(packageName)
    }

    private fun launchFileChooser(
        callback: ValueCallback<Array<Uri>>,
        spec: FileChooserSpec,
    ): Boolean {
        pendingFilePathCallback?.onReceiveValue(null)
        pendingFilePathCallback = callback

        val launched = runCatching {
            when (spec) {
                is FileChooserSpec.VisualMedia -> {
                    val mediaType = when (spec.filter) {
                        VisualMediaFilter.IMAGE_ONLY -> ActivityResultContracts.PickVisualMedia.ImageOnly
                        VisualMediaFilter.VIDEO_ONLY -> ActivityResultContracts.PickVisualMedia.VideoOnly
                        VisualMediaFilter.IMAGE_AND_VIDEO -> ActivityResultContracts.PickVisualMedia.ImageAndVideo
                    }
                    val request = PickVisualMediaRequest(mediaType)
                    if (spec.allowMultiple) {
                        pickMultipleVisualMediaLauncher.launch(request)
                    } else {
                        pickSingleVisualMediaLauncher.launch(request)
                    }
                }

                is FileChooserSpec.GenericContent -> {
                    if (spec.allowMultiple) {
                        getMultipleContentsLauncher.launch(spec.mimeType)
                    } else {
                        getSingleContentLauncher.launch(spec.mimeType)
                    }
                }
            }
        }.isSuccess

        if (!launched) {
            pendingFilePathCallback = null
            snackbarEvents.tryEmit(UiNotice(getString(R.string.file_picker_unavailable)))
        }
        return launched
    }

    private fun deliverFileChooserResult(uris: Array<Uri>?) {
        val callback = pendingFilePathCallback ?: return
        pendingFilePathCallback = null
        callback.onReceiveValue(uris)
    }

    private fun handleDownloadEvent(event: DownloadEvent) {
        when (event) {
            is DownloadEvent.Started -> {
                snackbarEvents.tryEmit(
                    UiNotice(getString(R.string.download_started, event.fileName)),
                )
            }

            is DownloadEvent.Saved -> {
                val uri = event.contentUri
                val mime = event.mimeType
                snackbarEvents.tryEmit(
                    UiNotice(
                        message = getString(R.string.download_saved, event.fileName),
                        actionLabel = getString(R.string.share_action),
                        onAction = { shareDownloadedFile(uri, mime) },
                    ),
                )
            }

            is DownloadEvent.Failed -> {
                val msgRes = if (event.reason == DownloadFailureReason.TOO_LARGE) {
                    R.string.download_too_large
                } else {
                    R.string.download_failed
                }
                snackbarEvents.tryEmit(UiNotice(getString(msgRes)))
            }
        }
    }

    private fun shareDownloadedFile(contentUri: Uri, mimeType: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, contentUri)
            clipData = ClipData.newRawUri("", contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, getString(R.string.share_chooser_title))
        runCatching { startActivity(chooser) }
    }

    private fun copyToClipboard(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Google Voice Message", text))
    }

    private fun openExternalUrl(rawUrl: String) {
        val target = rawUrl.ifBlank { OriginPolicy.VOICE_HOME_URL }
        val uri = target.toUri()
        val launchedCustomTab = runCatching {
            CustomTabsIntent.Builder()
                .setShowTitle(true)
                .build()
                .launchUrl(this, uri)
        }.isSuccess
        if (!launchedCustomTab) {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            }
        }
    }
}
