package com.lyra.ai.core.llm

import android.util.Base64
import com.lyra.ai.core.voice.VoiceDiagnosticsLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * High-speed, resilient Gemini REST/SSE client (`v1beta` with `v1alpha` fallback).
 * - Authenticates strictly via the `x-goog-api-key` header (never URL params or logs).
 * - Supports Gemini 3.8 Flash, Gemini 4 Hydrogen, Gemini Helium, 3.5/3.6/3.1, and 2.5 fallbacks.
 * - Uses keep-alive connection pooling, per-model cooldown circuit breaker, fast automatic fallback
 *   across 404/429/5xx/thinking-config errors, and `models.list` pagination across `v1beta` + `v1alpha`.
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

            val betaRes = fetchModelsForVersion(cleanKey, API_V1_BETA)
            if (betaRes.isFailure) {
                val msg = betaRes.exceptionOrNull()?.message.orEmpty()
                if (msg.contains("API key galat", ignoreCase = true) ||
                    msg.contains("Internet connection", ignoreCase = true)
                ) {
                    return@withContext betaRes
                }
            }

            val betaList = betaRes.getOrDefault(emptyList())
            val merged = if (betaList.isNotEmpty()) {
                betaList
            } else {
                val alphaRes = fetchModelsForVersion(cleanKey, API_V1_ALPHA)
                if (alphaRes.isFailure && betaRes.isFailure) return@withContext alphaRes
                alphaRes.getOrDefault(emptyList())
            }

            if (merged.isEmpty()) {
                Result.success(GEMINI_3_MODELS)
            } else {
                val sorted = sortChatModels(merged)
                // Cache discovered IDs for fast zero-latency fallback selection
                cachedAccountModelIds = sorted.map { it.id }
                Result.success(sorted)
            }
        }

    private suspend fun fetchModelsForVersion(
        cleanKey: String,
        apiVersion: String
    ): Result<List<LlmModelInfo>> {
        val collected = linkedMapOf<String, LlmModelInfo>()
        var pageToken: String? = null

        return runCatching {
            repeat(MAX_MODEL_PAGES) {
                val base = "$HOST/$apiVersion/models?pageSize=1000"
                val url = if (!pageToken.isNullOrBlank()) {
                    "$base&pageToken=${URLEncoder.encode(pageToken, "UTF-8")}"
                } else {
                    base
                }
                val request = Request.Builder()
                    .url(url)
                    .addHeader("x-goog-api-key", cleanKey)
                    .get()
                    .build()

                val pageRes = executeSingleRequest(request)
                val (code, body) = pageRes.getOrThrow()
                if (code !in 200..299) {
                    error(parseErrorMessage(code, body))
                }
                val page = parseModelsPage(body)
                page.models.forEach { info ->
                    collected.putIfAbsent(info.id.lowercase(), info)
                }
                pageToken = page.nextPageToken
                if (pageToken.isNullOrBlank()) return@repeat
            }
            collected.values.toList()
        }.recoverCatching { err ->
            throw IllegalStateException(friendlyThrowable(err), err)
        }
    }

    override suspend fun testConnection(apiKey: String, modelId: String): ConnectionTestResult =
        withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            val cleanPref = modelId.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
            if (cleanKey.isEmpty()) {
                return@withContext ConnectionTestResult(false, "Pehle apni Gemini API key daalo.")
            }

            // Refresh account models lightly if cache is empty so fallback is maximally accurate
            if (cachedAccountModelIds.isEmpty()) {
                listModels(cleanKey)
            }

            val start = System.currentTimeMillis()
            val payload = JSONObject().apply {
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().apply {
                            put("role", "user")
                            put("parts", JSONArray().put(JSONObject().put("text", "Reply OK.")))
                        }
                    )
                )
                put("generationConfig", JSONObject().put("maxOutputTokens", 16))
            }.toString()

            val candidates = buildChatCandidateModels(
                preferredModelId = cleanPref,
                discovered = cachedAccountModelIds,
                cachedWorkingModelId = lastVerifiedChatModelId,
                ignoreCooldown = true
            ).take(MAX_FALLBACK_CANDIDATES)

            var lastErr = "Connection fail ho gaya."
            for (candidate in candidates) {
                for (apiVersion in candidateApiVersions(candidate)) {
                    val request = Request.Builder()
                        .url("$HOST/$apiVersion/models/$candidate:generateContent")
                        .addHeader("x-goog-api-key", cleanKey)
                        .post(payload.toRequestBody(JSON_MEDIA))
                        .build()

                    val callRes = executeSingleRequest(request)
                    if (callRes.isFailure) {
                        val err = callRes.exceptionOrNull()
                        lastErr = friendlyThrowable(err)
                        if (isOfflineError(err)) {
                            return@withContext ConnectionTestResult(false, lastErr, System.currentTimeMillis() - start)
                        }
                        continue
                    }

                    val (code, body) = callRes.getOrThrow()
                    val elapsed = System.currentTimeMillis() - start
                    if (code in 200..299) {
                        markModelHealthy(candidate, apiVersion)
                        val switched = !candidate.equals(cleanPref, ignoreCase = true)
                        val msg = if (switched) {
                            "Strong connection active ($candidate · $apiVersion · ${elapsed}ms) — '$cleanPref' busy/unavailable tha, auto-fallback ready."
                        } else {
                            "Connection successful ($candidate · $apiVersion · ${elapsed}ms)"
                        }
                        VoiceDiagnosticsLog.info("GeminiChat", msg)
                        return@withContext ConnectionTestResult(ok = true, message = msg, latencyMs = elapsed)
                    }

                    lastErr = parseErrorMessage(code, body)
                    if (isAuthError(code, body)) {
                        return@withContext ConnectionTestResult(false, lastErr, elapsed)
                    }
                    markModelCooldown(candidate, code)
                    if (!shouldTryAlphaFor(candidate, code)) break
                }
            }

            ConnectionTestResult(
                ok = false,
                message = lastErr,
                latencyMs = System.currentTimeMillis() - start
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
        val cleanPref = modelId.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key missing hai."))
        }

        runWithModelFallback(cleanKey, cleanPref) { candidate, apiVersion ->
            val payload = JSONObject().apply {
                if (systemInstruction.isNotBlank()) {
                    put(
                        "system_instruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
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
                    if (!isNextGenGeminiModel(candidate)) {
                        put("temperature", if (jsonMode) 0.15 else 0.7)
                    }
                    if (jsonMode) put("responseMimeType", "application/json")
                }
                if (genConfig.length() > 0) put("generationConfig", genConfig)
            }
            val request = Request.Builder()
                .url("$HOST/$apiVersion/models/$candidate:generateContent")
                .addHeader("x-goog-api-key", cleanKey)
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            executeSingleRequest(request)
        }.mapCatching { (_, body) ->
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
        val cleanPref = modelId.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key missing hai."))
        }
        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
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

        runWithModelFallback(cleanKey, cleanPref) { candidate, apiVersion ->
            val payload = JSONObject().apply {
                if (systemInstruction.isNotBlank()) {
                    put(
                        "system_instruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                    )
                }
                put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
                val genConfig = JSONObject().apply {
                    if (!isNextGenGeminiModel(candidate)) {
                        put("temperature", if (jsonMode) 0.15 else 0.35)
                    }
                    if (jsonMode) put("responseMimeType", "application/json")
                }
                if (genConfig.length() > 0) put("generationConfig", genConfig)
            }
            val request = Request.Builder()
                .url("$HOST/$apiVersion/models/$candidate:generateContent")
                .addHeader("x-goog-api-key", cleanKey)
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            executeSingleRequest(request)
        }.mapCatching { (_, body) ->
            extractTextFromResponse(JSONObject(body))
        }
    }

    suspend fun searchWithGrounding(
        apiKey: String,
        modelId: String,
        query: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanPref = modelId.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key missing hai."))
        }
        runWithModelFallback(cleanKey, cleanPref) { candidate, apiVersion ->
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
                if (!isNextGenGeminiModel(candidate)) {
                    put("generationConfig", JSONObject().put("temperature", 0.3))
                }
            }
            val request = Request.Builder()
                .url("$HOST/$apiVersion/models/$candidate:generateContent")
                .addHeader("x-goog-api-key", cleanKey)
                .post(payload.toString().toRequestBody(JSON_MEDIA))
                .build()
            executeSingleRequest(request)
        }.mapCatching { (_, body) ->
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
        val cleanPref = modelId.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }
        if (cleanKey.isEmpty()) {
            emit(StreamEvent.Error("Gemini API key missing hai. Settings → Voice engine me key daalo."))
            return@flow
        }

        val candidates = buildChatCandidateModels(
            preferredModelId = cleanPref,
            discovered = cachedAccountModelIds,
            cachedWorkingModelId = lastVerifiedChatModelId,
            ignoreCooldown = false
        ).ifEmpty {
            // Every candidate is temporarily in cooldown: try full list fresh
            buildChatCandidateModels(
                preferredModelId = cleanPref,
                discovered = cachedAccountModelIds,
                cachedWorkingModelId = lastVerifiedChatModelId,
                ignoreCooldown = true
            )
        }.take(MAX_FALLBACK_CANDIDATES)

        var lastError = "Gemini se connection nahi hua. Dobara try karo."
        var emittedAnyDelta = false

        for ((candidateIdx, candidate) in candidates.withIndex()) {
            if (candidateIdx > 0 && !emittedAnyDelta) {
                emit(StreamEvent.Status("Slow response — fast model '$candidate' try ho raha hai..."))
            }
            for (apiVersion in candidateApiVersions(candidate)) {
                var includeThinking = thinkingMode
                var retryCount = 0
                var sawTimeoutOrBusy = false

                while (retryCount < 2) {
                    retryCount++
                    val payload = buildChatPayload(candidate, systemInstruction, history, includeThinking)
                    val request = Request.Builder()
                        .url("$HOST/$apiVersion/models/$candidate:streamGenerateContent?alt=sse")
                        .addHeader("x-goog-api-key", cleanKey)
                        .addHeader("Accept", "text/event-stream")
                        .post(payload.toString().toRequestBody(JSON_MEDIA))
                        .build()

                    var advanceToNextVersion = false
                    var advanceToNextModel = false
                    var finishedStream = false
                    var fatalError: String? = null

                    val call = okHttpClient.newCall(request)
                    val gotFirstByte = AtomicBoolean(false)
                    val lastByteMs = AtomicLong(System.currentTimeMillis())
                    val stalledByWatchdog = AtomicBoolean(false)

                    try {
                        coroutineScope {
                            val watchdog: Job = launch(Dispatchers.Default) {
                                while (true) {
                                    delay(500L)
                                    val now = System.currentTimeMillis()
                                    val limit = if (gotFirstByte.get()) SSE_STALL_TIMEOUT_MS else FIRST_BYTE_TIMEOUT_MS
                                    if (now - lastByteMs.get() >= limit) {
                                        stalledByWatchdog.set(true)
                                        call.cancel()
                                        break
                                    }
                                }
                            }
                            try {
                                call.execute().use { response ->
                                    lastByteMs.set(System.currentTimeMillis())
                                    val code = response.code
                                    if (code in 200..299) {
                                        emit(StreamEvent.ModelSelected(candidate))
                                        val bodyStream = response.body?.byteStream()
                                        if (bodyStream == null) {
                                            lastError = "Gemini se khaali response aaya."
                                            advanceToNextModel = true
                                            return@use
                                        }
                                        BufferedReader(InputStreamReader(bodyStream, Charsets.UTF_8)).use { reader ->
                                            var line: String?
                                            val dataBuffer = StringBuilder()
                                            while (reader.readLine().also { line = it } != null) {
                                                lastByteMs.set(System.currentTimeMillis())
                                                val current = line ?: continue
                                                when {
                                                    current.startsWith("data:") -> {
                                                        dataBuffer.append(current.removePrefix("data:").trim())
                                                    }
                                                    current.isBlank() && dataBuffer.isNotEmpty() -> {
                                                        val chunkJson = dataBuffer.toString()
                                                        dataBuffer.setLength(0)
                                                        val text = parseSseChunk(chunkJson)
                                                        if (text.isNotEmpty()) {
                                                            gotFirstByte.set(true)
                                                            emittedAnyDelta = true
                                                            emit(StreamEvent.Delta(text))
                                                        }
                                                    }
                                                }
                                            }
                                            if (dataBuffer.isNotEmpty()) {
                                                val text = parseSseChunk(dataBuffer.toString())
                                                if (text.isNotEmpty()) {
                                                    gotFirstByte.set(true)
                                                    emittedAnyDelta = true
                                                    emit(StreamEvent.Delta(text))
                                                }
                                            }
                                        }
                                        markModelHealthy(candidate, apiVersion)
                                        if (!candidate.equals(cleanPref, ignoreCase = true)) {
                                            VoiceDiagnosticsLog.info(
                                                "GeminiChat",
                                                "Fast fallback OK: $candidate ($apiVersion) used instead of $cleanPref"
                                            )
                                        }
                                        finishedStream = true
                                        return@use
                                    }

                                    val errBody = response.body?.string().orEmpty()
                                    lastError = parseErrorMessage(code, errBody)

                                    if (isAuthError(code, errBody)) {
                                        fatalError = lastError
                                        return@use
                                    }

                                    // Retry same model once cleanly without thinkingConfig if rejected
                                    if (code == 400 && includeThinking && errBody.contains("thinking", ignoreCase = true)) {
                                        includeThinking = false
                                        return@use
                                    }

                                    // 404 / 429 / 5xx -> mark cooldown and immediately switch to next healthy model
                                    markModelCooldown(candidate, code)
                                    if (code == 429 || code in 500..599) sawTimeoutOrBusy = true
                                    VoiceDiagnosticsLog.warn(
                                        "GeminiChat",
                                        "$candidate ($apiVersion) HTTP $code — switching fast to next fallback"
                                    )
                                    if (shouldTryAlphaFor(candidate, code) && apiVersion == API_V1_BETA) {
                                        advanceToNextVersion = true
                                    } else {
                                        advanceToNextModel = true
                                    }
                                }
                            } finally {
                                watchdog.cancel()
                            }
                        }
                        if (finishedStream) {
                            emit(StreamEvent.Done)
                            return@flow
                        }
                        if (fatalError != null) {
                            emit(StreamEvent.Error(fatalError!!))
                            return@flow
                        }
                    } catch (e: Exception) {
                        val isTimeout = stalledByWatchdog.get() || e is SocketTimeoutException
                        lastError = if (stalledByWatchdog.get()) {
                            "Response slow tha ($candidate) — doosra fast model try kar rahe hain."
                        } else {
                            friendlyThrowable(e)
                        }
                        if (emittedAnyDelta) {
                            emit(StreamEvent.Error(lastError))
                            return@flow
                        }
                        if (isOfflineError(e) && !stalledByWatchdog.get()) {
                            emit(StreamEvent.Error(lastError))
                            return@flow
                        }
                        if (isTimeout) {
                            sawTimeoutOrBusy = true
                            markModelCooldown(candidate, 503)
                            // If thinking mode stalled on this model, try once without thinking; otherwise move on immediately
                            if (includeThinking) {
                                includeThinking = false
                                emit(StreamEvent.Status("Thinking slow tha — fast reply mode try ho raha hai..."))
                                continue
                            }
                            VoiceDiagnosticsLog.warn("GeminiChat", "$candidate ($apiVersion) timed out — switching immediately")
                            advanceToNextModel = true
                        } else if (retryCount < 2) {
                            delay(200L)
                            continue
                        } else {
                            advanceToNextModel = true
                        }
                    }

                    if (advanceToNextVersion || advanceToNextModel) break
                }

                // If model timed out or failed with 429/5xx, skip v1alpha and switch straight to a different model
                if (sawTimeoutOrBusy) {
                    break
                }
            }
        }

        // Lazy refresh of account model list once if curated fallback chain missed completely
        if (!emittedAnyDelta && lastError.contains("404")) {
            val fresh = listModels(cleanKey).getOrNull()?.map { it.id }.orEmpty()
            val extra = fresh.firstOrNull { id -> candidates.none { it.equals(id, ignoreCase = true) } }
            if (extra != null) {
                val payload = buildChatPayload(extra, systemInstruction, history, false)
                val req = Request.Builder()
                    .url("$HOST/$API_V1_BETA/models/$extra:streamGenerateContent?alt=sse")
                    .addHeader("x-goog-api-key", cleanKey)
                    .addHeader("Accept", "text/event-stream")
                    .post(payload.toString().toRequestBody(JSON_MEDIA))
                    .build()
                runCatching {
                    okHttpClient.newCall(req).execute().use { resp ->
                        if (resp.code in 200..299) {
                            emit(StreamEvent.ModelSelected(extra))
                            val stream = resp.body?.byteStream() ?: return@use
                            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                                var line: String?
                                val buf = StringBuilder()
                                while (reader.readLine().also { line = it } != null) {
                                    val c = line ?: continue
                                    when {
                                        c.startsWith("data:") -> buf.append(c.removePrefix("data:").trim())
                                        c.isBlank() && buf.isNotEmpty() -> {
                                            val t = parseSseChunk(buf.toString())
                                            buf.setLength(0)
                                            if (t.isNotEmpty()) {
                                                emittedAnyDelta = true
                                                emit(StreamEvent.Delta(t))
                                            }
                                        }
                                    }
                                }
                                if (buf.isNotEmpty()) {
                                    val t = parseSseChunk(buf.toString())
                                    if (t.isNotEmpty()) {
                                        emittedAnyDelta = true
                                        emit(StreamEvent.Delta(t))
                                    }
                                }
                            }
                            markModelHealthy(extra, API_V1_BETA)
                            emit(StreamEvent.Done)
                            return@flow
                        }
                    }
                }
            }
        }

        emit(StreamEvent.Error(lastError))
    }.flowOn(Dispatchers.IO)

    private suspend fun runWithModelFallback(
        cleanKey: String,
        preferredModelId: String,
        requestBlock: suspend (candidate: String, apiVersion: String) -> Result<Pair<Int, String>>
    ): Result<Pair<Int, String>> {
        val candidates = buildChatCandidateModels(
            preferredModelId = preferredModelId,
            discovered = cachedAccountModelIds,
            cachedWorkingModelId = lastVerifiedChatModelId,
            ignoreCooldown = false
        ).ifEmpty {
            buildChatCandidateModels(
                preferredModelId = preferredModelId,
                discovered = cachedAccountModelIds,
                cachedWorkingModelId = lastVerifiedChatModelId,
                ignoreCooldown = true
            )
        }.take(MAX_FALLBACK_CANDIDATES)

        var lastError: Throwable = IllegalStateException("Gemini request fail hua.")
        for (candidate in candidates) {
            for (apiVersion in candidateApiVersions(candidate)) {
                val res = requestBlock(candidate, apiVersion)
                if (res.isFailure) {
                    val err = res.exceptionOrNull() ?: lastError
                    lastError = IllegalStateException(friendlyThrowable(err), err)
                    if (isOfflineError(err)) return Result.failure(lastError)
                    continue
                }
                val (code, body) = res.getOrThrow()
                if (code in 200..299) {
                    markModelHealthy(candidate, apiVersion)
                    return Result.success(code to body)
                }
                val friendly = parseErrorMessage(code, body)
                lastError = IllegalStateException(friendly)
                if (isAuthError(code, body)) return Result.failure(lastError)
                markModelCooldown(candidate, code)
                if (!shouldTryAlphaFor(candidate, code)) break
            }
        }

        // One final lazy refresh if every cached candidate returned 404
        if (lastError.message.orEmpty().contains("404")) {
            val fresh = listModels(cleanKey).getOrNull()?.map { it.id }.orEmpty()
            val extra = fresh.firstOrNull { id -> candidates.none { it.equals(id, ignoreCase = true) } }
            if (extra != null) {
                val res = requestBlock(extra, API_V1_BETA)
                if (res.isSuccess) {
                    val (code, body) = res.getOrThrow()
                    if (code in 200..299) {
                        markModelHealthy(extra, API_V1_BETA)
                        return Result.success(code to body)
                    }
                }
            }
        }

        return Result.failure(lastError)
    }

    private suspend fun executeSingleRequest(request: Request): Result<Pair<Int, String>> {
        return try {
            val pair = okHttpClient.newCall(request).execute().use { resp ->
                resp.code to (resp.body?.string().orEmpty())
            }
            Result.success(pair)
        } catch (e: Exception) {
            if (isOfflineError(e)) {
                Result.failure(e)
            } else {
                delay(200L)
                try {
                    val retryPair = okHttpClient.newCall(request).execute().use { resp ->
                        resp.code to (resp.body?.string().orEmpty())
                    }
                    Result.success(retryPair)
                } catch (retryErr: Exception) {
                    Result.failure(retryErr)
                }
            }
        }
    }

    internal fun buildChatPayload(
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
            val isNextGen = isNextGenGeminiModel(modelId)
            if (!isNextGen) {
                genConfig.put("temperature", if (thinkingMode) 0.5 else 0.8)
            }
            if (thinkingMode) {
                if (isNextGen) {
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

    private fun parseSseChunk(rawJson: String): String = runCatching {
        extractTextFromResponse(JSONObject(rawJson))
    }.getOrDefault("")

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

    private fun candidateApiVersions(modelId: String): List<String> {
        val preferred = if (lastVerifiedChatModelId.equals(modelId, ignoreCase = true)) {
            lastVerifiedChatApiVersion
        } else {
            API_V1_BETA
        }
        return if (preferred == API_V1_ALPHA) {
            listOf(API_V1_ALPHA, API_V1_BETA)
        } else if (isExperimentalOrNewModel(modelId)) {
            listOf(API_V1_BETA, API_V1_ALPHA)
        } else {
            listOf(API_V1_BETA)
        }
    }

    private fun shouldTryAlphaFor(modelId: String, httpCode: Int): Boolean =
        httpCode == 404 && isExperimentalOrNewModel(modelId)

    private fun isExperimentalOrNewModel(modelId: String): Boolean {
        val lower = modelId.lowercase()
        return lower.startsWith("gemini-4") ||
            lower.startsWith("gemini-helium") ||
            lower.startsWith("gemini-3.8") ||
            lower.contains("preview")
    }

    private fun isAuthError(code: Int, body: String): Boolean =
        code == 401 || code == 403 || (code == 400 && body.contains("API key", ignoreCase = true))

    private fun isOfflineError(t: Throwable?): Boolean =
        t is UnknownHostException || t is ConnectException

    private fun friendlyThrowable(t: Throwable?): String = when (t) {
        is UnknownHostException, is ConnectException -> "Internet connection nahi hai. Network check karo."
        is SocketTimeoutException -> "Gemini server se response time out ho gaya. Dobara try karo."
        is IOException -> "Network error aa gaya. Connection check karo."
        else -> t?.message?.takeIf { it.isNotBlank() } ?: "Request fail ho gaya."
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
            404 -> "Selected model available nahi hai (404). App automatically working model fallback karegi."
            429 -> "Rate limit hit ho gaya (429). App doosre model pe switch kar rahi hai."
            in 500..599 -> "Gemini server busy hai (HTTP $code). Auto-fallback try ho raha hai."
            else -> apiMsg.ifBlank { "HTTP error $code" }
        }
    }

    companion object {
        const val HOST = "https://generativelanguage.googleapis.com"
        const val API_V1_BETA = "v1beta"
        const val API_V1_ALPHA = "v1alpha"
        const val BASE_URL = "$HOST/$API_V1_BETA"
        const val DEFAULT_MODEL = "gemini-3.8-flash"

        private const val MAX_MODEL_PAGES = 5
        private const val MAX_FALLBACK_CANDIDATES = 4
        internal const val FIRST_BYTE_TIMEOUT_MS = 14_000L
        internal const val SSE_STALL_TIMEOUT_MS = 18_000L
        private const val COOLDOWN_404_MS = 10 * 60_000L // 10 min skip for unavailable model
        private const val COOLDOWN_BUSY_MS = 45_000L // 45s skip for 429 / 5xx busy model
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        @Volatile
        internal var lastVerifiedChatModelId: String? = null

        @Volatile
        internal var lastVerifiedChatApiVersion: String = API_V1_BETA

        @Volatile
        internal var cachedAccountModelIds: List<String> = emptyList()

        internal val modelCooldownUntilMs = ConcurrentHashMap<String, Long>()

        internal fun markModelCooldown(modelId: String, httpCode: Int, nowMs: Long = System.currentTimeMillis()) {
            val duration = when {
                httpCode == 404 -> COOLDOWN_404_MS
                httpCode == 429 || httpCode in 500..599 -> COOLDOWN_BUSY_MS
                else -> return
            }
            modelCooldownUntilMs[modelId.lowercase()] = nowMs + duration
        }

        internal fun markModelHealthy(modelId: String, apiVersion: String) {
            modelCooldownUntilMs.remove(modelId.lowercase())
            lastVerifiedChatModelId = modelId
            lastVerifiedChatApiVersion = apiVersion
        }

        internal fun clearCooldowns() {
            modelCooldownUntilMs.clear()
        }

        internal data class ParsedModelsPage(
            val models: List<LlmModelInfo>,
            val nextPageToken: String?
        )

        internal fun parseModelsPage(body: String): ParsedModelsPage {
            val root = runCatching { JSONObject(body) }.getOrNull()
                ?: return ParsedModelsPage(emptyList(), null)
            val arr = root.optJSONArray("models") ?: JSONArray()
            val out = mutableListOf<LlmModelInfo>()
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                var supportsGenerate = false
                for (j in 0 until methods.length()) {
                    if (methods.optString(j) == "generateContent") {
                        supportsGenerate = true
                        break
                    }
                }
                if (!supportsGenerate) continue
                val id = m.optString("name", "").removePrefix("models/").trim()
                val lower = id.lowercase()
                if (id.isNotBlank() &&
                    lower.contains("gemini") &&
                    !isLegacyGeminiModel(id) &&
                    !lower.contains("tts") &&
                    !lower.contains("embedding")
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
            val next = root.optString("nextPageToken", "").trim().takeIf { it.isNotEmpty() }
            return ParsedModelsPage(out, next)
        }

        internal fun sortChatModels(models: List<LlmModelInfo>): List<LlmModelInfo> =
            models.distinctBy { it.id.lowercase() }.sortedWith(
                compareBy<LlmModelInfo> { chatModelPriority(it.id) }.thenBy { it.id }
            )

        private fun chatModelPriority(id: String): Int {
            val lower = id.lowercase()
            return when {
                lower == "gemini-3.8-flash" -> 0
                lower == "gemini-4-hydrogen" -> 1
                lower == "gemini-helium" -> 2
                lower.startsWith("gemini-4") -> 3
                lower.startsWith("gemini-helium") -> 4
                lower.startsWith("gemini-3.8") -> 5
                lower == "gemini-3.5-flash-lite" -> 6
                lower.startsWith("gemini-3.6") -> 7
                lower.startsWith("gemini-3.5") -> 8
                lower.startsWith("gemini-3.1") -> 9
                lower.startsWith("gemini-3") -> 10
                lower == "gemini-2.5-flash" -> 11
                lower == "gemini-2.5-flash-lite" -> 12
                lower.startsWith("gemini-2.5") -> 13
                else -> 14
            }
        }

        internal fun buildChatCandidateModels(
            preferredModelId: String,
            discovered: List<String>,
            cachedWorkingModelId: String? = null,
            ignoreCooldown: Boolean = false,
            nowMs: Long = System.currentTimeMillis()
        ): List<String> {
            val ordered = mutableListOf<String>()
            val cleanPref = preferredModelId.trim().removePrefix("models/")
            if (cleanPref.isNotBlank()) ordered.add(cleanPref)
            if (!cachedWorkingModelId.isNullOrBlank()) ordered.add(cachedWorkingModelId)
            ordered.addAll(discovered.sortedBy { chatModelPriority(it) })
            ordered.addAll(CHAT_FALLBACK_MODELS)

            val distinct = ordered
                .map { it.trim().removePrefix("models/") }
                .filter { it.isNotBlank() && !isLegacyGeminiModel(it) }
                .distinctBy { it.lowercase() }

            if (ignoreCooldown) return distinct
            return distinct.filter { id ->
                val until = modelCooldownUntilMs[id.lowercase()] ?: 0L
                until <= nowMs
            }
        }

        /** Curated Gemini chat models (3.8 Flash, 4 Hydrogen, Helium, 3.x series). */
        val GEMINI_3_MODELS: List<LlmModelInfo> = listOf(
            LlmModelInfo(
                id = "gemini-3.8-flash",
                displayName = "Gemini 3.8 Flash",
                description = "Default · Best Flash speed, quality & coding"
            ),
            LlmModelInfo(
                id = "gemini-4-hydrogen",
                displayName = "Gemini 4 Hydrogen",
                description = "Next-Gen Hydrogen · Fast & smart"
            ),
            LlmModelInfo(
                id = "gemini-helium",
                displayName = "Gemini Helium",
                description = "Flagship Helium · Deep reasoning"
            ),
            LlmModelInfo(
                id = "gemini-3.5-flash-lite",
                displayName = "Gemini 3.5 Flash-Lite",
                description = "Ultra-fast & low-cost fallback"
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

        /** Reliable fallback chain (includes 2.5 series as safety net when newer IDs are unavailable/busy). */
        val CHAT_FALLBACK_MODELS: List<String> = listOf(
            "gemini-3.8-flash",
            "gemini-4-hydrogen",
            "gemini-helium",
            "gemini-3.5-flash-lite",
            "gemini-3.5-flash",
            "gemini-3.6-flash",
            "gemini-3.1-flash-lite",
            "gemini-3-flash-preview",
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite",
            "gemini-2.5-pro"
        )

        fun isNextGenGeminiModel(modelId: String): Boolean {
            val clean = modelId.trim().removePrefix("models/").lowercase()
            return clean.startsWith("gemini-3") ||
                clean.startsWith("gemini-4") ||
                clean.startsWith("gemini-helium")
        }

        fun isLegacyGeminiModel(modelId: String): Boolean {
            val clean = modelId.trim().removePrefix("models/").lowercase()
            return clean.startsWith("gemini-1") || clean.startsWith("gemini-2.0")
        }

        fun normalizeGeminiModel(modelId: String?): String {
            val clean = modelId?.trim()?.removePrefix("models/").orEmpty()
            return if (clean.isBlank() || isLegacyGeminiModel(clean)) DEFAULT_MODEL else clean
        }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
            .retryOnConnectionFailure(true)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
