package app.gvoicewv.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

private const val VOICE_CALLS_URL = "https://voice.google.com/u/0/calls"
private const val VOICE_MESSAGES_URL = "https://voice.google.com/u/0/messages"
private const val VOICE_VOICEMAIL_URL = "https://voice.google.com/u/0/voicemail"
private const val VOICE_SETTINGS_URL = "https://voice.google.com/u/0/settings"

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

@Composable
private fun ActiveCallAudioBar(
    callUiState: CallUiState,
    onToggleSpeaker: () -> Unit,
    onSelectRoute: (CallAudioRoute) -> Unit,
    onEndCall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val routeLabelRes = when (callUiState.activeRoute) {
        CallAudioRoute.EARPIECE -> R.string.call_audio_route_earpiece
        CallAudioRoute.SPEAKER -> R.string.call_audio_route_speaker
        CallAudioRoute.BLUETOOTH -> R.string.call_audio_route_bluetooth
        CallAudioRoute.WIRED_HEADSET -> R.string.call_audio_route_headset
    }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 6.dp,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.PhoneInTalk,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(routeLabelRes),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            FilterChip(
                selected = callUiState.activeRoute == CallAudioRoute.SPEAKER,
                onClick = onToggleSpeaker,
                label = { Text(stringResource(R.string.call_audio_route_speaker)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            )

            if (CallAudioRoute.BLUETOOTH in callUiState.availableRoutes) {
                FilterChip(
                    selected = callUiState.activeRoute == CallAudioRoute.BLUETOOTH,
                    onClick = {
                        val nextRoute = if (callUiState.activeRoute == CallAudioRoute.BLUETOOTH) {
                            CallAudioRoute.EARPIECE
                        } else {
                            CallAudioRoute.BLUETOOTH
                        }
                        onSelectRoute(nextRoute)
                    },
                    label = { Text(stringResource(R.string.call_audio_route_bluetooth)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.BluetoothAudio,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            } else if (CallAudioRoute.WIRED_HEADSET in callUiState.availableRoutes) {
                FilterChip(
                    selected = callUiState.activeRoute == CallAudioRoute.WIRED_HEADSET,
                    onClick = { onSelectRoute(CallAudioRoute.WIRED_HEADSET) },
                    label = { Text(stringResource(R.string.call_audio_route_headset)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Headset,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }

            FilledTonalIconButton(
                onClick = onEndCall,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CallEnd,
                    contentDescription = stringResource(R.string.call_action_end),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun OfflineStatusPill(modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer,
        tonalElevation = 4.dp,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.offline_banner),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun AuthBlockedBanner(
    message: String,
    onOpenExternal: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                )
                Text(
                    text = stringResource(R.string.auth_blocked_banner_title),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = onOpenExternal) {
                    Text(stringResource(R.string.open_in_browser))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.dismiss))
                }
            }
        }
    }
}

@Composable
private fun PageErrorScreen(
    errorMessage: String,
    isOnline: Boolean,
    onRetry: () -> Unit,
    onOpenOptions: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Rounded.WifiOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(48.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.page_error_title),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (!isOnline) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.page_error_offline_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(onClick = onRetry) {
                    Text(stringResource(R.string.retry))
                }
                OutlinedButton(onClick = onOpenOptions) {
                    Text(stringResource(R.string.options))
                }
            }
        }
    }
}

@Composable
private fun AccountsSection(
    accounts: List<Account>,
    activeAccountId: String,
    onSelectAccount: (String) -> Unit,
    onAddAccount: (String) -> Unit,
    onRemoveAccount: (String) -> Unit,
    onToggleAccountNotifications: (String, Boolean) -> Unit,
    onRenameAccount: (String, String) -> Unit = { _, _ -> },
) {
    var renaming by remember { mutableStateOf<Account?>(null) }
    var renameText by remember { mutableStateOf("") }

    if (renaming != null) {
        val target = renaming!!
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(stringResource(R.string.account_rename_title)) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.account_name_label)) },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRenameAccount(target.id, renameText)
                    renaming = null
                }) { Text(stringResource(R.string.account_save)) }
            },
            dismissButton = {
                TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.dismiss)) }
            },
        )
    }
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(R.string.accounts_section_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { onAddAccount("Account ${accounts.size + 1}") }) {
                Text(stringResource(R.string.account_add))
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        accounts.forEach { account ->
            ListItem(
                headlineContent = { Text(account.label) },
                supportingContent = {
                    Text(
                        stringResource(
                            if (account.notificationsEnabled) {
                                R.string.account_notifications_on
                            } else {
                                R.string.account_notifications_off
                            },
                        ) + if (account.id == activeAccountId) " · Active" else "",
                    )
                },
                leadingContent = {
                    Icon(imageVector = Icons.Rounded.Person, contentDescription = null)
                },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(
                            selected = account.id == activeAccountId,
                            onClick = { onSelectAccount(account.id) },
                        )
                        Switch(
                            checked = account.notificationsEnabled,
                            onCheckedChange = { enabled -> onToggleAccountNotifications(account.id, enabled) },
                        )
                        TextButton(onClick = {
                            renameText = account.label
                            renaming = account
                        }) { Text(stringResource(R.string.account_rename)) }
                        if (account.id != Account.DEFAULT_ID) {
                            IconButton(onClick = { onRemoveAccount(account.id) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = stringResource(R.string.account_remove),
                                )
                            }
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectAccount(account.id) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionsBottomSheetContent(
    currentUrl: String,
    isOnline: Boolean,
    settings: WrapperSettings,
    accounts: List<Account>,
    activeAccountId: String,
    onSelectAccount: (String) -> Unit,
    onAddAccount: (String) -> Unit,
    onRemoveAccount: (String) -> Unit,
    onToggleAccountNotifications: (String, Boolean) -> Unit,
    onRenameAccount: (String, String) -> Unit,
    notificationsAllowed: Boolean,
    ignoringBatteryOptimizations: Boolean,
    canUseBackgroundWindow: Boolean,
    onSelectLayoutMode: (LayoutMode) -> Unit,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onToggleBackgroundNotifications: (Boolean) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onQuickNavigate: (String) -> Unit,
    onReload: () -> Unit,
    onOpenExternalBrowser: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(
                                color = if (isOnline) Color(0xFF16A34A) else MaterialTheme.colorScheme.error,
                                shape = CircleShape,
                            ),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(if (isOnline) R.string.status_online else R.string.status_offline),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = currentUrl,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        AccountsSection(
            accounts = accounts,
            activeAccountId = activeAccountId,
            onSelectAccount = onSelectAccount,
            onAddAccount = onAddAccount,
            onRemoveAccount = onRemoveAccount,
            onToggleAccountNotifications = onToggleAccountNotifications,
            onRenameAccount = onRenameAccount,
        )

        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(
                text = stringResource(R.string.quick_jump_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AssistChip(
                    onClick = { onQuickNavigate(VOICE_CALLS_URL) },
                    label = { Text(stringResource(R.string.jump_calls)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Call,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
                AssistChip(
                    onClick = { onQuickNavigate(VOICE_MESSAGES_URL) },
                    label = { Text(stringResource(R.string.jump_messages)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Message,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
                AssistChip(
                    onClick = { onQuickNavigate(VOICE_VOICEMAIL_URL) },
                    label = { Text(stringResource(R.string.jump_voicemail)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Voicemail,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
                AssistChip(
                    onClick = { onQuickNavigate(VOICE_SETTINGS_URL) },
                    label = { Text(stringResource(R.string.jump_voice_settings)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }
        }

        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(
                text = stringResource(R.string.layout_mode_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            val layoutOptions = listOf(
                LayoutMode.MOBILE_OPTIMIZED to stringResource(R.string.layout_mobile),
                LayoutMode.DESKTOP_WIDE to stringResource(R.string.layout_desktop),
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                layoutOptions.forEachIndexed { index, (mode, label) ->
                    SegmentedButton(
                        selected = settings.layoutMode == mode,
                        onClick = { onSelectLayoutMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = layoutOptions.size),
                    ) {
                        Text(label)
                    }
                }
            }
        }

        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(
                text = stringResource(R.string.theme_mode_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            val themeOptions = listOf(
                ThemeMode.SYSTEM to stringResource(R.string.theme_system),
                ThemeMode.LIGHT to stringResource(R.string.theme_light),
                ThemeMode.DARK to stringResource(R.string.theme_dark),
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                themeOptions.forEachIndexed { index, (mode, label) ->
                    SegmentedButton(
                        selected = settings.themeMode == mode,
                        onClick = { onSelectThemeMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = themeOptions.size),
                    ) {
                        Text(label)
                    }
                }
            }
        }

        Column(modifier = Modifier.padding(top = 8.dp)) {
            Text(
                text = stringResource(R.string.notifications_section_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.bg_notifications_title)) },
                supportingContent = { Text(stringResource(R.string.bg_notifications_subtitle)) },
                trailingContent = {
                    Switch(
                        checked = settings.backgroundNotifications,
                        onCheckedChange = onToggleBackgroundNotifications,
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleBackgroundNotifications(!settings.backgroundNotifications) },
            )
            if (!notificationsAllowed) {
                OutlinedButton(
                    onClick = onRequestNotificationPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                ) {
                    Text(stringResource(R.string.allow_notifications_button))
                }
            }
            if (settings.backgroundNotifications && !ignoringBatteryOptimizations) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.battery_unrestricted_title)) },
                    supportingContent = { Text(stringResource(R.string.battery_unrestricted_subtitle)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenBatterySettings),
                )
            }
            if (settings.backgroundNotifications && accounts.size > 1 && !canUseBackgroundWindow) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.overlay_permission_title)) },
                    supportingContent = { Text(stringResource(R.string.overlay_permission_subtitle)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenOverlaySettings),
                )
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        ListItem(
            headlineContent = { Text(stringResource(R.string.reload_page)) },
            leadingContent = {
                Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null)
            },
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onReload),
        )

        ListItem(
            headlineContent = { Text(stringResource(R.string.open_in_browser)) },
            leadingContent = {
                Icon(imageVector = Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
            },
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenExternalBrowser),
        )
    }
}
