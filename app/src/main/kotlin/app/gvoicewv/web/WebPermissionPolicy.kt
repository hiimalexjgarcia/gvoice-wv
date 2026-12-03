package app.gvoicewv.web

/**
 * Origin-locked policy determining which WebView permission requests may proceed
 * so third-party origins can never request microphone or media capture.
 */
object WebPermissionPolicy {
    const val RESOURCE_AUDIO_CAPTURE = "android.webkit.resource.AUDIO_CAPTURE"

    fun filterGrantableResources(
        origin: String?,
        requestedResources: List<String>,
    ): List<String> {
        if (OriginPolicy.classify(origin) != OriginPolicy.Destination.VOICE_APP) {
            return emptyList()
        }
        return requestedResources
            .filter { it == RESOURCE_AUDIO_CAPTURE }
            .distinct()
    }
}
