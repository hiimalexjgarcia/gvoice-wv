package app.gvoicewv.web

import android.webkit.PermissionRequest

/**
 * Tracks WebView [PermissionRequest]s that are waiting on a runtime `RECORD_AUDIO` grant.
 *
 * The engine funnels every audio-capture request through here: requests are either granted
 * immediately (microphone already allowed), denied (non-Voice origin or no grantable
 * resource), or parked in [pending] until the user answers the permission dialog, at which
 * point [resolvePending] replays the decision over all of them.
 */
internal class WebAudioPermissionGate(
    private val recordAudioGranted: () -> Boolean,
    private val onRequestPermissions: () -> Unit,
) {
    private val pending = mutableListOf<PermissionRequest>()

    /** Handles a fresh request, queueing it and prompting for permissions when needed. */
    fun onRequest(request: PermissionRequest) {
        val allowed = grantableResources(request)
        when {
            allowed.isEmpty() -> request.deny()
            recordAudioGranted() -> request.grant(allowed.toTypedArray())
            else -> {
                if (request !in pending) pending.add(request)
                onRequestPermissions()
            }
        }
    }

    fun onCanceled(request: PermissionRequest) {
        pending.remove(request)
    }

    /**
     * Applies the user's runtime-mic decision to every queued request.
     * @return `true` when at least one request was waiting and has now been resolved.
     */
    fun resolvePending(recordAudioGranted: Boolean): Boolean {
        if (pending.isEmpty()) return false
        val queued = pending.toList()
        pending.clear()
        for (request in queued) {
            val allowed = grantableResources(request)
            if (recordAudioGranted && allowed.isNotEmpty()) {
                runCatching { request.grant(allowed.toTypedArray()) }
            } else {
                runCatching { request.deny() }
            }
        }
        return true
    }

    /** Denies and clears every queued request without prompting. */
    fun denyAll() {
        for (request in pending) {
            runCatching { request.deny() }
        }
        pending.clear()
    }

    private fun grantableResources(request: PermissionRequest): List<String> =
        WebPermissionPolicy.filterGrantableResources(
            origin = request.origin?.toString(),
            requestedResources = request.resources?.toList().orEmpty(),
        )
}