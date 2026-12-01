package app.gvoicewv

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import app.gvoicewv.data.AppPreferences
import app.gvoicewv.data.ThemeMode
import app.gvoicewv.data.WrapperSettings
import app.gvoicewv.intent.InboundRoute
import app.gvoicewv.intent.IntentRouter
import app.gvoicewv.network.ConnectivityMonitor
import app.gvoicewv.notification.KeepAliveService
import app.gvoicewv.notification.NotificationHelper
import app.gvoicewv.ui.GVoiceAppScreen
import app.gvoicewv.ui.GVoiceTheme
import app.gvoicewv.web.OriginPolicy
import app.gvoicewv.web.SystemWebViewEngine
import app.gvoicewv.web.WebEngineHost
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/**
 * Single-activity host for GVoice WV, preserving the embedded WebView across configuration
 * changes and routing inbound DIAL, SENDTO, and SEND intents into Google Voice.
 */
class MainActivity : ComponentActivity() {

    private lateinit var appPreferences: AppPreferences
    private lateinit var webEngine: SystemWebViewEngine
    private lateinit var connectivityMonitor: ConnectivityMonitor

    private val settingsState = mutableStateOf(WrapperSettings())
    private val systemNightState = mutableStateOf(false)
    private val notificationsAllowedState = mutableStateOf(false)
    private val ignoringBatteryState = mutableStateOf(true)
    private val snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    private var prefsLoaded = false
    private var initialLoadStarted = false
    private var openSettingsIfNotifDenied = false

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

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { !prefsLoaded }

        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        NotificationHelper.ensureChannels(this)

        appPreferences = AppPreferences(applicationContext)
        connectivityMonitor = ConnectivityMonitor(applicationContext)
        systemNightState.value = SystemWebViewEngine.isNightModeActive(this)
        notificationsAllowedState.value = NotificationHelper.canPostNotifications(this)
        ignoringBatteryState.value = isIgnoringBatteryOptimizations()
        webEngine = WebEngineHost.attach(this) {
            requestNotificationsPermission(fromUserButton = false)
        }
        webEngine.syncNotificationPermission()

        lifecycle.addObserver(
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    webEngine.flushCookies()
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
                val uiState by webEngine.state.collectAsStateWithLifecycle()
                val isOnline by connectivityMonitor.isOnline.collectAsStateWithLifecycle()
                val snackbarHostState = remember { SnackbarHostState() }

                LaunchedEffect(Unit) {
                    snackbarEvents.collect { message ->
                        snackbarHostState.showSnackbar(message)
                    }
                }

                BackHandler(enabled = uiState.canGoBack) {
                    webEngine.goBack()
                }

                GVoiceAppScreen(
                    uiState = uiState,
                    isOnline = isOnline,
                    settings = settings,
                    notificationsAllowed = notificationsAllowed,
                    ignoringBatteryOptimizations = ignoringBattery,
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
                    onQuickNavigate = { url -> webEngine.loadUrl(url) },
                    onReload = { webEngine.reload() },
                    onOpenExternalBrowser = ::openExternalUrl,
                    onDismissAuthBanner = { webEngine.dismissAuthBlockedBanner() },
                    webContent = { modifier ->
                        AndroidView(
                            factory = { webEngine.webView },
                            modifier = modifier,
                        )
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshNotificationAndBatteryStates()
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
        if (::connectivityMonitor.isInitialized) {
            connectivityMonitor.unregister()
        }
        if (::webEngine.isInitialized) {
            WebEngineHost.detach(
                activity = this,
                keepAliveInBackground = isChangingConfigurations || settingsState.value.backgroundNotifications,
            )
        }
        super.onDestroy()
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
        if (incoming?.action == NotificationHelper.ACTION_OPEN_NOTIFICATION) {
            val notifKey = incoming.getStringExtra(NotificationHelper.EXTRA_NOTIF_KEY)
            val tag = incoming.getStringExtra(NotificationHelper.EXTRA_NOTIF_TAG)
            val categoryName = incoming.getStringExtra(NotificationHelper.EXTRA_NOTIF_CATEGORY)
            NotificationHelper.cancelWebNotification(this, tag)
            webEngine.handleNotificationOpen(notifKey, categoryName)
            return
        }

        val sharedText = incoming?.getStringExtra(Intent.EXTRA_TEXT)
            ?: incoming?.getStringExtra("sms_body")

        when (val route = IntentRouter.route(incoming?.action, incoming?.dataString, sharedText)) {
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
                    snackbarEvents.tryEmit(notice)
                }
            }
            InboundRoute.Default -> {
                webEngine.loadUrl(InboundRoute.Default.TARGET_URL)
            }
        }
    }

    private fun isExplicitInboundAction(incoming: Intent?): Boolean {
        if (incoming?.action == NotificationHelper.ACTION_OPEN_NOTIFICATION) return true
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

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return powerManager.isIgnoringBatteryOptimizations(packageName)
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
