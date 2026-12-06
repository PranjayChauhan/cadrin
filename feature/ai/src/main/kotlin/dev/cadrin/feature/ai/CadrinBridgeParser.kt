package dev.cadrin.feature.ai

import dev.cadrin.core.model.AgentApprovalItem
import dev.cadrin.core.model.AgentResultItem
import dev.cadrin.core.model.BridgeAgentStatus
import dev.cadrin.core.model.BridgeHealth
import dev.cadrin.core.model.BridgeSnapshot

sealed interface BridgeSseEvent {
    data class Snapshot(val snapshot: BridgeSnapshot) : BridgeSseEvent
    data class Status(val status: BridgeAgentStatus, val message: String, val sessionId: String?) : BridgeSseEvent
    data class Permissions(val pending: List<AgentApprovalItem>) : BridgeSseEvent
    data class ResultStart(val item: AgentResultItem) : BridgeSseEvent
    data class ResultDelta(val resultId: String, val delta: String, val fullText: String) : BridgeSseEvent
    data class ResultDone(val item: AgentResultItem) : BridgeSseEvent
    data class SseUpstream(val connected: Boolean) : BridgeSseEvent
}

/**
 * Zero-dependency JSON & SSE parser for Cadrin Bridge (wire-compatible with OpenCode bridge servers).
 */
object CadrinBridgeParser {

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }
    }

    fun isAllowedUrlScheme(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    fun encodePromptBody(prompt: String, sessionId: String? = null): String = buildString {
        append("{\"prompt\":\"")
        appendJsonEscaped(prompt)
        append('"')
        if (!sessionId.isNullOrBlank()) {
            append(",\"session_id\":\"")
            appendJsonEscaped(sessionId)
            append('"')
        }
        append('}')
    }

    fun parseHealth(json: String): BridgeHealth? {
        val obj = MiniJson.parse(json) as? Map<*, *> ?: return null
        return BridgeHealth(
            bridgeOk = obj.str("bridge") == "ok",
            agentOk = obj.str("agent") == "ok",
            sseConnected = obj.bool("sse_connected") ?: false,
            watchTransport = obj.str("watch_transport") ?: "cadrin-ble",
            pendingPermissions = obj.int("pending_permissions") ?: 0,
        )
    }

    fun parseSnapshot(json: String): BridgeSnapshot? {
        val obj = MiniJson.parse(json) as? Map<*, *> ?: return null
        return mapToSnapshot(obj)
    }

    fun parseSseEvent(eventType: String, dataJson: String): BridgeSseEvent? {
        val obj = MiniJson.parse(dataJson) as? Map<*, *> ?: return null
        return when (eventType) {
            "snapshot" -> BridgeSseEvent.Snapshot(mapToSnapshot(obj))
            "status" -> BridgeSseEvent.Status(
                status = BridgeAgentStatus.fromWire(obj.str("status")),
                message = obj.str("message") ?: "Ready",
                sessionId = obj.str("session_id"),
            )
            "permission" -> {
                val list = (obj["pending"] as? List<*>)
                    ?.mapNotNull { (it as? Map<*, *>)?.let(::mapToApproval) }
                    .orEmpty()
                BridgeSseEvent.Permissions(list)
            }
            "result_start" -> mapToResult(obj)?.let { BridgeSseEvent.ResultStart(it) }
            "result_delta" -> {
                val id = obj.str("result_id") ?: return null
                BridgeSseEvent.ResultDelta(
                    resultId = id,
                    delta = obj.str("delta").orEmpty(),
                    fullText = obj.str("text").orEmpty(),
                )
            }
            "result_done" -> mapToResult(obj)?.let { BridgeSseEvent.ResultDone(it) }
            "sse" -> BridgeSseEvent.SseUpstream(obj.bool("sse_connected") ?: false)
            else -> null
        }
    }

    fun parseSessionId(json: String): String? {
        val obj = MiniJson.parse(json) as? Map<*, *> ?: return null
        return obj.str("session_id")
    }

    private fun mapToSnapshot(obj: Map<*, *>): BridgeSnapshot {
        val pending = (obj["pending_permissions"] as? List<*>)
            ?.mapNotNull { (it as? Map<*, *>)?.let(::mapToApproval) }
            .orEmpty()
        val history = (obj["history"] as? List<*>)
            ?.mapNotNull { (it as? Map<*, *>)?.let(::mapToResult) }
            .orEmpty()
        return BridgeSnapshot(
            bridgeOk = obj.str("bridge") == "ok",
            agentOk = obj.str("agent") == "ok",
            agentStatus = BridgeAgentStatus.fromWire(obj.str("status")),
            statusMessage = obj.str("status_message") ?: "Ready",
            activeSessionId = obj.str("active_session_id"),
            sseConnected = obj.bool("sse_connected") ?: false,
            watchTransport = obj.str("watch_transport") ?: "cadrin-ble",
            pendingPermissions = pending,
            streamingResult = (obj["streaming_result"] as? Map<*, *>)?.let(::mapToResult),
            latestResult = (obj["latest_result"] as? Map<*, *>)?.let(::mapToResult),
            history = history,
        )
    }

    private fun mapToApproval(obj: Map<*, *>): AgentApprovalItem? {
        val id = obj.str("permission_id")?.takeIf { it.isNotBlank() } ?: return null
        return AgentApprovalItem(
            permissionId = id,
            sessionId = obj.str("session_id").orEmpty(),
            tool = obj.str("tool") ?: "tool",
            summary = obj.str("summary").orEmpty(),
            createdAtSec = obj.double("created_at") ?: 0.0,
        )
    }

    private fun mapToResult(obj: Map<*, *>): AgentResultItem? {
        val id = obj.str("result_id")?.takeIf { it.isNotBlank() } ?: return null
        return AgentResultItem(
            resultId = id,
            prompt = obj.str("prompt").orEmpty(),
            text = obj.str("text").orEmpty(),
            sessionId = obj.str("session_id"),
            status = obj.str("status") ?: "done",
            createdAtSec = obj.double("created_at") ?: 0.0,
        )
    }

    private fun Map<*, *>.str(key: String): String? = this[key] as? String
    private fun Map<*, *>.bool(key: String): Boolean? = this[key] as? Boolean
    private fun Map<*, *>.int(key: String): Int? = (this[key] as? Number)?.toInt()
    private fun Map<*, *>.double(key: String): Double? = (this[key] as? Number)?.toDouble()

    private fun StringBuilder.appendJsonEscaped(text: String) {
        for (ch in text) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code >= 0x20) append(ch)
            }
        }
    }
}

