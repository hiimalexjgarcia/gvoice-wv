package app.gvoicewv.ui

import android.os.Build
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.gvoicewv.R
import app.gvoicewv.account.Account
import app.gvoicewv.call.CallAudioRoute
import app.gvoicewv.call.CallUiState
import app.gvoicewv.data.LayoutMode
import app.gvoicewv.data.ThemeMode
import app.gvoicewv.data.WrapperSettings
import app.gvoicewv.web.WebEngineUiState
import kotlin.math.roundToInt

private val BrandPurple = Color(0xFF7C3AED)
private val LightFallbackColors = lightColorScheme(primary = BrandPurple)
private val DarkFallbackColors = darkColorScheme(primary = Color(0xFFA78BFA))

@Composable
fun GVoiceTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkFallbackColors
        else -> LightFallbackColors
    }
    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GVoiceAppScreen(
    uiState: WebEngineUiState,
    isOnline: Boolean,
    settings: WrapperSettings,
    accounts: List<Account> = emptyList(),
    activeAccountId: String = Account.DEFAULT_ID,
    onSelectAccount: (String) -> Unit = {},
    onAddAccount: (String) -> Unit = {},
    onRemoveAccount: (String) -> Unit = {},
    onToggleAccountNotifications: (String, Boolean) -> Unit = { _, _ -> },
    onRenameAccount: (String, String) -> Unit = { _, _ -> },
    notificationsAllowed: Boolean,
    ignoringBatteryOptimizations: Boolean,
    canUseBackgroundWindow: Boolean = true,
    snackbarHostState: SnackbarHostState,
    onSelectLayoutMode: (LayoutMode) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onToggleBackgroundNotifications: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit = {},
    onQuickNavigate: (String) -> Unit,
    onReload: () -> Unit,
    onOpenExternalBrowser: (String) -> Unit,
    onDismissAuthBanner: () -> Unit,
    callUiState: CallUiState = CallUiState(),
    onToggleCallSpeaker: () -> Unit = {},
    onSelectCallRoute: (CallAudioRoute) -> Unit = {},
    onEndActiveCall: () -> Unit = {},
    webContent: @Composable (Modifier) -> Unit,
) {
    var showOptionsSheet by rememberSaveable { mutableStateOf(false) }
    val imeVisible = WindowInsets.isImeVisible

    val density = LocalDensity.current
    val defaultOffsetPx = remember(density) { with(density) { 96.dp.toPx() } }
    val minOffsetPx = remember(density) { with(density) { 12.dp.toPx() } }
    val buttonSizePx = remember(density) { with(density) { 38.dp.toPx() } }
    var containerHeightPx by remember { mutableIntStateOf(0) }
    var verticalOffsetPx by rememberSaveable { mutableFloatStateOf(defaultOffsetPx) }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .onSizeChanged { size -> containerHeightPx = size.height },
        ) {
            webContent(Modifier.fillMaxSize())

            if (uiState.isLoading) {
                LinearProgressIndicator(
                    progress = { (uiState.progress.coerceIn(0, 100)) / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                )
            }

            if ((!isOnline || callUiState.isCallActive) && uiState.pageError == null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp, start = 12.dp, end = 12.dp),
                ) {
                    if (!isOnline) {
                        OfflineStatusPill()
                    }
                    if (callUiState.isCallActive) {
                        ActiveCallAudioBar(
                            callUiState = callUiState,
                            onToggleSpeaker = onToggleCallSpeaker,
                            onSelectRoute = onSelectCallRoute,
                            onEndCall = onEndActiveCall,
                        )
                    }
                }
            }

            uiState.authBlockedMessage?.let { message ->
                AuthBlockedBanner(
                    message = message,
                    onOpenExternal = { onOpenExternalBrowser(uiState.currentUrl) },
                    onDismiss = onDismissAuthBanner,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(12.dp),
                )
            }

            uiState.pageError?.let { errorMessage ->
                PageErrorScreen(
                    errorMessage = errorMessage,
                    isOnline = isOnline,
                    onRetry = onReload,
                    onOpenOptions = { showOptionsSheet = true },
                )
            }

            if (!imeVisible && uiState.pageError == null) {
                val maxOffsetPx = (containerHeightPx - buttonSizePx - minOffsetPx).coerceAtLeast(minOffsetPx)
                val clampedOffsetPx = verticalOffsetPx.coerceIn(minOffsetPx, maxOffsetPx)

                FilledTonalIconButton(
                    onClick = { showOptionsSheet = true },
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.82f),
                    ),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 8.dp)
                        .offset { IntOffset(0, clampedOffsetPx.roundToInt()) }
                        .size(38.dp)
                        .pointerInput(containerHeightPx) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                val currentMax = (containerHeightPx - buttonSizePx - minOffsetPx)
                                    .coerceAtLeast(minOffsetPx)
                                verticalOffsetPx = (verticalOffsetPx + dragAmount.y)
                                    .coerceIn(minOffsetPx, currentMax)
                            }
                        },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = stringResource(R.string.menu_button_desc),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }

    if (showOptionsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showOptionsSheet = false },
            sheetState = sheetState,
        ) {
            OptionsBottomSheetContent(
                currentUrl = uiState.currentUrl,
                isOnline = isOnline,
                settings = settings,
                accounts = accounts,
                activeAccountId = activeAccountId,
                onSelectAccount = onSelectAccount,
                onAddAccount = onAddAccount,
                onRemoveAccount = onRemoveAccount,
                onToggleAccountNotifications = onToggleAccountNotifications,
                onRenameAccount = onRenameAccount,
                notificationsAllowed = notificationsAllowed,
                ignoringBatteryOptimizations = ignoringBatteryOptimizations,
                canUseBackgroundWindow = canUseBackgroundWindow,
                onSelectLayoutMode = onSelectLayoutMode,
                onSelectThemeMode = onSelectThemeMode,
                onToggleBackgroundNotifications = onToggleBackgroundNotifications,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onOpenBatterySettings = {
                    showOptionsSheet = false
                    onOpenBatterySettings()
                },
                onOpenOverlaySettings = {
                    showOptionsSheet = false
                    onOpenOverlaySettings()
                },
                onQuickNavigate = { targetUrl ->
                    showOptionsSheet = false
                    onQuickNavigate(targetUrl)
                },
                onReload = {
                    showOptionsSheet = false
                    onReload()
                },
                onOpenExternalBrowser = {
                    showOptionsSheet = false
                    onOpenExternalBrowser(uiState.currentUrl)
                },
            )
        }
    }
}