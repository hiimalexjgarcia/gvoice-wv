package app.gvoicewv.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.gvoicewv.call.CallAudioRoute
import app.gvoicewv.call.CallUiState
import app.gvoicewv.data.LayoutMode
import app.gvoicewv.data.ThemeMode
import app.gvoicewv.data.WrapperSettings
import app.gvoicewv.web.OriginPolicy
import app.gvoicewv.web.WebEngineUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GVoiceAppScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun setGVoiceContent(
        uiState: WebEngineUiState = WebEngineUiState(isLoading = false),
        isOnline: Boolean = true,
        settings: WrapperSettings = WrapperSettings(),
        notificationsAllowed: Boolean = true,
        ignoringBatteryOptimizations: Boolean = true,
        callUiState: CallUiState = CallUiState(),
        onSelectLayoutMode: (LayoutMode) -> Unit = {},
        onSelectThemeMode: (ThemeMode) -> Unit = {},
        onToggleBackgroundNotifications: (Boolean) -> Unit = {},
        onRequestNotificationPermission: () -> Unit = {},
        onOpenBatterySettings: () -> Unit = {},
        onQuickNavigate: (String) -> Unit = {},
        onReload: () -> Unit = {},
        onOpenExternalBrowser: (String) -> Unit = {},
        onDismissAuthBanner: () -> Unit = {},
        onToggleCallSpeaker: () -> Unit = {},
        onSelectCallRoute: (CallAudioRoute) -> Unit = {},
        onEndActiveCall: () -> Unit = {},
    ) {
        composeRule.setContent {
            GVoiceTheme {
                GVoiceAppScreen(
                    uiState = uiState,
                    isOnline = isOnline,
                    settings = settings,
                    notificationsAllowed = notificationsAllowed,
                    ignoringBatteryOptimizations = ignoringBatteryOptimizations,
                    snackbarHostState = SnackbarHostState(),
                    onSelectLayoutMode = onSelectLayoutMode,
                    onSelectThemeMode = onSelectThemeMode,
                    onToggleBackgroundNotifications = onToggleBackgroundNotifications,
                    onRequestNotificationPermission = onRequestNotificationPermission,
                    onOpenBatterySettings = onOpenBatterySettings,
                    onQuickNavigate = onQuickNavigate,
                    onReload = onReload,
                    onOpenExternalBrowser = onOpenExternalBrowser,
                    onDismissAuthBanner = onDismissAuthBanner,
                    callUiState = callUiState,
                    onToggleCallSpeaker = onToggleCallSpeaker,
                    onSelectCallRoute = onSelectCallRoute,
                    onEndActiveCall = onEndActiveCall,
                    webContent = { Text("WebView Placeholder") },
                )
            }
        }
    }

    @Test
    fun optionsTriggerOpensSheetAndDelegatesLayoutThemeAndQuickJump() {
        var selectedLayout: LayoutMode? = null
        var selectedTheme: ThemeMode? = null
        var quickNavigatedUrl: String? = null

        setGVoiceContent(
            onSelectLayoutMode = { selectedLayout = it },
            onSelectThemeMode = { selectedTheme = it },
            onQuickNavigate = { quickNavigatedUrl = it },
        )

        composeRule.onNodeWithContentDescription("Open GVoice WV options").performClick()
        composeRule.onNodeWithText("GVoice WV Options").assertIsDisplayed()
        composeRule.onNodeWithText("Online").assertIsDisplayed()

        composeRule.onNodeWithText("Desktop").performClick()
        assertEquals(LayoutMode.DESKTOP_WIDE, selectedLayout)

        composeRule.onNodeWithText("Dark").performClick()
        assertEquals(ThemeMode.DARK, selectedTheme)

        composeRule.onNodeWithText("Calls").performClick()
        assertEquals("https://voice.google.com/u/0/calls", quickNavigatedUrl)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("GVoice WV Options").assertDoesNotExist()
    }

    @Test
    fun optionsSheetReloadAndOpenExternalActionsCloseSheetAndInvokeCallbacks() {
        var reloadCount = 0
        var openedExternalUrl: String? = null
        val activeUrl = "${OriginPolicy.VOICE_HOME_URL}u/0/messages"

        setGVoiceContent(
            uiState = WebEngineUiState(currentUrl = activeUrl, isLoading = false),
            onReload = { reloadCount++ },
            onOpenExternalBrowser = { openedExternalUrl = it },
        )

        composeRule.onNodeWithContentDescription("Open GVoice WV options").performClick()
        composeRule.onNodeWithText("Reload page").performScrollTo().performClick()
        assertEquals(1, reloadCount)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("GVoice WV Options").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Open GVoice WV options").performClick()
        composeRule.onNodeWithText("Open in external browser").performScrollTo().performClick()
        assertEquals(activeUrl, openedExternalUrl)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("GVoice WV Options").assertDoesNotExist()
    }

    @Test
    fun notificationAndBatteryGuidanceVisibilityAndCallbacks() {
        var permissionRequested = 0
        var batterySettingsOpened = 0
        var toggledBackgroundNotifications: Boolean? = null

        setGVoiceContent(
            settings = WrapperSettings(backgroundNotifications = true),
            notificationsAllowed = false,
            ignoringBatteryOptimizations = false,
            onRequestNotificationPermission = { permissionRequested++ },
            onOpenBatterySettings = { batterySettingsOpened++ },
            onToggleBackgroundNotifications = { toggledBackgroundNotifications = it },
        )

        composeRule.onNodeWithContentDescription("Open GVoice WV options").performClick()

        composeRule.onNodeWithText("Background notifications").performScrollTo().performClick()
        assertEquals(false, toggledBackgroundNotifications)

        composeRule.onNodeWithText("Allow notifications").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, permissionRequested)

        composeRule.onNodeWithText("Unrestricted battery recommended").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, batterySettingsOpened)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("GVoice WV Options").assertDoesNotExist()
    }

    @Test
    fun notificationAndBatteryPromptsHiddenWhenPermissionsSatisfied() {
        setGVoiceContent(
            settings = WrapperSettings(backgroundNotifications = true),
            notificationsAllowed = true,
            ignoringBatteryOptimizations = true,
        )

        composeRule.onNodeWithContentDescription("Open GVoice WV options").performClick()
        composeRule.onNodeWithText("GVoice WV Options").assertIsDisplayed()
        composeRule.onNodeWithText("Allow notifications").assertDoesNotExist()
        composeRule.onNodeWithText("Unrestricted battery recommended").assertDoesNotExist()
    }

    @Test
    fun offlinePillShownWithoutPageError() {
        setGVoiceContent(
            uiState = WebEngineUiState(isLoading = false, pageError = null),
            isOnline = false,
        )

        composeRule.onNodeWithText("Offline — waiting for network").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Open GVoice WV options").assertIsDisplayed()
    }

    @Test
    fun pageErrorScreenDisplaysErrorAndSupportsRetryAndOptions() {
        var reloadCount = 0
        val errorMessage = "net::ERR_INTERNET_DISCONNECTED"

        setGVoiceContent(
            uiState = WebEngineUiState(isLoading = false, pageError = errorMessage),
            isOnline = false,
            onReload = { reloadCount++ },
        )

        composeRule.onNodeWithText("Unable to load page").assertIsDisplayed()
        composeRule.onNodeWithText(errorMessage).assertIsDisplayed()
        composeRule.onNodeWithText(
            "No internet connection detected. The page will reload automatically when you are back online.",
        ).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Open GVoice WV options").assertDoesNotExist()

        composeRule.onNodeWithText("Retry").performClick()
        assertEquals(1, reloadCount)

        composeRule.onNodeWithText("Options").performClick()
        composeRule.onNodeWithText("GVoice WV Options").assertIsDisplayed()
        composeRule.onNodeWithText("Offline").assertIsDisplayed()
    }

    @Test
    fun authBlockedBannerInvokesOpenExternalAndDismiss() {
        var openedExternalUrl: String? = null
        var dismissCount = 0
        val authUrl = "https://accounts.google.com/v3/signin"
        val bannerMessage = "Authentication failed in embedded WebView."

        setGVoiceContent(
            uiState = WebEngineUiState(
                currentUrl = authUrl,
                isLoading = false,
                authBlockedMessage = bannerMessage,
            ),
            onOpenExternalBrowser = { openedExternalUrl = it },
            onDismissAuthBanner = { dismissCount++ },
        )

        composeRule.onNodeWithText("Google Sign-In blocked in embedded WebView").assertIsDisplayed()
        composeRule.onNodeWithText(bannerMessage).assertIsDisplayed()

        composeRule.onNodeWithText("Open in external browser").performClick()
        assertEquals(authUrl, openedExternalUrl)

        composeRule.onNodeWithText("Dismiss").performClick()
        assertEquals(1, dismissCount)
    }

    @Test
    fun activeCallAudioBarHandlesBluetoothSpeakerHeadsetAndEndCall() {
        var speakerToggles = 0
        var selectedRoute: CallAudioRoute? = null
        var endCallClicks = 0

        setGVoiceContent(
            callUiState = CallUiState(
                isCallActive = true,
                activeRoute = CallAudioRoute.BLUETOOTH,
                availableRoutes = setOf(
                    CallAudioRoute.EARPIECE,
                    CallAudioRoute.SPEAKER,
                    CallAudioRoute.BLUETOOTH,
                ),
            ),
            onToggleCallSpeaker = { speakerToggles++ },
            onSelectCallRoute = { selectedRoute = it },
            onEndActiveCall = { endCallClicks++ },
        )

        composeRule.onNode(hasText("Speaker") and hasClickAction()).performClick()
        assertEquals(1, speakerToggles)

        composeRule.onNode(hasText("Bluetooth") and hasClickAction()).performClick()
        assertEquals(CallAudioRoute.EARPIECE, selectedRoute)

        composeRule.onNodeWithContentDescription("End call").performClick()
        assertEquals(1, endCallClicks)
    }

    @Test
    fun activeCallAudioBarHandlesWiredHeadsetRouteSelection() {
        var selectedRoute: CallAudioRoute? = null

        setGVoiceContent(
            callUiState = CallUiState(
                isCallActive = true,
                activeRoute = CallAudioRoute.EARPIECE,
                availableRoutes = setOf(
                    CallAudioRoute.EARPIECE,
                    CallAudioRoute.SPEAKER,
                    CallAudioRoute.WIRED_HEADSET,
                ),
            ),
            onSelectCallRoute = { selectedRoute = it },
        )

        composeRule.onNode(hasText("Headset") and hasClickAction()).performClick()
        assertEquals(CallAudioRoute.WIRED_HEADSET, selectedRoute)
    }
}