/**
 * Tiny recursive-descent RFC 8259 JSON parser (pure Kotlin, zero reflection, zero third-party deps).
 */
internal object MiniJson {
    fun parse(input: String): Any? = runCatching {
        val parser = Cursor(input)
        val value = parser.readValue()
        parser.skipWs()
        if (parser.isAtEnd()) value else null
    }.getOrNull()

    private class Cursor(private val s: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= s.length

        fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun readValue(): Any? {
            skipWs()
            if (pos >= s.length) error("Unexpected EOF")
            return when (s[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> expectLiteral("true", true)
                'f' -> expectLiteral("false", false)
                'n' -> expectLiteral("null", null)
                '-', in '0'..'9' -> readNumber()
                else -> error("Unexpected char ${s[pos]}")
            }
        }

        private fun readObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWs()
                val key = readString()
                skipWs()
                if (pos >= s.length || s[pos] != ':') error("Expected ':'")
                pos++
                map[key] = readValue()
                skipWs()
                if (pos >= s.length) error("Unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> error("Expected ',' or '}'")
                }
            }
        }

        private fun readArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list += readValue()
                skipWs()
                if (pos >= s.length) error("Unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> error("Expected ',' or ']'")
                }
            }
        }

        private fun readString(): String {
            if (pos >= s.length || s[pos] != '"') error("Expected '\"'")
            pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                if (c == '"') return sb.toString()
                if (c == '\\') {
                    if (pos >= s.length) error("Truncated escape")
                    when (val esc = s[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > s.length) error("Truncated unicode")
                            val code = s.substring(pos, pos + 4).toInt(16)
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            error("Unterminated string")
        }

        private fun readNumber(): Number {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && s[pos].isDigit()) pos++
            var isFloat = false
            if (pos < s.length && s[pos] == '.') {
                isFloat = true
                pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            val token = s.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLong()
        }

        private fun <T> expectLiteral(lit: String, value: T): T {
            if (!s.regionMatches(pos, lit, 0, lit.length)) error("Expected $lit")
            pos += lit.length
            return value
        }
    }
}
