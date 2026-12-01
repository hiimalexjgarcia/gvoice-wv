package app.gvoicewv.notification

enum class NotificationCategory {
    MESSAGES,
    VOICEMAIL,
    CALLS,
}

sealed interface BridgeIncomingAction {
    data class ShowNotification(
        val notifKey: String,
        val title: String,
        val body: String,
        val tag: String,
        val requireInteraction: Boolean,
        val category: NotificationCategory,
    ) : BridgeIncomingAction

    data class CloseNotification(
        val notifKey: String,
        val tag: String,
    ) : BridgeIncomingAction

    data class RequestPermission(
        val requestId: String,
    ) : BridgeIncomingAction
}

/**
 * Pure-Kotlin parser and classifier for web notification messages received from
 * `https://voice.google.com`. Avoids `org.json.JSONObject` so unit tests run on plain JVM.
 */
object NotificationBridgeParser {
    private const val MAX_PAYLOAD_LENGTH = 16_384
    private const val MAX_KEY_LENGTH = 200
    private const val MAX_TITLE_LENGTH = 200
    private const val MAX_BODY_LENGTH = 1000
    private const val MAX_REQUEST_ID_LENGTH = 100

    fun parse(rawJson: String): BridgeIncomingAction? {
        if (rawJson.isBlank() || rawJson.length > MAX_PAYLOAD_LENGTH) return null
        val fields = parseFlatJsonObject(rawJson) ?: return null

        return when (fields["type"] as? String) {
            "show" -> {
                val notifKey = (fields["notifKey"] as? String)?.trim().orEmpty().take(MAX_KEY_LENGTH)
                if (notifKey.isBlank()) return null

                val rawTitle = (fields["title"] as? String).orEmpty().trim()
                val title = rawTitle.ifBlank { "Google Voice" }.take(MAX_TITLE_LENGTH)
                val body = (fields["body"] as? String).orEmpty().take(MAX_BODY_LENGTH)
                val rawTag = (fields["tag"] as? String).orEmpty().trim()
                val tag = rawTag.ifBlank { "gv:$notifKey" }.take(MAX_KEY_LENGTH)
                val requireInteraction = fields["requireInteraction"] as? Boolean ?: false
                val category = classifyCategory(title, body, requireInteraction)

                BridgeIncomingAction.ShowNotification(
                    notifKey = notifKey,
                    title = title,
                    body = body,
                    tag = tag,
                    requireInteraction = requireInteraction,
                    category = category,
                )
            }

            "close" -> {
                val notifKey = (fields["notifKey"] as? String)?.trim().orEmpty().take(MAX_KEY_LENGTH)
                val rawTag = (fields["tag"] as? String)?.trim().orEmpty()
                val tag = rawTag.ifBlank {
                    if (notifKey.isNotBlank()) "gv:$notifKey" else ""
                }.take(MAX_KEY_LENGTH)
                if (notifKey.isBlank() && tag.isBlank()) return null

                BridgeIncomingAction.CloseNotification(
                    notifKey = notifKey,
                    tag = tag,
                )
            }

            "request_permission" -> {
                val requestId = (fields["requestId"] as? String)?.trim().orEmpty().take(MAX_REQUEST_ID_LENGTH)
                if (requestId.isBlank()) return null
                BridgeIncomingAction.RequestPermission(requestId = requestId)
            }

            else -> null
        }
    }

    fun classifyCategory(
        title: String,
        body: String,
        requireInteraction: Boolean,
    ): NotificationCategory =
        when {
            title.startsWith("Voicemail", ignoreCase = true) -> NotificationCategory.VOICEMAIL
            requireInteraction ||
                title.startsWith("Call ", ignoreCase = true) ||
                body.equals("Missed call", ignoreCase = true) ||
                body.equals("Incoming call", ignoreCase = true) -> NotificationCategory.CALLS
            else -> NotificationCategory.MESSAGES
        }

    fun fallbackUrlFor(categoryName: String?): String =
        when (categoryName) {
            NotificationCategory.VOICEMAIL.name -> "https://voice.google.com/u/0/voicemail"
            NotificationCategory.CALLS.name -> "https://voice.google.com/u/0/calls"
            else -> "https://voice.google.com/u/0/messages"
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
            return when (val ch = src[pos]) {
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
