package app.gvoicewv.call

import android.annotation.SuppressLint
import android.content.Context
import app.gvoicewv.notification.NotificationHelper
import app.gvoicewv.web.WebEngineHost
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-scoped coordinator unifying [CallAudioRouter], [CallForegroundService],
 * incoming-call notification alerts, and the active [WebEngineHost] call controls.
 * Holds only an `applicationContext`-backed [CallAudioRouter] so no [android.app.Activity] leaks.
 */
@SuppressLint("StaticFieldLeak")
object CallSessionCoordinator {
    private const val DEFAULT_INCOMING_TITLE = "Incoming call"

    private val _state = MutableStateFlow(CallUiState())
    val state: StateFlow<CallUiState> = _state.asStateFlow()

    private var audioRouter: CallAudioRouter? = null
    private var isAppForeground: Boolean = true
    private var activeIncomingWebTag: String? = null
    private var activeCallerName: String? = null

    fun setAppForeground(isForeground: Boolean) {
        isAppForeground = isForeground
    }

    fun onIncomingCallStarted(
        context: Context,
        callerTitle: String,
        callerSubtitle: String,
        webNotifTag: String? = null,
    ) {
        val appContext = context.applicationContext
        if (!webNotifTag.isNullOrBlank()) {
            activeIncomingWebTag = webNotifTag
        }
        val existing = _state.value.incomingCall
        val isNewDefault = callerTitle.isBlank() || callerTitle.equals(DEFAULT_INCOMING_TITLE, ignoreCase = true)
        val resolvedTitle = when {
            !isNewDefault -> callerTitle.trim()
            existing != null && existing.callerTitle.isNotBlank() -> existing.callerTitle
            else -> DEFAULT_INCOMING_TITLE
        }
        val resolvedSubtitle = callerSubtitle.trim().ifBlank { existing?.callerSubtitle.orEmpty() }
        _state.value = _state.value.copy(
            incomingCall = IncomingCallInfo(
                callerTitle = resolvedTitle,
                callerSubtitle = resolvedSubtitle,
            ),
        )
        if (!isAppForeground) {
            NotificationHelper.showIncomingCallNotification(
                context = appContext,
                callerTitle = resolvedTitle,
                callerSubtitle = resolvedSubtitle,
            )
        }
    }

    fun onIncomingCallEnded(context: Context) {
        val appContext = context.applicationContext
        activeIncomingWebTag = null
        if (_state.value.incomingCall != null) {
            _state.value = _state.value.copy(incomingCall = null)
        }
        NotificationHelper.cancelIncomingCallNotification(appContext)
    }

    fun onWebNotificationClosed(context: Context, tag: String?) {
        if (!tag.isNullOrBlank() && tag == activeIncomingWebTag) {
            onIncomingCallEnded(context)
        }
    }

    fun dismissIncomingCallNotification(context: Context) {
        NotificationHelper.cancelIncomingCallNotification(context.applicationContext)
    }

    fun declineIncomingCall(context: Context) {
        onIncomingCallEnded(context)
        WebEngineHost.declineIncomingCall()
    }

    fun onCallStarted(context: Context) {
        val appContext = context.applicationContext
        activeIncomingWebTag = null
        activeCallerName = _state.value.incomingCall
            ?.callerTitle
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals(DEFAULT_INCOMING_TITLE, ignoreCase = true) }
        if (_state.value.incomingCall != null || activeCallerName != null) {
            _state.value = _state.value.copy(
                incomingCall = null,
                activeCallerName = activeCallerName,
            )
        }
        NotificationHelper.cancelIncomingCallNotification(appContext)
        val router = getOrCreateRouter(appContext)
        router.startCall()
        CallForegroundService.start(appContext)
    }

    fun onCallEnded(context: Context) {
        val appContext = context.applicationContext
        activeCallerName = null
        audioRouter?.stopCall()
        _state.value = CallUiState(
            isCallActive = false,
            incomingCall = _state.value.incomingCall,
            activeCallerName = null,
        )
        CallForegroundService.stop(appContext)
    }

    fun toggleSpeaker(context: Context) {
        val appContext = context.applicationContext
        val router = audioRouter ?: return
        router.toggleSpeaker()
        if (_state.value.isCallActive) {
            CallForegroundService.updateNotification(appContext)
        }
    }

    fun selectRoute(context: Context, route: CallAudioRoute) {
        val appContext = context.applicationContext
        val router = audioRouter ?: return
        router.selectRoute(route)
        if (_state.value.isCallActive) {
            CallForegroundService.updateNotification(appContext)
        }
    }

    fun requestEndCall(context: Context) {
        val appContext = context.applicationContext
        WebEngineHost.requestEndActiveCall { clicked ->
            if (!clicked) {
                onCallEnded(appContext)
            }
        }
    }

    fun stopAudioOnly() {
        activeCallerName = null
        audioRouter?.stopCall()
        _state.value = CallUiState(
            isCallActive = false,
            incomingCall = _state.value.incomingCall,
            activeCallerName = null,
        )
    }

    private fun getOrCreateRouter(appContext: Context): CallAudioRouter {
        val existing = audioRouter
        if (existing != null) return existing
        return CallAudioRouter(appContext) { updated ->
            val prevState = _state.value
            val resolvedActiveCaller = if (updated.isCallActive) activeCallerName else null
            val merged = updated.copy(
                incomingCall = prevState.incomingCall,
                activeCallerName = resolvedActiveCaller,
            )
            _state.value = merged
            if (prevState.isCallActive && merged.isCallActive) {
                NotificationHelper.updateActiveCallNotification(appContext, merged)
            }
        }.also { audioRouter = it }
    }
}
