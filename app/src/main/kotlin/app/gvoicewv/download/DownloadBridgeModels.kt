package app.gvoicewv.download

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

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

/**
 * Pure-Kotlin filename and MIME resolver for downloads triggered via `DownloadManager`
 * or the `blob:`/`data:` bridge.
 */
object DownloadFilenameResolver {

    private const val MAX_FILENAME_LENGTH = 120
    private val UNSAFE_CHARS = setOf('<', '>', ':', '"', '/', '\\', '|', '?', '*')
    private val GENERIC_ENDPOINTS = setOf("download", "downloads", "audio", "file", "export", "voicemail")

    private val MIME_TO_EXTENSION = mapOf(
        "audio/mpeg" to "mp3",
        "audio/mp3" to "mp3",
        "audio/wav" to "wav",
        "audio/x-wav" to "wav",
        "audio/ogg" to "ogg",
        "audio/mp4" to "m4a",
        "audio/m4a" to "m4a",
        "audio/amr" to "amr",
        "audio/aac" to "aac",
        "audio/flac" to "flac",
        "audio/webm" to "webm",
        "image/jpeg" to "jpg",
        "image/jpg" to "jpg",
        "image/png" to "png",
        "image/gif" to "gif",
        "image/webp" to "webp",
        "image/heic" to "heic",
        "image/bmp" to "bmp",
        "image/avif" to "avif",
        "video/mp4" to "mp4",
        "video/3gpp" to "3gp",
        "video/webm" to "webm",
        "video/quicktime" to "mov",
        "application/pdf" to "pdf",
        "application/zip" to "zip",
        "text/vcard" to "vcf",
        "text/x-vcard" to "vcf",
        "text/plain" to "txt",
    )

    private val EXTENSION_TO_MIME = mapOf(
        "mp3" to "audio/mpeg",
        "wav" to "audio/wav",
        "ogg" to "audio/ogg",
        "m4a" to "audio/mp4",
        "amr" to "audio/amr",
        "aac" to "audio/aac",
        "flac" to "audio/flac",
        "jpeg" to "image/jpeg",
        "jpg" to "image/jpeg",
        "png" to "image/png",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "heic" to "image/heic",
        "bmp" to "image/bmp",
        "avif" to "image/avif",
        "mp4" to "video/mp4",
        "3gp" to "video/3gpp",
        "webm" to "video/webm",
        "mov" to "video/quicktime",
        "pdf" to "application/pdf",
        "zip" to "application/zip",
        "vcf" to "text/vcard",
        "txt" to "text/plain",
    )

    fun resolve(
        url: String?,
        contentDisposition: String?,
        mimeType: String?,
        defaultBaseName: String = "gvoice-download",
    ): String {
        val fromDisposition = extractFromContentDisposition(contentDisposition)
        val candidate = fromDisposition ?: extractFromHttpUrl(url) ?: defaultBaseName
        return sanitizeFileName(candidate, mimeType, defaultBaseName)
    }

    fun sanitizeFileName(
        rawName: String,
        mimeType: String?,
        fallbackBase: String = "gvoice-download",
    ): String {
        val lastSegment = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')

        var cleaned = buildString(lastSegment.length) {
            for (ch in lastSegment) {
                when {
                    ch.code < 0x20 || ch.code == 0x7F -> Unit
                    ch in UNSAFE_CHARS -> append('_')
                    else -> append(ch)
                }
            }
        }.trim { it.isWhitespace() || it == '.' }

        if (cleaned.isEmpty()) {
            cleaned = fallbackBase.trim { it.isWhitespace() || it == '.' }.ifEmpty { "gvoice-download" }
        }

        val dotIdx = cleaned.lastIndexOf('.')
        if (dotIdx <= 0) {
            val ext = extensionForMimeType(mimeType)
            if (!ext.isNullOrEmpty()) {
                cleaned = "$cleaned.$ext"
            }
        }

        if (cleaned.length > MAX_FILENAME_LENGTH) {
            val extDot = cleaned.lastIndexOf('.')
            val ext = if (extDot > 0) cleaned.substring(extDot) else ""
            cleaned = if (ext.length in 2..16) {
                val maxStem = (MAX_FILENAME_LENGTH - ext.length).coerceAtLeast(1)
                cleaned.substring(0, maxStem) + ext
            } else {
                cleaned.substring(0, MAX_FILENAME_LENGTH)
            }
        }

        return cleaned
    }

