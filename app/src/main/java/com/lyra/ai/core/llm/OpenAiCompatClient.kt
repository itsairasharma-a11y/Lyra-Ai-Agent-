package com.lyra.ai.core.llm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * OpenAI-compatible REST client for OpenRouter, DeepSeek, Groq, OpenAI, and Custom endpoints.
 */
class OpenAiCompatClient(
    override val providerName: String,
    private val baseUrlProvider: () -> String,
    private val okHttpClient: OkHttpClient = defaultClient()
) : LlmProvider {

    private fun normalizedBaseUrl(): String =
        baseUrlProvider().trim().trimEnd('/')

    override suspend fun listModels(apiKey: String): Result<List<LlmModelInfo>> =
        withContext(Dispatchers.IO) {
            val base = normalizedBaseUrl()
            val cleanKey = apiKey.trim()
            if (base.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Base URL khaali hai."))
            if (cleanKey.isEmpty()) return@withContext Result.failure(IllegalArgumentException("API key khaali hai."))

            val request = Request.Builder()
                .url("$base/models")
                .addHeader("Authorization", "Bearer $cleanKey")
                .get()
                .build()

            runCatching {
                okHttpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.code !in 200..299) {
                        error(parseErrorMessage(resp.code, body))
                    }
                    val data = JSONObject(body).optJSONArray("data") ?: JSONArray()
                    val out = mutableListOf<LlmModelInfo>()
                    for (i in 0 until data.length()) {
                        val obj = data.getJSONObject(i)
                        val id = obj.optString("id", "")
                        if (id.isNotBlank()) {
                            out.add(
                                LlmModelInfo(
                                    id = id,
                                    displayName = obj.optString("name", id).ifBlank { id }
                                )
                            )
                        }
                    }
                    out.sortedBy { it.id }
                }
            }
        }

    override suspend fun testConnection(apiKey: String, modelId: String): ConnectionTestResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val res = generateText(
                apiKey = apiKey,
                modelId = modelId,
                systemInstruction = "Respond briefly.",
                prompt = "Reply OK only.",
                jsonMode = false
            )
            val elapsed = System.currentTimeMillis() - start
            res.fold(
                onSuccess = {
                    ConnectionTestResult(
                        ok = true,
                        message = "Connected ($providerName · $modelId · ${elapsed}ms)",
                        latencyMs = elapsed
                    )
                },
                onFailure = { err ->
                    ConnectionTestResult(
                        ok = false,
                        message = err.message ?: "Connection fail ho gaya.",
                        latencyMs = elapsed
                    )
                }
            )
        }

    override suspend fun generateText(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        prompt: String,
        jsonMode: Boolean
    ): Result<String> = withContext(Dispatchers.IO) {
        val base = normalizedBaseUrl()
        val cleanKey = apiKey.trim()
        val cleanModel = modelId.trim()
        if (base.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Endpoint URL set karo."))
        if (cleanKey.isEmpty()) return@withContext Result.failure(IllegalArgumentException("$providerName API key missing hai."))
        if (cleanModel.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Model ID khaali hai."))

        val messages = JSONArray().apply {
            if (systemInstruction.isNotBlank()) {
                put(JSONObject().put("role", "system").put("content", systemInstruction))
            }
            put(JSONObject().put("role", "user").put("content", prompt))
        }
        val payload = JSONObject().apply {
            put("model", cleanModel)
            put("messages", messages)
            put("temperature", if (jsonMode) 0.2 else 0.7)
            if (jsonMode) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
        }
        val request = Request.Builder()
            .url("$base/chat/completions")
            .addHeader("Authorization", "Bearer $cleanKey")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        executeChatCompletionWithRetry(request)
    }

    suspend fun generateWithImage(
        apiKey: String,
        modelId: String,
        jpegBytes: ByteArray,
        prompt: String,
        systemInstruction: String = "",
        jsonMode: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        val base = normalizedBaseUrl()
        val cleanKey = apiKey.trim()
        val cleanModel = modelId.trim()
        if (base.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Endpoint URL set karo."))
        if (cleanKey.isEmpty()) return@withContext Result.failure(IllegalArgumentException("$providerName API key missing hai."))
        if (cleanModel.isEmpty()) return@withContext Result.failure(IllegalArgumentException("Model ID khaali hai."))

        val b64 = android.util.Base64.encodeToString(jpegBytes, android.util.Base64.NO_WRAP)
        val userParts = JSONArray()
            .put(JSONObject().put("type", "text").put("text", prompt))
            .put(
                JSONObject()
                    .put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
            )
        val messages = JSONArray().apply {
            if (systemInstruction.isNotBlank()) {
                put(JSONObject().put("role", "system").put("content", systemInstruction))
            }
            put(JSONObject().put("role", "user").put("content", userParts))
        }
        val payload = JSONObject().apply {
            put("model", cleanModel)
            put("messages", messages)
            put("temperature", if (jsonMode) 0.2 else 0.4)
            if (jsonMode) put("response_format", JSONObject().put("type", "json_object"))
        }
        val request = Request.Builder()
            .url("$base/chat/completions")
            .addHeader("Authorization", "Bearer $cleanKey")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        executeChatCompletionWithRetry(request)
    }

    private suspend fun executeChatCompletionWithRetry(request: Request): Result<String> {
        var attempt = 0
        var lastError: Throwable? = null
        while (attempt < 2) {
            attempt++
            try {
                okHttpClient.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if ((resp.code == 429 || resp.code in 500..599) && attempt < 2) {
                        delay(900L)
                        return@use
                    }
                    if (resp.code !in 200..299) {
                        return Result.failure(IllegalStateException(parseErrorMessage(resp.code, body)))
                    }
                    val root = JSONObject(body)
                    val choices = root.optJSONArray("choices") ?: JSONArray()
                    if (choices.length() == 0) {
                        return Result.failure(IllegalStateException("Empty response from $providerName."))
                    }
                    val text = choices.getJSONObject(0)
                        .optJSONObject("message")
                        ?.optString("content", "")
                        .orEmpty()
                    return Result.success(text)
                }
            } catch (e: Exception) {
                lastError = e
                if (attempt < 2) delay(700L)
            }
        }
        return Result.failure(lastError ?: IllegalStateException("$providerName request fail ho gaya."))
    }

    override fun streamChat(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        thinkingMode: Boolean
    ): Flow<StreamEvent> = flow {
        val base = normalizedBaseUrl()
        val cleanKey = apiKey.trim()
        val cleanModel = modelId.trim()
        if (base.isEmpty()) {
            emit(StreamEvent.Error("Custom endpoint URL set karo."))
            return@flow
        }
        if (cleanKey.isEmpty()) {
            emit(StreamEvent.Error("$providerName API key missing hai. Voice engine me add karo."))
            return@flow
        }
        if (cleanModel.isEmpty()) {
            emit(StreamEvent.Error("Model ID set karo."))
            return@flow
        }

        val messages = JSONArray().apply {
            if (systemInstruction.isNotBlank()) {
                put(JSONObject().put("role", "system").put("content", systemInstruction))
            }
            history.forEach { msg ->
                val role = if (msg.role == "model") "assistant" else "user"
                val att = msg.attachment
                val contentText = buildString {
                    if (att?.textContent != null) {
                        appendLine("Attached file (${att.name}):")
                        appendLine(att.textContent.take(18000))
                        appendLine()
                    }
                    if (msg.text.isNotBlank()) append(msg.text)
                }
                if (att?.base64Data != null && att.mimeType.startsWith("image/")) {
                    val contentParts = JSONArray().apply {
                        put(JSONObject().put("type", "text").put("text", contentText.ifBlank { "Is image ko samjhao." }))
                        put(
                            JSONObject()
                                .put("type", "image_url")
                                .put(
                                    "image_url",
                                    JSONObject().put("url", "data:${att.mimeType};base64,${att.base64Data}")
                                )
                        )
                    }
                    put(JSONObject().put("role", role).put("content", contentParts))
                } else {
                    put(JSONObject().put("role", role).put("content", contentText.ifBlank { att?.name ?: "" }))
                }
            }
        }

        val payload = JSONObject().apply {
            put("model", cleanModel)
            put("messages", messages)
            put("stream", true)
            put("temperature", if (thinkingMode) 0.4 else 0.75)
        }
        val request = Request.Builder()
            .url("$base/chat/completions")
            .addHeader("Authorization", "Bearer $cleanKey")
            .addHeader("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        var attempt = 0
        while (attempt < 2) {
            attempt++
            try {
                okHttpClient.newCall(request).execute().use { resp ->
                    val code = resp.code
                    if (code !in 200..299) {
                        val errBody = resp.body?.string().orEmpty()
                        if ((code == 429 || code in 500..599) && attempt < 2) {
                            delay(800)
                            return@use
                        }
                        emit(StreamEvent.Error(parseErrorMessage(code, errBody)))
                        return@flow
                    }

                    emit(StreamEvent.ModelSelected("$providerName · $cleanModel"))
                    val stream = resp.body?.byteStream() ?: run {
                        emit(StreamEvent.Error("Empty stream from $providerName."))
                        return@flow
                    }
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val current = line ?: continue
                            if (!current.startsWith("data:")) continue
                            val data = current.removePrefix("data:").trim()
                            if (data == "[DONE]") break
                            val deltaText = runCatching {
                                val obj = JSONObject(data)
                                val choices = obj.optJSONArray("choices") ?: return@runCatching ""
                                if (choices.length() == 0) return@runCatching ""
                                choices.getJSONObject(0)
                                    .optJSONObject("delta")
                                    ?.optString("content", "")
                                    .orEmpty()
                            }.getOrDefault("")
                            if (deltaText.isNotEmpty()) emit(StreamEvent.Delta(deltaText))
                        }
                    }
                    emit(StreamEvent.Done)
                    return@flow
                }
            } catch (e: Exception) {
                if (attempt >= 2) {
                    emit(StreamEvent.Error(e.message ?: "Network error with $providerName."))
                } else {
                    delay(500)
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun parseErrorMessage(code: Int, body: String): String {
        val msg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        return when (code) {
            401, 403 -> "$providerName API key invalid hai ($code)."
            404 -> "Model ya endpoint URL galat hai (404)."
            429 -> "$providerName rate limit hit (429). Thodi der baad try karo."
            else -> msg.ifBlank { "$providerName HTTP error $code" }
        }
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
