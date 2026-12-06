package dev.cadrin.core.protocol

import dev.cadrin.core.model.BridgeAgentStatus

/**
 * Compact ABI 1.1 Watch <-> Cadrin Bridge wire codec.
 *
 * Enforces the hard 128-byte UTF-8 JSON payload cap (`ABI_MSG_MAX_BYTES`) in both directions
 * so every frame fits cleanly inside the watch host data channel (`ChannelCommand.MSG`).
 */
object CadrinBridgeCodec {
    const val ABI_MSG_MAX_BYTES: Int = 128
    const val DEFAULT_SUMMARY_MAX_CHARS: Int = 120

    private val MD_CODE_FENCE = Regex("```[a-zA-Z0-9_-]*\\s*")
    private val MD_LINK = Regex("!?\\[([^\\]]*)]\\([^)]+\\)")
    private val MD_HEADING = Regex("(?m)^\\s{0,3}#{1,6}\\s+")
    private val MD_QUOTE = Regex("(?m)^\\s*>\\s?")
    private val MD_BULLET = Regex("(?m)^\\s*[-*•]\\s+")
    private val MD_EMPH = Regex("(\\*\\*|__|\\*|_|~~|`)")
    private val WHITESPACE = Regex("\\s+")

    sealed interface WatchBridgeAction {
        data class PermissionResponse(val permissionId: String, val approve: Boolean) : WatchBridgeAction
        data object Abort : WatchBridgeAction
        data object Ping : WatchBridgeAction
        data object MicStart : WatchBridgeAction
        data object MicStop : WatchBridgeAction
        data object MicCancel : WatchBridgeAction
        data class PromptSend(val draftId: String) : WatchBridgeAction
        data class PromptDelete(val draftId: String) : WatchBridgeAction
        data class AiPrompt(val provider: String, val prompt: String) : WatchBridgeAction
        data class AiVoice(val provider: String) : WatchBridgeAction
        data class AiReady(val provider: String) : WatchBridgeAction
        data class AudioChunk(val sequence: Int, val block: ByteArray) : WatchBridgeAction {
            override fun equals(other: Any?): Boolean =
                other is AudioChunk && sequence == other.sequence && block.contentEquals(other.block)

            override fun hashCode(): Int = 31 * sequence + block.contentHashCode()
        }
    }

    fun truncateText(text: String, maxChars: Int): String {
        val cleaned = text.trim().replace(WHITESPACE, " ")
        if (maxChars <= 0) return ""
        if (cleaned.length <= maxChars) return cleaned
        if (maxChars <= 3) return cleaned.take(maxChars)
        return cleaned.take(maxChars - 3).trimEnd() + "..."
    }

    fun stripMarkdownToPlainText(text: String): String {
        var s = MD_CODE_FENCE.replace(text, "")
        s = MD_LINK.replace(s) { it.groupValues[1] }
        s = MD_HEADING.replace(s, "")
        s = MD_QUOTE.replace(s, "")
        s = MD_BULLET.replace(s, "")
        s = MD_EMPH.replace(s, "")
        return s.trim().replace(WHITESPACE, " ")
    }

    fun encodeStatus(
        status: BridgeAgentStatus,
        message: String,
        maxChars: Int = DEFAULT_SUMMARY_MAX_CHARS,
    ): ByteArray = fitMessageField(
        baseFields = listOf("t" to "status", "s" to status.wireValue),
        message = message,
        maxChars = maxChars,
    )

    fun encodePerm(
        permissionId: String,
        tool: String,
        summary: String,
        maxChars: Int = DEFAULT_SUMMARY_MAX_CHARS,
    ): ByteArray {
        val cleanTool = truncateText(tool.ifBlank { "tool" }, 24).ifBlank { "tool" }
        val cleanId = truncateText(permissionId, 40)
        return fitMessageField(
            baseFields = listOf("t" to "perm", "id" to cleanId, "tool" to cleanTool),
            message = summary,
            maxChars = maxChars,
        )
    }

    fun encodeClear(permissionId: String): ByteArray {
        val cleanId = truncateText(permissionId, 40)
        return encodeFlatJson(listOf("t" to "clear", "id" to cleanId))
    }