    fun extensionForMimeType(mimeType: String?): String? {
        val clean = normalizeMime(mimeType) ?: return null
        return MIME_TO_EXTENSION[clean]
    }

    fun inferMimeType(fileName: String, rawMimeType: String?): String {
        val cleanRaw = normalizeMime(rawMimeType)
        if (cleanRaw != null && cleanRaw != "application/octet-stream") {
            return cleanRaw
        }
        val dotIdx = fileName.lastIndexOf('.')
        if (dotIdx > 0 && dotIdx < fileName.length - 1) {
            val ext = fileName.substring(dotIdx + 1).lowercase(Locale.ROOT)
            EXTENSION_TO_MIME[ext]?.let { return it }
        }
        return "application/octet-stream"
    }

    private fun normalizeMime(rawMimeType: String?): String? =
        rawMimeType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() && '/' in it }

    private fun extractFromContentDisposition(contentDisposition: String?): String? {
        val raw = contentDisposition?.trim().orEmpty()
        if (raw.isEmpty()) return null

        val params = splitSemicolonRespectingQuotes(raw)
        var extValue: String? = null
        var basicValue: String? = null

        for (part in params) {
            val eqIdx = part.indexOf('=')
            if (eqIdx <= 0) continue
            val name = part.substring(0, eqIdx).trim().lowercase(Locale.ROOT)
            val value = part.substring(eqIdx + 1).trim()
            when (name) {
                "filename*" -> {
                    val unquoted = unquoteValue(value)
                    val tickPairIdx = unquoted.indexOf("''")
                    val encoded = if (tickPairIdx >= 0) unquoted.substring(tickPairIdx + 2) else unquoted
                    val decoded = percentDecode(encoded).trim()
                    if (decoded.isNotEmpty()) extValue = decoded
                }
                "filename" -> {
                    val unquoted = unquoteValue(value).trim()
                    if (unquoted.isNotEmpty()) basicValue = unquoted
                }
            }
        }

        return extValue ?: basicValue
    }

    private fun splitSemicolonRespectingQuotes(input: String): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var escaped = false

        for (ch in input) {
            if (escaped) {
                current.append(ch)
                escaped = false
            } else if (ch == '\\' && inQuotes) {
                current.append(ch)
                escaped = true
            } else if (ch == '"') {
                current.append(ch)
                inQuotes = !inQuotes
            } else if (ch == ';' && !inQuotes) {
                parts.add(current.toString())
                current.setLength(0)
            } else {
                current.append(ch)
            }
        }
        parts.add(current.toString())
        return parts
    }

    private fun unquoteValue(value: String): String {
        if (value.length >= 2 && value.startsWith('"') && value.endsWith('"')) {
            return value.substring(1, value.length - 1).replace("\\\"", "\"")
        }
        return value
    }

    private fun extractFromHttpUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        val lower = trimmed.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return null

        val uri = try {
            URI(trimmed)
        } catch (_: IllegalArgumentException) {
            return null
        }

        val path = uri.rawPath.orEmpty().trimEnd('/')
        if (path.isEmpty()) return null
        val segment = percentDecode(path.substringAfterLast('/')).trim()
        if (segment.isEmpty()) return null

        val lowerSegment = segment.lowercase(Locale.ROOT)
        if (lowerSegment in GENERIC_ENDPOINTS && segment.lastIndexOf('.') <= 0) {
            return null
        }
        return segment
    }

    private fun percentDecode(value: String): String =
        try {
            URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8.name())
        } catch (_: IllegalArgumentException) {
            value
        }
}
