package dev.cadrin.feature.ai

import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Direct zero-dependency HTTPS client for Gemini, ChatGPT (OpenAI), and Claude (Anthropic).
 * Returns concise plain-text replies tuned for the 466x466 CMF Watch Pro 2 OLED display.
 */
@Singleton
class WatchAiApiClient @Inject constructor() {

    suspend fun ask(
        providerId: String,
        apiKey: String,
        prompt: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotEmpty()) { "API key is empty" }
            when (providerId.lowercase()) {
                "gemini" -> callGemini(cleanKey, prompt)
                "chatgpt" -> callOpenAi(cleanKey, prompt)
                "claude" -> callAnthropic(cleanKey, prompt)
                else -> error("Unsupported provider: $providerId")
            }
        }
    }

    private fun callGemini(apiKey: String, prompt: String): String {
        val url = URL(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey",
        )
        val payload = JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", WRIST_SYSTEM_PROMPT)),
                ),
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt)),
                    ),
                ),
            )
        }
        val body = postJson(url, payload.toString(), emptyMap())
        val root = JSONObject(body)
        val candidates = root.optJSONArray("candidates") ?: error("No Gemini candidates returned")
        val first = candidates.optJSONObject(0) ?: error("Empty Gemini candidate")
        val parts = first.optJSONObject("content")?.optJSONArray("parts")
            ?: error("Missing Gemini content parts")
        val text = (0 until parts.length())
            .mapNotNull { parts.optJSONObject(it)?.optString("text")?.takeIf { t -> t.isNotBlank() } }
            .joinToString(" ")
            .trim()
        return text.ifBlank { error("Empty Gemini response") }
    }

    private fun callOpenAi(apiKey: String, prompt: String): String {
        val url = URL("https://api.openai.com/v1/chat/completions")
        val payload = JSONObject().apply {
            put("model", "gpt-4o-mini")
            put("max_tokens", 140)
            put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", WRIST_SYSTEM_PROMPT))
                    .put(JSONObject().put("role", "user").put("content", prompt)),
            )
        }
        val body = postJson(url, payload.toString(), mapOf("Authorization" to "Bearer $apiKey"))
        val root = JSONObject(body)
        val choices = root.optJSONArray("choices") ?: error("No OpenAI choices returned")
        val text = choices.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content")
            ?.trim()
            .orEmpty()
        return text.ifBlank { error("Empty ChatGPT response") }
    }

    private fun callAnthropic(apiKey: String, prompt: String): String {
        val url = URL("https://api.anthropic.com/v1/messages")
        val payload = JSONObject().apply {
            put("model", "claude-3-5-haiku-latest")
            put("max_tokens", 160)
            put("system", WRIST_SYSTEM_PROMPT)
            put(
                "messages",
                JSONArray().put(JSONObject().put("role", "user").put("content", prompt)),
            )
        }
        val body = postJson(
            url,
            payload.toString(),
            mapOf(
                "x-api-key" to apiKey,
                "anthropic-version" to "2023-06-01",
            ),
        )
        val root = JSONObject(body)
        val content = root.optJSONArray("content") ?: error("No Claude content returned")
        val text = (0 until content.length())
            .mapNotNull { content.optJSONObject(it)?.optString("text")?.takeIf { t -> t.isNotBlank() } }
            .joinToString(" ")
            .trim()
        return text.ifBlank { error("Empty Claude response") }
    }

    private fun postJson(url: URL, json: String, headers: Map<String, String>): String {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 20_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                error("HTTP $code: ${text.take(120)}")
            }
            text
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val WRIST_SYSTEM_PROMPT =
            "You are answering on a round 466x466 smartwatch display. Reply in plain text (no markdown, bullets, or asterisks) in at most 2 concise sentences under 280 characters."
    }
}