    fun encodeDraft(
        draftId: String,
        text: String,
        maxChars: Int = DEFAULT_SUMMARY_MAX_CHARS,
    ): ByteArray = fitMessageField(
        baseFields = listOf("t" to "draft", "id" to truncateText(draftId, 40)),
        message = text,
        maxChars = maxChars,
    )

    fun encodeDraftClear(draftId: String): ByteArray =
        encodeFlatJson(listOf("t" to "draft_clear", "id" to truncateText(draftId, 40)))

    /**
     * Splits a plain or Markdown reply into ABI 1.1 <= 128-byte `res` frames:
     * `{"t":"res","i":<idx>,"n":<total>,"m":"<chunk>"}`.
     */
    fun encodeResultChunks(
        text: String,
        maxChunks: Int = 5,
        maxTotalChars: Int = 480,
    ): List<ByteArray> {
        val collapsed = stripMarkdownToPlainText(text)
        if (collapsed.isEmpty() || maxChunks <= 0) return emptyList()

        val clipped = truncateText(collapsed, maxTotalChars)
        val pieces = mutableListOf<String>()
        var rest = clipped

        while (rest.isNotEmpty() && pieces.size < maxChunks) {
            var lo = 1
            var hi = rest.length
            var best = 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val candidate = rest.substring(0, mid)
                val probe = encodeResultJson(index = pieces.size, total = maxChunks, chunk = candidate)
                if (probe.size <= ABI_MSG_MAX_BYTES) {
                    best = mid
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            var splitAt = best
            if (best < rest.length) {
                val spaceIdx = rest.lastIndexOf(' ', startIndex = best - 1)
                if (spaceIdx > best / 2) {
                    splitAt = spaceIdx + 1
                }
            }
            pieces += rest.substring(0, splitAt)
            rest = rest.substring(splitAt)
        }

        val total = pieces.size
        return pieces.mapIndexed { idx, piece ->
            encodeResultJson(index = idx, total = total, chunk = piece)
        }
    }

    /**
     * Decodes a Watch -> Host ABI 1.1 JSON command or binary IMA-ADPCM audio frame.
     */
    fun decodeWatchAction(raw: ByteArray): WatchBridgeAction? {
        if (raw.isEmpty() || raw.size > ABI_MSG_MAX_BYTES) return null

        // Binary audio frame: [0x41 ('A'), seq: u8, <ADPCM block>]
        if (raw.size >= 5 && raw[0] == 'A'.code.toByte()) {
            return WatchBridgeAction.AudioChunk(
                sequence = raw[1].toInt() and 0xFF,
                block = raw.copyOfRange(2, raw.size),
            )
        }

        val fields = parseFlatJsonStrings(raw) ?: return null
        return when (fields["t"]) {
            "resp" -> {
                val id = fields["id"]?.takeIf { it.isNotEmpty() } ?: return null
                when (fields["a"]) {
                    "approve" -> WatchBridgeAction.PermissionResponse(id, approve = true)
                    "reject" -> WatchBridgeAction.PermissionResponse(id, approve = false)
                    else -> null
                }
            }
            "abort" -> WatchBridgeAction.Abort
            "ping" -> WatchBridgeAction.Ping
            "mic_start" -> WatchBridgeAction.MicStart
            "mic_stop" -> WatchBridgeAction.MicStop
            "mic_cancel" -> WatchBridgeAction.MicCancel
            "prompt_send" -> fields["id"]?.takeIf { it.isNotEmpty() }?.let { WatchBridgeAction.PromptSend(it) }
            "prompt_del" -> fields["id"]?.takeIf { it.isNotEmpty() }?.let { WatchBridgeAction.PromptDelete(it) }
            "ai_prompt" -> {
                val p = fields["p"]?.takeIf { it.isNotEmpty() } ?: "gemini"
                val q = fields["q"]?.takeIf { it.isNotEmpty() } ?: return null
                WatchBridgeAction.AiPrompt(provider = p, prompt = q)
            }
            "ai_voice" -> WatchBridgeAction.AiVoice(provider = fields["p"]?.takeIf { it.isNotEmpty() } ?: "gemini")
            "ai_ready" -> WatchBridgeAction.AiReady(provider = fields["p"]?.takeIf { it.isNotEmpty() } ?: "gemini")
            else -> null
        }
    }

    private fun fitMessageField(
        baseFields: List<Pair<String, String>>,
        message: String,
        maxChars: Int,
    ): ByteArray {
        val initial = truncateText(message, maxChars)
        val full = encodeFlatJson(baseFields + ("m" to initial))
        if (full.size <= ABI_MSG_MAX_BYTES) return full

        var lo = 0
        var hi = initial.length
        var best = ""
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val candidate = truncateText(initial, mid)
            val encoded = encodeFlatJson(baseFields + ("m" to candidate))
            if (encoded.size <= ABI_MSG_MAX_BYTES) {
                best = candidate
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        val fitted = encodeFlatJson(baseFields + ("m" to best))
        if (fitted.size <= ABI_MSG_MAX_BYTES) return fitted

        val trimmedBase = baseFields.map { (k, v) ->
            if (k == "tool") k to truncateText(v, 14) else k to v
        }
        val fallback = encodeFlatJson(trimmedBase + ("m" to ""))
        require(fallback.size <= ABI_MSG_MAX_BYTES) {
            "Watch bridge frame exceeds $ABI_MSG_MAX_BYTES bytes (${fallback.size})"
        }
        return fallback
    }

    private fun encodeResultJson(index: Int, total: Int, chunk: String): ByteArray {
        val sb = StringBuilder(chunk.length + 36)
        sb.append("{\"t\":\"res\",\"i\":")
        sb.append(index)
        sb.append(",\"n\":")
        sb.append(total)
        sb.append(",\"m\":\"")
        appendEscapedJson(sb, chunk)
        sb.append("\"}")
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    private fun encodeFlatJson(fields: List<Pair<String, String>>): ByteArray {
        val sb = StringBuilder(96)
        sb.append('{')
        fields.forEachIndexed { idx, (key, value) ->
            if (idx > 0) sb.append(',')
            sb.append('"')
            appendEscapedJson(sb, key)
            sb.append("\":\"")
            appendEscapedJson(sb, value)
            sb.append('"')
        }
        sb.append('}')
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    private fun appendEscapedJson(sb: StringBuilder, text: String) {
        for (ch in text) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n', '\r', '\t' -> sb.append(' ')
                else -> if (ch.code >= 0x20) sb.append(ch)
            }
        }
    }

    private fun parseFlatJsonStrings(raw: ByteArray): Map<String, String>? {
        val text = runCatching { String(raw, Charsets.UTF_8) }.getOrNull() ?: return null
        var i = 0
        fun skipWs() {
            while (i < text.length && text[i].isWhitespace()) i++
        }
        fun readStr(): String? {
            if (i >= text.length || text[i] != '"') return null
            i++
            val sb = StringBuilder()
            while (i < text.length) {
                val c = text[i++]
                if (c == '"') return sb.toString()
                if (c == '\\') {
                    if (i >= text.length) return null
                    val esc = text[i++]
                    when (esc) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'n', 'r', 't' -> sb.append(' ')
                        'u' -> {
                            if (i + 4 > text.length) return null
                            val hex = text.substring(i, i + 4)
                            val code = hex.toIntOrNull(16) ?: return null
                            sb.append(code.toChar())
                            i += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return null
        }

        skipWs()
        if (i >= text.length || text[i] != '{') return null
        i++
        val map = LinkedHashMap<String, String>()
        while (true) {
            skipWs()
            if (i >= text.length) return null
            if (text[i] == '}') return map
            val key = readStr() ?: return null
            skipWs()
            if (i >= text.length || text[i] != ':') return null
            i++
            skipWs()
            if (i >= text.length) return null
            if (text[i] == '"') {
                val value = readStr() ?: return null
                map[key] = value
            } else {
                // Skip scalar number/bool/null
                val start = i
                while (i < text.length && text[i] != ',' && text[i] != '}' && !text[i].isWhitespace()) {
                    i++
                }
                if (i == start) return null
            }
            skipWs()
            if (i < text.length && text[i] == ',') {
                i++
                continue
            }
            if (i < text.length && text[i] == '}') return map
            return null
        }
    }
}
