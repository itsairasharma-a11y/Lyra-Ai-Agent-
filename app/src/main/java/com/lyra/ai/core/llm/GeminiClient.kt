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
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Real Gemini v1beta REST client using OkHttp 4.
 * Sends the user's API key strictly via the `x-goog-api-key` header (never URL params or logs).
 * Implements exponential backoff on HTTP 429 and 5xx and SSE streaming for Chat.
 */
class GeminiClient(
    private val okHttpClient: OkHttpClient = defaultClient()
) : LlmProvider {

    override val providerName: String = "Google Gemini"

    override suspend fun listModels(apiKey: String): Result<List<LlmModelInfo>> =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            if (cleanKey.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("API key khaali hai."))
            }
            val request = Request.Builder()
                .url("$BASE_URL/models")
                .addHeader("x-goog-api-key", cleanKey)
                .get()
                .build()

            executeWithBackoff(request) { code, body ->
                if (code !in 200..299) {
                    throw IllegalStateException(parseErrorMessage(code, body))
                }
                val root = JSONObject(body)
                val modelsArr = root.optJSONArray("models") ?: JSONArray()
                val out = mutableListOf<LlmModelInfo>()
                for (i in 0 until modelsArr.length()) {
                    val m = modelsArr.getJSONObject(i)
                    val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                    var supportsGenerate = false
                    for (j in 0 until methods.length()) {
                        if (methods.optString(j) == "generateContent") {
                            supportsGenerate = true
                            break
                        }
                    }
                    if (!supportsGenerate) continue
                    val rawName = m.optString("name", "")
                    val id = rawName.removePrefix("models/")
                    if (id.isNotBlank() &&
                        id.contains("gemini", ignoreCase = true) &&
                        !isLegacyGeminiModel(id)
                    ) {
                        out.add(
                            LlmModelInfo(
                                id = id,
                                displayName = m.optString("displayName", id),
                                description = m.optString("description", "")
                            )
                        )
                    }
                }
                if (out.isEmpty()) {
                    GEMINI_3_MODELS
                } else {
                    out.sortedWith(
                        compareBy<LlmModelInfo> {
                            when {
                                it.id == DEFAULT_MODEL -> 0
                                it.id.startsWith("gemini-3.8") -> 1
                                it.id.startsWith("gemini-3.6") -> 2
                                it.id.startsWith("gemini-3.5") -> 3
                                it.id.startsWith("gemini-3.1") -> 4
                                it.id.startsWith("gemini-3") -> 5
                                else -> 6
                            }
                        }.thenBy { it.id }
                    )
                }
            }
        }

    override suspend fun testConnection(apiKey: String, modelId: String): ConnectionTestResult =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            val cleanModel = modelId.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
            if (cleanKey.isEmpty()) {
                return@withContext ConnectionTestResult(false, "Pehle apni Gemini API key daalo.")
            }

            val start = System.currentTimeMillis()
            val payload = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().apply {
                            put("role", "user")
                            put("parts", JSONArray().put(JSONObject().put("text", "Reply with OK only.")))
                        }
                    )
                )
                put("generationConfig", JSONObject().put("maxOutputTokens", 64))
            }

            val request = Request.Builder()
                .url("$BASE_URL/models/$cleanModel:generateContent")
                .addHeader("x-goog-api-key", cleanKey)
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()

            val result = executeWithBackoff(request) { code, body ->
                if (code !in 200..299) {
                    throw IllegalStateException(parseErrorMessage(code, body))
                }
                val root = JSONObject(body)
                val reply = extractTextFromResponse(root)
                reply.ifBlank { "Connected" }
            }
            val elapsed = System.currentTimeMillis() - start

            result.fold(
                onSuccess = {
                    ConnectionTestResult(
                        ok = true,
                        message = "Connection successful ($cleanModel · ${elapsed}ms)",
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
        val cleanKey = apiKey.trim()
        val cleanModel = modelId.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key missing hai."))
        }
        val firstResult = executeGenerateText(cleanKey, cleanModel, systemInstruction, prompt, jsonMode)
        if (firstResult.isSuccess) return@withContext firstResult

        val msg = firstResult.exceptionOrNull()?.message.orEmpty()
        if (!msg.contains("404")) return@withContext firstResult

        // Model retired/unavailable (HTTP 404): discover a live Gemini model and retry once.
        val fallbackModel = listModels(cleanKey)
            .getOrNull()
            ?.firstOrNull { !it.id.equals(cleanModel, ignoreCase = true) }
            ?.id
            ?: GEMINI_3_MODELS.firstOrNull { !it.id.equals(cleanModel, ignoreCase = true) }?.id
            ?: return@withContext firstResult

        executeGenerateText(cleanKey, fallbackModel, systemInstruction, prompt, jsonMode)
    }

    private suspend fun executeGenerateText(
        cleanKey: String,
        cleanModel: String,
        systemInstruction: String,
        prompt: String,
        jsonMode: Boolean
    ): Result<String> {
        val payload = JSONObject().apply {
            if (systemInstruction.isNotBlank()) {
                put(
                    "system_instruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction))
                    )
                )
            }
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                )
            )
            val genConfig = JSONObject().apply {
                if (!cleanModel.startsWith("gemini-3", ignoreCase = true)) {
                    put("temperature", if (jsonMode) 0.15 else 0.7)
                }
                if (jsonMode) put("responseMimeType", "application/json")
            }
            put("generationConfig", genConfig)
        }
        val request = Request.Builder()
            .url("$BASE_URL/models/$cleanModel:generateContent")
            .addHeader("x-goog-api-key", cleanKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        return executeWithBackoff(request) { code, body ->
            if (code !in 200..299) {
                throw IllegalStateException(parseErrorMessage(code, body))
            }
            extractTextFromResponse(JSONObject(body))
        }
    }

    suspend fun generateWithImage(
        apiKey: String,
        modelId: String,
        jpegBytes: ByteArray,
        prompt: String,
        systemInstruction: String = "",
        jsonMode: Boolean = false
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanModel = modelId.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key missing hai."))
        }
        val b64 = android.util.Base64.encodeToString(jpegBytes, android.util.Base64.NO_WRAP)
        val parts = JSONArray()
            .put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", b64)
                )
            )
            .put(JSONObject().put("text", prompt))

        val payload = JSONObject().apply {
            if (systemInstruction.isNotBlank()) {
                put(
                    "system_instruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                )
            }
            put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            val genConfig = JSONObject().apply {
                if (!cleanModel.startsWith("gemini-3", ignoreCase = true)) {
                    put("temperature", if (jsonMode) 0.15 else 0.35)
                }
                if (jsonMode) put("responseMimeType", "application/json")
            }
            if (genConfig.length() > 0) put("generationConfig", genConfig)
        }

        val request = Request.Builder()
            .url("$BASE_URL/models/$cleanModel:generateContent")
            .addHeader("x-goog-api-key", cleanKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        executeWithBackoff(request) { code, body ->
            if (code !in 200..299) throw IllegalStateException(parseErrorMessage(code, body))
            extractTextFromResponse(JSONObject(body))
        }
    }

    suspend fun searchWithGrounding(
        apiKey: String,
        modelId: String,
        query: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanModel = modelId.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key missing hai."))
        }
        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", query)))
                )
            )
            put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
            if (!cleanModel.startsWith("gemini-3", ignoreCase = true)) {
                put("generationConfig", JSONObject().put("temperature", 0.3))
            }
        }
        val request = Request.Builder()
            .url("$BASE_URL/models/$cleanModel:generateContent")
            .addHeader("x-goog-api-key", cleanKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        executeWithBackoff(request) { code, body ->
            if (code !in 200..299) throw IllegalStateException(parseErrorMessage(code, body))
            extractTextFromResponse(JSONObject(body))
        }
    }

    override fun streamChat(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        thinkingMode: Boolean
    ): Flow<StreamEvent> = flow {
        val cleanKey = apiKey.trim()
        val cleanModel = modelId.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
        if (cleanKey.isEmpty()) {
            emit(StreamEvent.Error("Gemini API key missing hai. Settings → Voice engine me key daalo."))
            return@flow
        }

        val payload = buildChatPayload(cleanModel, systemInstruction, history, thinkingMode)
        val request = Request.Builder()
            .url("$BASE_URL/models/$cleanModel:streamGenerateContent?alt=sse")
            .addHeader("x-goog-api-key", cleanKey)
            .addHeader("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        var attempt = 0
        val maxAttempts = 3
        var succeeded = false
        var lastError = "Network error hua. Dobara try karo."

        while (attempt < maxAttempts && !succeeded) {
            attempt++
            try {
                okHttpClient.newCall(request).execute().use { response ->
                    val code = response.code
                    if (code == 429 || code in 500..599) {
                        val errBody = response.body?.string().orEmpty()
                        lastError = parseErrorMessage(code, errBody)
                        if (attempt < maxAttempts) {
                            delay((600L * (1 shl (attempt - 1))).coerceAtMost(3200L))
                            return@use
                        }
                        emit(StreamEvent.Error(lastError))
                        return@flow
                    }
                    if (code !in 200..299) {
                        val errBody = response.body?.string().orEmpty()
                        emit(StreamEvent.Error(parseErrorMessage(code, errBody)))
                        return@flow
                    }

                    val bodyStream = response.body?.byteStream()
                    if (bodyStream == null) {
                        emit(StreamEvent.Error("Gemini se khaali response aaya."))
                        return@flow
                    }

                    BufferedReader(InputStreamReader(bodyStream, Charsets.UTF_8)).use { reader ->
                        var line: String?
                        val dataBuffer = StringBuilder()
                        while (reader.readLine().also { line = it } != null) {
                            val current = line ?: continue
                            when {
                                current.startsWith("data:") -> {
                                    dataBuffer.append(current.removePrefix("data:").trim())
                                }
                                current.isBlank() && dataBuffer.isNotEmpty() -> {
                                    val chunkJson = dataBuffer.toString()
                                    dataBuffer.setLength(0)
                                    val text = parseSseChunk(chunkJson)
                                    if (text.isNotEmpty()) emit(StreamEvent.Delta(text))
                                }
                            }
                        }
                        if (dataBuffer.isNotEmpty()) {
                            val text = parseSseChunk(dataBuffer.toString())
                            if (text.isNotEmpty()) emit(StreamEvent.Delta(text))
                        }
                    }
                    succeeded = true
                    emit(StreamEvent.Done)
                }
            } catch (e: Exception) {
                lastError = e.message?.takeIf { it.isNotBlank() } ?: "Internet connection check karo."
                if (attempt < maxAttempts) {
                    delay((500L * attempt).coerceAtMost(2500L))
                } else {
                    emit(StreamEvent.Error(lastError))
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun buildChatPayload(
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        thinkingMode: Boolean
    ): JSONObject {
        val contents = JSONArray()
        history.forEach { msg ->
            val parts = JSONArray()
            val att = msg.attachment
            if (att != null) {
                when {
                    att.base64Data != null -> {
                        parts.put(
                            JSONObject().put(
                                "inline_data",
                                JSONObject()
                                    .put("mime_type", att.mimeType)
                                    .put("data", att.base64Data)
                            )
                        )
                    }
                    att.textContent != null -> {
                        parts.put(
                            JSONObject().put(
                                "text",
                                "Attached file (${att.name}):\n```\n${att.textContent.take(24000)}\n```"
                            )
                        )
                    }
                }
            }
            if (msg.text.isNotBlank()) {
                parts.put(JSONObject().put("text", msg.text))
            } else if (parts.length() > 0) {
                parts.put(JSONObject().put("text", "Is attachment ko samjhao."))
            }
            if (parts.length() > 0) {
                contents.put(
                    JSONObject()
                        .put("role", if (msg.role == "model") "model" else "user")
                        .put("parts", parts)
                )
            }
        }

        return JSONObject().apply {
            if (systemInstruction.isNotBlank()) {
                put(
                    "system_instruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction))
                    )
                )
            }
            put("contents", contents)
            val genConfig = JSONObject()
            val isGemini3 = modelId.startsWith("gemini-3", ignoreCase = true)
            if (!isGemini3) {
                genConfig.put("temperature", if (thinkingMode) 0.5 else 0.8)
            }
            if (thinkingMode) {
                if (isGemini3) {
                    genConfig.put("thinkingConfig", JSONObject().put("thinkingLevel", "medium"))
                } else {
                    genConfig.put("thinkingConfig", JSONObject().put("thinkingBudget", 2048))
                }
            }
            if (genConfig.length() > 0) {
                put("generationConfig", genConfig)
            }
        }
    }

    private fun parseSseChunk(rawJson: String): String {
        return runCatching {
            val obj = JSONObject(rawJson)
            extractTextFromResponse(obj)
        }.getOrDefault("")
    }

    private fun extractTextFromResponse(obj: JSONObject): String {
        val candidates = obj.optJSONArray("candidates") ?: return ""
        if (candidates.length() == 0) return ""
        val content = candidates.getJSONObject(0).optJSONObject("content") ?: return ""
        val parts = content.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.getJSONObject(i)
            if (part.optBoolean("thought", false)) continue
            val t = part.optString("text", "")
            if (t.isNotEmpty()) sb.append(t)
        }
        return sb.toString()
    }

    private suspend fun <T> executeWithBackoff(
        request: Request,
        parser: (code: Int, body: String) -> T
    ): Result<T> {
        var attempt = 0
        val maxAttempts = 3
        var lastException: Exception? = null
        while (attempt < maxAttempts) {
            attempt++
            try {
                val (code, body) = okHttpClient.newCall(request).execute().use { resp ->
                    resp.code to (resp.body?.string().orEmpty())
                }
                if ((code == 429 || code in 500..599) && attempt < maxAttempts) {
                    delay((500L * (1 shl (attempt - 1))).coerceAtMost(3000L))
                    continue
                }
                return Result.success(parser(code, body))
            } catch (e: Exception) {
                lastException = e
                if (attempt < maxAttempts) {
                    delay((400L * attempt).coerceAtMost(2000L))
                }
            }
        }
        val friendly = when (lastException) {
            is UnknownHostException, is ConnectException -> "Internet connection nahi hai. Network check karo."
            is SocketTimeoutException -> "Gemini server se response time out ho gaya. Dobara try karo."
            else -> lastException?.message?.takeIf { it.isNotBlank() } ?: "Request fail ho gaya."
        }
        return Result.failure(IllegalStateException(friendly, lastException))
    }

    private fun parseErrorMessage(code: Int, body: String): String {
        val apiMsg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        return when (code) {
            400, 401, 403 -> {
                if (apiMsg.contains("API key", ignoreCase = true) || code == 401 || code == 403) {
                    "API key galat ya invalid hai ($code). Google AI Studio se valid key paste karo."
                } else {
                    apiMsg.ifBlank { "Request galat hai (HTTP $code)." }
                }
            }
            404 -> "Selected model available nahi hai (404). 'Provider ki list se chuno' se doosra model pick karo."
            429 -> "Rate limit hit ho gaya (429). Thodi der baad try karo."
            in 500..599 -> "Gemini server busy hai (HTTP $code). Dobara koshish karo."
            else -> apiMsg.ifBlank { "HTTP error $code" }
        }
    }

    companion object {
        const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        /** Curated Gemini 3 series models (all Gemini 2.x/1.x models removed). */
        val GEMINI_3_MODELS: List<LlmModelInfo> = listOf(
            LlmModelInfo(
                id = "gemini-3.5-flash-lite",
                displayName = "Gemini 3.5 Flash-Lite",
                description = "Default · Sabse tez aur low-cost"
            ),
            LlmModelInfo(
                id = "gemini-3.5-flash",
                displayName = "Gemini 3.5 Flash",
                description = "Fast agentic reasoning"
            ),
            LlmModelInfo(
                id = "gemini-3.6-flash",
                displayName = "Gemini 3.6 Flash",
                description = "Upgraded speed aur smart replies"
            ),
            LlmModelInfo(
                id = "gemini-3.8-flash",
                displayName = "Gemini 3.8 Flash",
                description = "Best Flash quality & coding"
            ),
            LlmModelInfo(
                id = "gemini-3.1-pro-preview",
                displayName = "Gemini 3.1 Pro",
                description = "Deepest reasoning & complex tasks"
            ),
            LlmModelInfo(
                id = "gemini-3.1-flash-lite",
                displayName = "Gemini 3.1 Flash-Lite",
                description = "Ultra-light fallback model"
            ),
            LlmModelInfo(
                id = "gemini-3-flash-preview",
                displayName = "Gemini 3 Flash",
                description = "Balanced multimodal"
            )
        )

        fun isLegacyGeminiModel(modelId: String): Boolean {
            val clean = modelId.trim().removePrefix("models/").lowercase()
            return clean.startsWith("gemini-1") || clean.startsWith("gemini-2")
        }

        fun normalizeGeminiModel(modelId: String?): String {
            val clean = modelId?.trim()?.removePrefix("models/").orEmpty()
            return if (clean.isBlank() || isLegacyGeminiModel(clean)) DEFAULT_MODEL else clean
        }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
