package app.gvoicewv.download


sealed interface DownloadBridgeAction {
    data class Start(
        val transferId: String,
        val fileName: String,
        val mimeType: String,
        val totalBytes: Long,
    ) : DownloadBridgeAction

    data class Chunk(
        val transferId: String,
        val index: Int,
        val dataBase64: String,
    ) : DownloadBridgeAction

    data class Finish(
        val transferId: String,
    ) : DownloadBridgeAction

    data class Abort(
        val transferId: String,
        val reason: String,
    ) : DownloadBridgeAction
}

/**
 * Pure-Kotlin parser for chunked `blob:` download messages posted from
 * `https://voice.google.com`. Avoids `org.json.JSONObject` so unit tests run on plain JVM.
 */
object DownloadBridgeParser {
    const val MAX_DOWNLOAD_BYTES: Long = 25L * 1024L * 1024L
    const val MAX_MESSAGE_LENGTH: Int = 512 * 1024

    private const val MAX_TRANSFER_ID_LENGTH = 100
    private const val MAX_FILE_NAME_LENGTH = 200
    private const val MAX_MIME_LENGTH = 120
    private const val MAX_REASON_LENGTH = 200

    fun parse(rawJson: String): DownloadBridgeAction? {
        if (rawJson.isBlank() || rawJson.length > MAX_MESSAGE_LENGTH) return null
        val fields = parseFlatJsonObject(rawJson) ?: return null

        val transferId = (fields["transferId"] as? String)
            ?.trim()
            ?.take(MAX_TRANSFER_ID_LENGTH)
            .orEmpty()
        if (transferId.isBlank()) return null

        return when (fields["type"] as? String) {
            "start" -> {
                val totalBytes = fields["totalBytes"] as? Long ?: return null
                if (totalBytes < 0L || totalBytes > MAX_DOWNLOAD_BYTES) return null

                val fileName = (fields["fileName"] as? String)
                    .orEmpty()
                    .trim()
                    .take(MAX_FILE_NAME_LENGTH)
                val mimeType = (fields["mimeType"] as? String)
                    .orEmpty()
                    .trim()
                    .take(MAX_MIME_LENGTH)

                DownloadBridgeAction.Start(
                    transferId = transferId,
                    fileName = fileName,
                    mimeType = mimeType,
                    totalBytes = totalBytes,
                )
            }

            "chunk" -> {
                val rawIndex = fields["index"] as? Long ?: return null
                if (rawIndex < 0L || rawIndex > Int.MAX_VALUE.toLong()) return null
                val dataBase64 = fields["dataBase64"] as? String ?: return null
                if (dataBase64.isEmpty()) return null

                DownloadBridgeAction.Chunk(
                    transferId = transferId,
                    index = rawIndex.toInt(),
                    dataBase64 = dataBase64,
                )
            }

            "finish" -> DownloadBridgeAction.Finish(transferId = transferId)

            "abort" -> {
                val reason = (fields["reason"] as? String)
                    .orEmpty()
                    .trim()
                    .take(MAX_REASON_LENGTH)
                DownloadBridgeAction.Abort(transferId = transferId, reason = reason)
            }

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
                '-', in '0'..'9' -> readNumber()
                else -> INVALID_VALUE
            }
        }

        private fun readNumber(): Any? {
            val start = pos
            if (pos < src.length && src[pos] == '-') pos++
            val intStart = pos
            while (pos < src.length && src[pos] in '0'..'9') {
                pos++
            }
            if (pos == intStart) return INVALID_VALUE

            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                val fracStart = pos
                while (pos < src.length && src[pos] in '0'..'9') {
                    pos++
                }
                if (pos == fracStart) return INVALID_VALUE
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                val expStart = pos
                while (pos < src.length && src[pos] in '0'..'9') {
                    pos++
                }
                if (pos == expStart) return INVALID_VALUE
            }

            if (isFloat) return null
            return src.substring(start, pos).toLongOrNull() ?: INVALID_VALUE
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
