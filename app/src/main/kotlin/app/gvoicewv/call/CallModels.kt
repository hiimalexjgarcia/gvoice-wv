package app.gvoicewv.call

enum class CallAudioRoute {
    EARPIECE,
    SPEAKER,
    BLUETOOTH,
    WIRED_HEADSET,
}

data class IncomingCallInfo(
    val callerTitle: String,
    val callerSubtitle: String = "",
)

data class CallUiState(
    val isCallActive: Boolean = false,
    val activeRoute: CallAudioRoute = CallAudioRoute.EARPIECE,
    val availableRoutes: Set<CallAudioRoute> = setOf(
        CallAudioRoute.EARPIECE,
        CallAudioRoute.SPEAKER,
    ),
    val incomingCall: IncomingCallInfo? = null,
    val activeCallerName: String? = null,
    /** Account that owns the current/ringing call, or `null` when idle. */
    val accountId: String? = null,
    val accountLabel: String? = null,
)

sealed interface CallBridgeAction {
    data object CallStarted : CallBridgeAction
    data object CallEnded : CallBridgeAction
    data class IncomingCallStarted(
        val callerTitle: String,
        val callerSubtitle: String,
    ) : CallBridgeAction
    data object IncomingCallEnded : CallBridgeAction
}

/**
 * Pure-Kotlin audio routing and proximity policy for active Google Voice WebRTC calls.
 */
object CallAudioRoutePolicy {

    private val NON_SPEAKER_PRIORITY = listOf(
        CallAudioRoute.BLUETOOTH,
        CallAudioRoute.WIRED_HEADSET,
        CallAudioRoute.EARPIECE,
    )

    fun selectDefaultRoute(available: Set<CallAudioRoute>): CallAudioRoute =
        NON_SPEAKER_PRIORITY.firstOrNull { it in available } ?: CallAudioRoute.SPEAKER

    fun nextToggleRoute(
        current: CallAudioRoute,
        available: Set<CallAudioRoute>,
    ): CallAudioRoute =
        if (current == CallAudioRoute.SPEAKER) {
            selectDefaultRoute(available)
        } else {
            CallAudioRoute.SPEAKER
        }

    fun shouldEnableProximityScreenOff(
        isCallActive: Boolean,
        activeRoute: CallAudioRoute,
    ): Boolean = isCallActive && activeRoute == CallAudioRoute.EARPIECE
}

/**
 * Pure-Kotlin parser for WebRTC call lifecycle messages received from `https://voice.google.com`.
 * Avoids `org.json.JSONObject` so unit tests run directly on the JVM.
 */
object CallBridgeParser {
    private const val MAX_PAYLOAD_LENGTH = 4_096
    private const val MAX_CALLER_FIELD_LENGTH = 160
    private const val DEFAULT_INCOMING_CALLER = "Incoming call"

    fun parse(rawJson: String): CallBridgeAction? {
        if (rawJson.isBlank() || rawJson.length > MAX_PAYLOAD_LENGTH) return null
        val fields = parseFlatJsonObject(rawJson) ?: return null
        return when (fields["type"] as? String) {
            "call_started" -> CallBridgeAction.CallStarted
            "call_ended" -> CallBridgeAction.CallEnded
            "incoming_call_started" -> {
                val title = (fields["callerTitle"] as? String)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.take(MAX_CALLER_FIELD_LENGTH)
                    ?: DEFAULT_INCOMING_CALLER
                val subtitle = (fields["callerSubtitle"] as? String)
                    ?.trim()
                    .orEmpty()
                    .take(MAX_CALLER_FIELD_LENGTH)
                CallBridgeAction.IncomingCallStarted(
                    callerTitle = title,
                    callerSubtitle = subtitle,
                )
            }
            "incoming_call_ended" -> CallBridgeAction.IncomingCallEnded
            else -> null
        }
    }

    private fun parseFlatJsonObject(input: String): Map<String, Any?>? {
        val reader = JsonReader(input)
        reader.skipWhitespace()
        if (!reader.consume('{')) return null

        val result = LinkedHashMap<String, Any?>()
        reader.skipWhitespace()
        if (reader.consume('}')) {
            reader.skipWhitespace()
            return if (reader.isAtEnd()) result else null
        }

        while (true) {
            reader.skipWhitespace()
            val key = reader.readString() ?: return null
            reader.skipWhitespace()
            if (!reader.consume(':')) return null
            reader.skipWhitespace()
            val value = reader.readValue()
            if (value === INVALID_VALUE) return null
            result[key] = value
            reader.skipWhitespace()
            when {
                reader.consume(',') -> continue
                reader.consume('}') -> break
                else -> return null
            }
        }

        reader.skipWhitespace()
        return if (reader.isAtEnd()) result else null
    }

    private val INVALID_VALUE = Any()

    private class JsonReader(private val src: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= src.length

        fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) {
                pos++
            }
        }

        fun consume(expected: Char): Boolean {
            if (pos < src.length && src[pos] == expected) {
                pos++
                return true
            }
            return false
        }

        fun readString(): String? {
            if (!consume('"')) return null
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) return null
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) return null
                                val code = src.substring(pos, pos + 4).toIntOrNull(16) ?: return null
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> return null
                        }
                    }
                    else -> {
                        if (ch.code < 0x20) return null
                        sb.append(ch)
                    }
                }
            }
            return null
        }

        fun readValue(): Any? {
            if (pos >= src.length) return INVALID_VALUE
            return when (src[pos]) {
                '"' -> readString() ?: INVALID_VALUE
                't' -> if (src.startsWith("true", pos)) {
                    pos += 4
                    true
                } else {
                    INVALID_VALUE
                }
                'f' -> if (src.startsWith("false", pos)) {
                    pos += 5
                    false
                } else {
                    INVALID_VALUE
                }
                'n' -> if (src.startsWith("null", pos)) {
                    pos += 4
                    null
                } else {
                    INVALID_VALUE
                }
                '{', '[' -> if (skipBalanced()) null else INVALID_VALUE
                '-', in '0'..'9' -> if (skipNumber()) null else INVALID_VALUE
                else -> INVALID_VALUE
            }
        }

        private fun skipNumber(): Boolean {
            val start = pos
            if (pos < src.length && src[pos] == '-') pos++
            var hasDigit = false
            while (pos < src.length && src[pos] in '0'..'9') {
                pos++
                hasDigit = true
            }
            if (!hasDigit) return false
            if (pos < src.length && src[pos] == '.') {
                pos++
                var fracDigit = false
                while (pos < src.length && src[pos] in '0'..'9') {
                    pos++
                    fracDigit = true
                }
                if (!fracDigit) return false
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                var expDigit = false
                while (pos < src.length && src[pos] in '0'..'9') {
                    pos++
                    expDigit = true
                }
                if (!expDigit) return false
            }
            return pos > start
        }

        private fun skipBalanced(): Boolean {
            var depth = 0
            while (pos < src.length) {
                when (src[pos]) {
                    '"' -> if (readString() == null) return false
                    '{', '[' -> {
                        depth++
                        pos++
                    }
                    '}', ']' -> {
                        depth--
                        pos++
                        if (depth == 0) return true
                    }
                    else -> pos++
                }
            }
            return false
        }
    }
}
