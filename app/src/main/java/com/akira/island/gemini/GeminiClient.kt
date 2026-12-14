package com.akira.island.gemini

import com.akira.island.core.tr
import com.akira.island.security.openTrustedHttps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection

internal object GeminiClient {
    private val MODEL_PATTERN = Regex("^[a-zA-Z0-9._-]+$")
    private const val DEFAULT_MODEL = "gemini-2.5-flash"
    private const val DEFAULT_SYSTEM_PROMPT =
        "You are Gemini inside an Android Dynamic Island overlay. Reply concisely and clearly in the user's language without markdown clutter."

    private val json = Json { ignoreUnknownKeys = true }

    internal fun sanitizeModel(model: String): String {
        val trimmed = model.trim()
        return if (MODEL_PATTERN.matches(trimmed)) trimmed else DEFAULT_MODEL
    }

    internal fun buildRequestPayload(prompt: String, customSystemPrompt: String): String {
        val systemText = customSystemPrompt.trim().ifEmpty { DEFAULT_SYSTEM_PROMPT }
        val payload = buildJsonObject {
            put(
                "systemInstruction",
                buildJsonObject {
                    put("parts", buildJsonArray { add(buildJsonObject { put("text", JsonPrimitive(systemText)) }) })
                },
            )
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", JsonPrimitive("user"))
                            put("parts", buildJsonArray { add(buildJsonObject { put("text", JsonPrimitive(prompt)) }) })
                        },
                    )
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("maxOutputTokens", JsonPrimitive(512))
                    put("temperature", JsonPrimitive(0.7))
                },
            )
        }
        return payload.toString()
    }

    internal fun extractSseTextChunk(dataLine: String): String? {
        val trimmed = dataLine.trim()
        if (trimmed.isEmpty() || trimmed == "[DONE]") return null
        val root = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull() ?: return null
        val candidates = (root["candidates"] as? JsonArray) ?: return null
        val first = candidates.firstOrNull() as? JsonObject ?: return null
        val content = first["content"] as? JsonObject ?: return null
        val parts = content["parts"] as? JsonArray ?: return null
        val sb = StringBuilder()
        for (el in parts) {
            val text = (el as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull
            if (!text.isNullOrEmpty()) sb.append(text)
        }
        return sb.toString().takeIf { it.isNotEmpty() }
    }

    suspend fun streamGenerate(
        apiKey: String,
        model: String,
        prompt: String,
        customSystemPrompt: String,
        onChunk: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val safeModel = sanitizeModel(model)
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$safeModel:streamGenerateContent?alt=sse"
        val body = buildRequestPayload(prompt, customSystemPrompt).toByteArray(Charsets.UTF_8)
        val conn: HttpURLConnection = openTrustedHttps(
            address = url,
            connectTimeoutMs = 15_000,
            readTimeoutMs = 45_000,
            headers = mapOf(
                "Content-Type" to "application/json; charset=UTF-8",
                "Accept" to "text/event-stream",
                "x-goog-api-key" to apiKey,
            ),
        )
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }

            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = runCatching {
                    (conn.errorStream ?: conn.inputStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()
                val msg = when (code) {
                    400, 401, 403 -> tr("Неверный API-ключ или модель Gemini ($code)", "Invalid Gemini API key or model ($code)")
                    429 -> tr("Превышен лимит запросов Gemini (429)", "Gemini rate limit reached (429)")
                    else -> {
                        val apiMsg = errBody?.let {
                            runCatching {
                                json.parseToJsonElement(it).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                            }.getOrNull()
                        }
                        apiMsg ?: tr("Ошибка сервиса Gemini ($code)", "Gemini service error ($code)")
                    }
                }
                error(msg)
            }

            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                val dataBuf = StringBuilder()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    if (line.startsWith("data:")) {
                        if (dataBuf.isNotEmpty()) dataBuf.append('\n')
                        dataBuf.append(line.removePrefix("data:").trimStart())
                    } else if (line.isEmpty() && dataBuf.isNotEmpty()) {
                        extractSseTextChunk(dataBuf.toString())?.let(onChunk)
                        dataBuf.clear()
                    }
                }
                if (dataBuf.isNotEmpty()) {
                    extractSseTextChunk(dataBuf.toString())?.let(onChunk)
                }
            }
        } finally {
            conn.disconnect()
        }
    }
}
