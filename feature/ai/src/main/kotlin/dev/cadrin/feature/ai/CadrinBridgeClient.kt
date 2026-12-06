package dev.cadrin.feature.ai

import dev.cadrin.core.model.BridgeHealth
import dev.cadrin.core.model.BridgeSnapshot
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

class BridgeHttpException(val statusCode: Int, message: String) : IOException(message)

/**
 * Lightweight, Play-compliant client for the Cadrin Desktop Agent Bridge
 * (100% wire-compatible with OpenCode bridge `/health`, `/api/v1` endpoints, and `/api/ui/events`).
 *
 * Uses Android's built-in [HttpURLConnection] with zero extra HTTP library overhead.
 */
@Singleton
class CadrinBridgeClient @Inject constructor() {

    suspend fun fetchHealth(rawBaseUrl: String): Result<BridgeHealth> = withContext(Dispatchers.IO) {
        runCatching {
            val base = validateBaseUrl(rawBaseUrl)
            val body = request(method = "GET", url = "$base/health", bearerToken = null, jsonBody = null)
            CadrinBridgeParser.parseHealth(body)
                ?: throw IOException("Invalid bridge /health payload")
        }.recoverCatching { err -> throw wrapFriendlyError(err) }
    }

    suspend fun fetchSnapshot(rawBaseUrl: String, bearerToken: String?): Result<BridgeSnapshot> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = validateBaseUrl(rawBaseUrl)
                val body = request(method = "GET", url = "$base/api/ui/state", bearerToken = bearerToken, jsonBody = null)
                CadrinBridgeParser.parseSnapshot(body)
                    ?: throw IOException("Invalid bridge state payload")
            }.recoverCatching { err -> throw wrapFriendlyError(err) }
        }

    suspend fun submitPrompt(
        rawBaseUrl: String,
        bearerToken: String?,
        prompt: String,
        sessionId: String? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = validateBaseUrl(rawBaseUrl)
            val endpoint = if (!bearerToken.isNullOrBlank()) "$base/api/v1/prompt" else "$base/api/ui/prompt"
            val payload = CadrinBridgeParser.encodePromptBody(prompt, sessionId)
            val body = request(method = "POST", url = endpoint, bearerToken = bearerToken, jsonBody = payload)
            CadrinBridgeParser.parseSessionId(body) ?: sessionId ?: "active"
        }.recoverCatching { err -> throw wrapFriendlyError(err) }
    }

    /**
     * Human-in-the-loop approval: the bridge strictly enforces `response="once", remember=false`.
     */
    suspend fun respondPermission(
        rawBaseUrl: String,
        bearerToken: String?,
        permissionId: String,
        approve: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = validateBaseUrl(rawBaseUrl)
            val action = if (approve) "approve" else "reject"
            val prefix = if (!bearerToken.isNullOrBlank()) "/api/v1" else "/api/ui"
            request(
                method = "POST",
                url = "$base$prefix/permissions/$permissionId/$action",
                bearerToken = bearerToken,
                jsonBody = "{}",
            )
            Unit
        }.recoverCatching { err -> throw wrapFriendlyError(err) }
    }

    suspend fun abortSession(
        rawBaseUrl: String,
        bearerToken: String?,
        sessionId: String?,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = validateBaseUrl(rawBaseUrl)
            val url = if (!bearerToken.isNullOrBlank() && !sessionId.isNullOrBlank()) {
                "$base/api/v1/sessions/$sessionId/abort"
            } else {
                "$base/api/ui/abort"
            }
            request(method = "POST", url = url, bearerToken = bearerToken, jsonBody = "{}")
            Unit
        }.recoverCatching { err -> throw wrapFriendlyError(err) }
    }

    /**
     * Real-time Server-Sent Events stream from `/api/ui/events` with automatic exponential backoff.
     */
    fun streamEvents(rawBaseUrl: String, bearerToken: String?): Flow<BridgeSseEvent> = flow {
        val base = validateBaseUrl(rawBaseUrl)
        var backoffMs = 1_000L

        while (currentCoroutineContext().isActive) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL("$base/api/ui/events").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = SSE_READ_TIMEOUT_MS
                    setRequestProperty("Accept", "text/event-stream")
                    setRequestProperty("Cache-Control", "no-cache")
                    if (!bearerToken.isNullOrBlank()) {
                        setRequestProperty("Authorization", "Bearer $bearerToken")
                    }
                }
                val code = connection.responseCode
                if (code !in 200..299) {
                    throw BridgeHttpException(code, "SSE stream HTTP $code")
                }
                backoffMs = 1_000L

                BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                    var currentEvent = "message"
                    val dataLines = StringBuilder()

                    while (currentCoroutineContext().isActive) {
                        val line = reader.readLine() ?: break
                        when {
                            line.startsWith(":") -> Unit // keepalive comment
                            line.startsWith("event:") -> {
                                currentEvent = line.removePrefix("event:").trim()
                            }
                            line.startsWith("data:") -> {
                                if (dataLines.isNotEmpty()) dataLines.append('\n')
                                dataLines.append(line.removePrefix("data:").trim())
                            }
                            line.isEmpty() -> {
                                if (dataLines.isNotEmpty()) {
                                    val parsed = CadrinBridgeParser.parseSseEvent(currentEvent, dataLines.toString())
                                    if (parsed != null) emit(parsed)
                                    dataLines.clear()
                                    currentEvent = "message"
                                }
                            }
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ignored: Throwable) {
                delay(backoffMs)
                backoffMs = (backoffMs * 2L).coerceAtMost(MAX_BACKOFF_MS)
            } finally {
                connection?.disconnect()
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun validateBaseUrl(raw: String): String {
        val normalized = CadrinBridgeParser.normalizeBaseUrl(raw)
        if (normalized.isEmpty() || !CadrinBridgeParser.isAllowedUrlScheme(normalized)) {
            throw IOException("Enter a valid bridge URL (e.g. http://localhost:8787 or https://bridge.local)")
        }
        return normalized
    }

    private fun request(
        method: String,
        url: String,
        bearerToken: String?,
        jsonBody: String?,
    ): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = REQUEST_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            if (!bearerToken.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (jsonBody != null) {
                conn.outputStream.use { out ->
                    out.write(jsonBody.toByteArray(Charsets.UTF_8))
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val hint = if (code == 401) "Unauthorized — check your Cadrin Bridge Bearer token" else "Bridge HTTP $code"
                throw BridgeHttpException(code, hint)
            }
            return body
        } finally {
            conn.disconnect()
        }
    }

    private fun wrapFriendlyError(err: Throwable): Throwable {
        val msg = err.message.orEmpty()
        if (msg.contains("CLEARTEXT", ignoreCase = true)) {
            return IOException(
                "Cleartext HTTP blocked on raw IPs for Play security. Use https://, http://<laptop>.local:8787, or adb reverse tcp:8787.",
                err,
            )
        }
        return err
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 4_000
        private const val REQUEST_TIMEOUT_MS = 8_000
        private const val SSE_READ_TIMEOUT_MS = 25_000
        private const val MAX_BACKOFF_MS = 30_000L
    }
}
