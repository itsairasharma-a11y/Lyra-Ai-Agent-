package com.lyra.ai.core.voice

import android.util.Base64
import com.lyra.ai.core.data.PauseAfterSpeak
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

interface LiveToolHandler {
    fun dispatchTasks(goal: String): String
    fun getTaskStatus(): String
    fun stopAllTasks(): String
    fun rememberFact(fact: String): String = "Memory saved."
    fun goToSleep(): String
}

interface LiveSessionCallbacks {
    fun onConnected(modelId: String)
    fun onAudioChunk24k(pcmBytes: ByteArray)
    fun onTranscript(text: String)
    fun onUserTranscript(text: String) {}
    fun onThinking()
    fun onInterrupted()
    fun onTurnComplete()
    fun onIdleTimeout()
    fun onDisconnected(reason: String, closeCode: Int = 0)
}

data class LiveModelResolution(
    val modelId: String,
    val apiVersion: String,
    val rttMs: Long,
    val switchedFromPreferred: Boolean,
    val preferredModelId: String
)

/**
 * Gemini BidiGenerateContent WebSocket client (`v1beta` with `v1alpha` fallback).
 * - Authenticates via `x-goog-api-key` header ONLY (never URL params).
 * - Paginates `models.list` (`pageSize=1000` + `nextPageToken`) across `v1beta` and `v1alpha`.
 * - Preserves `gemini-2.5-flash-native-audio-*` and `gemini-live-*` models (never drops 2.5 series).
 * - Probes real WebSocket handshakes across candidates when REST metadata is missing or preferred ID is unavailable.
 * - Supports one-shot human-like 24 kHz PCM16 narration (`streamNarration24k`) for onboarding & voice previews.
 */
class GeminiLiveClient(
    private val okHttpClient: OkHttpClient = defaultClient()
) {
    private var webSocket: WebSocket? = null
    private var idleWatchJob: Job? = null
    private var setupWatchJob: Job? = null
    private val lastActivityMs = AtomicLong(0L)
    private val setupComplete = AtomicBoolean(false)
    private val connectedNotified = AtomicBoolean(false)

    @Volatile
    private var sessionResumptionHandle: String? = null

    fun hasResumptionHandle(): Boolean = !sessionResumptionHandle.isNullOrBlank()

    fun isSessionReady(): Boolean = webSocket != null && setupComplete.get()

    fun clearResumptionHandle() {
        sessionResumptionHandle = null
    }

    /**
     * Paginates `v1beta/models` (and falls back to `v1alpha/models` if 0 live models are advertised).
     * Returns emptyList() cleanly if the key is valid but REST metadata omits live tags — callers then probe WS directly.
     */
    suspend fun listLiveModels(
        apiKey: String,
        forceRefresh: Boolean = false
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key missing hai."))
        }
        val keySig = cleanKey.hashCode()
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            cachedDiscoveredModels?.let { cache ->
                if (cache.keyHash == keySig && (now - cache.fetchedAtMs) < DISCOVERY_CACHE_MS) {
                    return@withContext Result.success(cache.models)
                }
            }
        }

        val betaRes = fetchLiveModelsForVersion(cleanKey, API_V1_BETA)
        if (betaRes.isFailure) {
            val err = betaRes.exceptionOrNull()
            // Fail immediately on auth/network issues; fall back to v1alpha only if v1beta returned empty/404.
            val msg = err?.message.orEmpty()
            if (msg.contains("API key galat", ignoreCase = true) ||
                msg.contains("Internet connection", ignoreCase = true)
            ) {
                return@withContext Result.failure(err ?: IllegalStateException("Models fetch fail hua."))
            }
        }

        val betaModels = betaRes.getOrDefault(emptyList())
        if (betaModels.isNotEmpty()) {
            val sorted = sortLiveModels(betaModels)
            cachedDiscoveredModels = DiscoveryCacheEntry(keySig, sorted, now)
            VoiceDiagnosticsLog.info("GeminiLive", "v1beta live models found (${sorted.size}): ${sorted.take(6).joinToString()}")
            return@withContext Result.success(sorted)
        }

        val alphaRes = fetchLiveModelsForVersion(cleanKey, API_V1_ALPHA)
        if (alphaRes.isFailure && betaRes.isFailure) {
            return@withContext Result.failure(alphaRes.exceptionOrNull() ?: betaRes.exceptionOrNull()!!)
        }
        val alphaModels = alphaRes.getOrDefault(emptyList())
        val sorted = sortLiveModels(alphaModels)
        if (sorted.isNotEmpty()) {
            cachedDiscoveredModels = DiscoveryCacheEntry(keySig, sorted, now)
        }
        VoiceDiagnosticsLog.info(
            "GeminiLive",
            if (sorted.isNotEmpty()) "v1alpha live models found (${sorted.size}): ${sorted.take(6).joinToString()}"
            else "REST metadata returned 0 live models — direct WS probing will be used."
        )
        Result.success(sorted)
    }

    private fun fetchLiveModelsForVersion(cleanKey: String, apiVersion: String): Result<List<String>> {
        val collected = linkedSetOf<String>()
        var pageToken: String? = null
        var scannedCount = 0

        return runCatching {
            repeat(MAX_MODEL_PAGES) {
                val baseUrl = "https://generativelanguage.googleapis.com/$apiVersion/models?pageSize=1000"
                val url = if (!pageToken.isNullOrBlank()) {
                    "$baseUrl&pageToken=${URLEncoder.encode(pageToken, "UTF-8")}"
                } else {
                    baseUrl
                }
                val req = Request.Builder()
                    .url(url)
                    .addHeader("x-goog-api-key", cleanKey)
                    .get()
                    .build()

                okHttpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (resp.code !in 200..299) {
                        error(friendlyHttpError(resp.code, body))
                    }
                    val page = parseLiveModelsPage(body)
                    scannedCount += page.totalScanned
                    collected.addAll(page.liveModelIds)
                    pageToken = page.nextPageToken
                }
                if (pageToken.isNullOrBlank()) return@repeat
            }
            VoiceDiagnosticsLog.info(
                "GeminiLive",
                "Scanned $scannedCount models on $apiVersion -> ${collected.size} live candidates"
            )
            collected.toList()
        }.recoverCatching { err ->
            throw IllegalStateException(friendlyThrowableError(err))
        }
    }

    /**
     * Resolves a genuinely working Live model + API version by performing real WebSocket handshakes.
     * Never hard-fails simply because REST `models.list` omitted `"bidiGenerateContent"`.
     */
    suspend fun resolveWorkingLiveModel(
        apiKey: String,
        preferredModelId: String = DEFAULT_LIVE_MODEL,
        voiceName: String = "Aoede",
        affectiveVoice: Boolean = true,
        excludedModels: Set<String> = emptySet(),
        onProgress: (String) -> Unit = {}
    ): Result<LiveModelResolution> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Google Gemini API key missing hai."))
        }
        val cleanPref = preferredModelId.trim().removePrefix("models/")
        val startedAtMs = System.currentTimeMillis()

        val preferredVersions = if (lastVerifiedApiVersion == API_V1_ALPHA) {
            listOf(API_V1_ALPHA, API_V1_BETA)
        } else {
            listOf(API_V1_BETA, API_V1_ALPHA)
        }

        val excludedLower = excludedModels.map { it.trim().lowercase() }.toSet()
        val cached = lastVerifiedModelId
        val fallbackGood = lastKnownGoodModelId

        // 1. Direct fast probe for explicit preset/manual model (skips slow models.list REST call!)
        if (cleanPref.isNotBlank() &&
            !cleanPref.equals(AUTO_LIVE_MODEL, ignoreCase = true) &&
            cleanPref.lowercase() !in excludedLower
        ) {
            onProgress("Connecting $cleanPref...")
            val primaryVer = preferredVersions.first()
            val directProbe = probeSingleCandidate(
                cleanKey = cleanKey,
                modelId = cleanPref,
                apiVersion = primaryVer,
                voiceName = voiceName,
                affectiveVoice = affectiveVoice,
                timeoutMs = FAST_PROBE_TIMEOUT_MS
            )
            directProbe.onSuccess { rttMs ->
                lastVerifiedModelId = cleanPref
                lastKnownGoodModelId = cleanPref
                lastVerifiedApiVersion = primaryVer
                VoiceDiagnosticsLog.info("GeminiLive", "Direct connect OK: $cleanPref ($primaryVer, ${rttMs}ms)")
                return@withContext Result.success(
                    LiveModelResolution(
                        modelId = cleanPref,
                        apiVersion = primaryVer,
                        rttMs = rttMs,
                        switchedFromPreferred = false,
                        preferredModelId = cleanPref
                    )
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
                val msg = err.message.orEmpty()
                if (msg.contains("API key galat", ignoreCase = true) ||
                    msg.contains("Internet connection", ignoreCase = true) ||
                    msg.contains("Quota ya rate limit", ignoreCase = true)
                ) {
                    return@withContext Result.failure(err)
                }
                VoiceDiagnosticsLog.warn("GeminiLive", "Direct probe failed for '$cleanPref' ($primaryVer): ${msg.take(70)}")
            }
        }

        // 2. Fast path for cached verified / last-known-good model (usually gemini-live-1)
        val fastModel = when {
            !cached.isNullOrBlank() && cached.lowercase() !in excludedLower &&
                (cleanPref.isBlank() || cleanPref.equals(AUTO_LIVE_MODEL, ignoreCase = true) || cleanPref.equals(cached, ignoreCase = true)) -> cached
            !fallbackGood.isNullOrBlank() && fallbackGood.lowercase() !in excludedLower &&
                !fallbackGood.equals(cleanPref, ignoreCase = true) -> fallbackGood
            else -> null
        }
        if (fastModel != null) {
            onProgress("Switching to $fastModel...")
            val apiVersion = preferredVersions.first()
            val fastProbe = probeSingleCandidate(
                cleanKey = cleanKey,
                modelId = fastModel,
                apiVersion = apiVersion,
                voiceName = voiceName,
                affectiveVoice = affectiveVoice,
                timeoutMs = FAST_PROBE_TIMEOUT_MS
            )
            fastProbe.onSuccess { rttMs ->
                lastVerifiedModelId = fastModel
                lastKnownGoodModelId = fastModel
                lastVerifiedApiVersion = apiVersion
                val switched = cleanPref.isNotBlank() &&
                    !cleanPref.equals(AUTO_LIVE_MODEL, ignoreCase = true) &&
                    !cleanPref.equals(fastModel, ignoreCase = true)
                VoiceDiagnosticsLog.info("GeminiLive", "Fast fallback connect OK: $fastModel ($apiVersion, ${rttMs}ms, switched=$switched)")
                return@withContext Result.success(
                    LiveModelResolution(
                        modelId = fastModel,
                        apiVersion = apiVersion,
                        rttMs = rttMs,
                        switchedFromPreferred = switched,
                        preferredModelId = cleanPref
                    )
                )
            }.onFailure { err ->
                if (err is CancellationException) throw err
                val msg = err.message.orEmpty()
                if (msg.contains("API key galat", ignoreCase = true) ||
                    msg.contains("Internet connection", ignoreCase = true) ||
                    msg.contains("Quota ya rate limit", ignoreCase = true)
                ) {
                    return@withContext Result.failure(err)
                }
                if (lastVerifiedModelId.equals(fastModel, ignoreCase = true)) {
                    lastVerifiedModelId = null
                }
            }
        }

        // 3. Cached models.list discovery (skips redundant HTTP if fetched in last 10 min)
        val discoveredRes = listLiveModels(cleanKey)
        if (discoveredRes.isFailure) {
            val errMsg = discoveredRes.exceptionOrNull()?.message.orEmpty()
            if (errMsg.contains("API key galat", ignoreCase = true) ||
                errMsg.contains("Internet connection", ignoreCase = true)
            ) {
                return@withContext Result.failure(discoveredRes.exceptionOrNull()!!)
            }
        }
        val discovered = discoveredRes.getOrDefault(emptyList())
        val candidates = buildLiveCandidateModels(
            preferredModelId = cleanPref,
            discovered = discovered,
            cachedWorkingModelId = cached ?: fallbackGood,
            excludedModels = excludedLower
        ).take(MAX_WS_PROBE_CANDIDATES)

        val attemptErrors = mutableListOf<String>()

        for (candidate in candidates) {
            if (System.currentTimeMillis() - startedAtMs >= MAX_DISCOVERY_BUDGET_MS) {
                VoiceDiagnosticsLog.warn("GeminiLive", "Discovery budget (${MAX_DISCOVERY_BUDGET_MS}ms) reached — stopping probe loop")
                break
            }
            for (apiVersion in preferredVersions) {
                if (System.currentTimeMillis() - startedAtMs >= MAX_DISCOVERY_BUDGET_MS) break
                onProgress("Try: $candidate ($apiVersion)...")
                val probe = probeSingleCandidate(
                    cleanKey = cleanKey,
                    modelId = candidate,
                    apiVersion = apiVersion,
                    voiceName = voiceName,
                    affectiveVoice = affectiveVoice,
                    timeoutMs = PROBE_TIMEOUT_MS
                )
                var shouldBreakVersionLoop = false
                probe.onSuccess { rttMs ->
                    lastVerifiedModelId = candidate
                    lastKnownGoodModelId = candidate
                    lastVerifiedApiVersion = apiVersion
                    val switched = cleanPref.isNotBlank() &&
                        !cleanPref.equals(AUTO_LIVE_MODEL, ignoreCase = true) &&
                        !cleanPref.equals(candidate, ignoreCase = true)
                    VoiceDiagnosticsLog.info(
                        "GeminiLive",
                        "Resolved Live model: $candidate ($apiVersion, ${rttMs}ms, switched=$switched)"
                    )
                    return@withContext Result.success(
                        LiveModelResolution(
                            modelId = candidate,
                            apiVersion = apiVersion,
                            rttMs = rttMs,
                            switchedFromPreferred = switched,
                            preferredModelId = cleanPref
                        )
                    )
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    val msg = err.message.orEmpty()
                    attemptErrors.add("$candidate[$apiVersion]: ${msg.take(70)}")
                    if (msg.contains("API key galat", ignoreCase = true) ||
                        msg.contains("Internet connection", ignoreCase = true) ||
                        msg.contains("Quota ya rate limit", ignoreCase = true)
                    ) {
                        return@withContext Result.failure(err)
                    }
                    // Don't burn double timeout probing v1alpha when v1beta already timed out.
                    if (shouldSkipAlternateApiVersion(msg)) {
                        shouldBreakVersionLoop = true
                    }
                }
                if (shouldBreakVersionLoop) break
            }
        }

        val detail = if (attemptErrors.isNotEmpty()) {
            attemptErrors.take(3).joinToString(" | ")
        } else {
            "Koi candidate handshake pass nahi hua."
        }
        val finalMsg = "Working Gemini Live model connect nahi hua. Details: $detail"
        VoiceDiagnosticsLog.error("GeminiLive", finalMsg)
        Result.failure(IllegalStateException(finalMsg))
    }

    suspend fun discoverLiveModelId(
        apiKey: String,
        preferredModelId: String = DEFAULT_LIVE_MODEL
    ): Result<String> = withContext(Dispatchers.IO) {
        resolveWorkingLiveModel(
            apiKey = apiKey,
            preferredModelId = preferredModelId
        ).map { it.modelId }
    }

    /**
     * Performs a real BidiGenerateContent WebSocket handshake test across candidates & endpoints.
     */
    suspend fun testLiveConnection(
        apiKey: String,
        preferredModelId: String = DEFAULT_LIVE_MODEL,
        voiceName: String = "Aoede",
        affectiveVoice: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        resolveWorkingLiveModel(
            apiKey = apiKey,
            preferredModelId = preferredModelId,
            voiceName = voiceName,
            affectiveVoice = affectiveVoice
        ).map { res ->
            if (res.switchedFromPreferred) {
                "Live WS OK (${res.modelId} · ${res.apiVersion} · ${res.rttMs}ms) — '${res.preferredModelId}' available nahi tha, auto-switched."
            } else {
                "Live WS OK (${res.modelId} · ${res.apiVersion} · ${res.rttMs}ms)"
            }
        }.onSuccess {
            VoiceDiagnosticsLog.info("GeminiLive", "WS probe OK: $it")
        }.onFailure {
            VoiceDiagnosticsLog.error("GeminiLive", "WS probe failed: ${it.message}")
        }
    }

    private suspend fun probeSingleCandidate(
        cleanKey: String,
        modelId: String,
        apiVersion: String,
        voiceName: String,
        affectiveVoice: Boolean,
        timeoutMs: Long
    ): Result<Long> {
        var useAffectiveField = affectiveVoice && !isAffectiveUnsupported(modelId)
        var useTunedVad = !isTunedVadUnsupported(modelId)
        var lastFailure: Result<Long> = Result.failure(IllegalStateException("Probe failed ($modelId @ $apiVersion)"))

        repeat(3) {
            val attempt = probeSingleAttempt(
                cleanKey = cleanKey,
                modelId = modelId,
                apiVersion = apiVersion,
                voiceName = voiceName,
                affectiveVoice = affectiveVoice,
                includeAffectiveField = useAffectiveField,
                includeTunedVadFields = useTunedVad,
                timeoutMs = timeoutMs
            )
            if (attempt.isSuccess) return attempt
            lastFailure = attempt
            val msg = attempt.exceptionOrNull()?.message.orEmpty().lowercase()
            val looksAffectiveReject = msg.contains("emotion") || msg.contains("affective")
            val looksVadReject = msg.contains("sensitivity") || msg.contains("prefixpadding") || msg.contains("vad")
            when {
                useAffectiveField && (looksAffectiveReject || msg.contains("invalid") || msg.contains("reject")) -> {
                    markAffectiveUnsupported(modelId)
                    useAffectiveField = false
                }
                useTunedVad && (looksVadReject || msg.contains("invalid") || msg.contains("reject")) -> {
                    markTunedVadUnsupported(modelId)
                    useTunedVad = false
                }
                else -> return attempt
            }
        }
        return lastFailure
    }

    private suspend fun probeSingleAttempt(
        cleanKey: String,
        modelId: String,
        apiVersion: String,
        voiceName: String,
        affectiveVoice: Boolean,
        includeAffectiveField: Boolean,
        includeTunedVadFields: Boolean,
        timeoutMs: Long
    ): Result<Long> {
        val startMs = System.currentTimeMillis()
        val outcome = CompletableDeferred<Result<Long>>()
        val request = Request.Builder()
            .url(wsEndpointFor(apiVersion))
            .addHeader("x-goog-api-key", cleanKey)
            .build()

        val ws = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setup = buildSetupMessage(
                    modelId = modelId,
                    voiceName = voiceName,
                    pauseAfterSpeak = PauseAfterSpeak.AUTO,
                    systemInstruction = "Health check session.",
                    affectiveVoice = affectiveVoice,
                    includeAffectiveField = includeAffectiveField,
                    includeTunedVadFields = includeTunedVadFields,
                    resumptionHandle = null
                )
                runCatching { webSocket.send(setup.toString()) }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleProbeMessage(webSocket, text, startMs, outcome)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleProbeMessage(webSocket, bytes.utf8(), startMs, outcome)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!outcome.isCompleted) {
                    val code = response?.code
                    val msg = if (code != null) friendlyHttpError(code, "") else friendlyThrowableError(t)
                    outcome.complete(Result.failure(IllegalStateException(msg)))
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!outcome.isCompleted) {
                    outcome.complete(Result.failure(IllegalStateException(friendlyCloseReason(code, reason))))
                }
            }
        })

        return try {
            val res = withTimeoutOrNull(timeoutMs) { outcome.await() }
            if (res == null) {
                runCatching { ws.cancel() }
                Result.failure(IllegalStateException("Handshake timeout ($modelId @ $apiVersion)"))
            } else {
                runCatching { ws.close(1000, "Probe complete") }
                res
            }
        } catch (ce: CancellationException) {
            runCatching { ws.cancel() }
            throw ce
        }
    }

    private fun handleProbeMessage(
        ws: WebSocket,
        raw: String,
        startMs: Long,
        outcome: CompletableDeferred<Result<Long>>
    ) {
        if (outcome.isCompleted) return
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val errObj = json.optJSONObject("error")
        if (errObj != null) {
            val code = errObj.optInt("code", 0)
            val msg = errObj.optString("message", "").ifBlank { "Live WS error" }
            outcome.complete(Result.failure(IllegalStateException(if (code > 0) friendlyHttpError(code, raw) else msg)))
            ws.close(1000, "Probe error")
            return
        }
        if (json.has("setupComplete")) {
            val rtt = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            outcome.complete(Result.success(rtt))
            ws.close(1000, "Probe OK")
        }
    }

    /**
     * One-shot human-like voice narration over Gemini Live WebSocket.
     * Streams 24 kHz mono PCM16 chunks in real time directly to `onAudioChunk24k`.
     * Returns `Result.success(modelId)` when at least one audio chunk was received.
     */
    suspend fun streamNarration24k(
        apiKey: String,
        preferredModelId: String = DEFAULT_LIVE_MODEL,
        voiceName: String = "Aoede",
        text: String,
        stylePrompt: String = "Speak warmly, expressively, and naturally like a helpful human friend.",
        affectiveVoice: Boolean = true,
        speakingSpeed: Float = 1.0f,
        onAudioChunk24k: (ByteArray) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanText = text.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key missing hai."))
        }
        if (cleanText.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Narration text empty hai."))
        }

        val cleanPref = preferredModelId.trim().removePrefix("models/")
        val cached = lastVerifiedModelId
        val candidates = buildLiveCandidateModels(
            preferredModelId = cleanPref,
            discovered = emptyList(),
            cachedWorkingModelId = cached
        ).let { base ->
            // Prefer cached verified model first for instant narration start
            if (!cached.isNullOrBlank()) {
                (listOf(cached) + base).distinctBy { it.lowercase() }
            } else {
                base
            }
        }.take(6)

        val apiVersions = if (lastVerifiedApiVersion == API_V1_ALPHA) {
            listOf(API_V1_ALPHA, API_V1_BETA)
        } else {
            listOf(API_V1_BETA, API_V1_ALPHA)
        }

        var lastError: Throwable = IllegalStateException("Live narration connect nahi hua.")
        for (modelId in candidates) {
            for (apiVersion in apiVersions) {
                var includeAffective = affectiveVoice
                repeat(2) { attempt ->
                    val res = streamSingleNarrationAttempt(
                        cleanKey = cleanKey,
                        modelId = modelId,
                        apiVersion = apiVersion,
                        voiceName = voiceName,
                        text = cleanText,
                        stylePrompt = stylePrompt,
                        affectiveVoice = affectiveVoice,
                        includeAffectiveField = includeAffective,
                        speakingSpeed = speakingSpeed,
                        onAudioChunk24k = onAudioChunk24k
                    )
                    if (res.isSuccess) {
                        lastVerifiedModelId = modelId
                        lastVerifiedApiVersion = apiVersion
                        return@withContext Result.success(modelId)
                    }
                    val err = res.exceptionOrNull() ?: lastError
                    if (err is CancellationException) throw err
                    lastError = err
                    val msg = err.message.orEmpty()
                    if (msg.contains("API key galat", ignoreCase = true) ||
                        msg.contains("Internet connection", ignoreCase = true) ||
                        msg.contains("Quota ya rate limit", ignoreCase = true)
                    ) {
                        return@withContext Result.failure(err)
                    }
                    // Retry same model once without `enableAffectiveDialog` if rejected with 1007
                    if (attempt == 0 && includeAffective && msg.contains("1007")) {
                        includeAffective = false
                    } else {
                        return@repeat
                    }
                }
            }
        }
        Result.failure(lastError)
    }

    private suspend fun streamSingleNarrationAttempt(
        cleanKey: String,
        modelId: String,
        apiVersion: String,
        voiceName: String,
        text: String,
        stylePrompt: String,
        affectiveVoice: Boolean,
        includeAffectiveField: Boolean,
        speakingSpeed: Float,
        onAudioChunk24k: (ByteArray) -> Unit
    ): Result<Unit> {
        val done = CompletableDeferred<Result<Unit>>()
        val gotAudio = AtomicBoolean(false)
        val promptSent = AtomicBoolean(false)
        val speedNote = when {
            speakingSpeed <= 0.85f -> "Speak slightly slower with calm, clear pauses."
            speakingSpeed >= 1.2f -> "Speak briskly and energetically."
            else -> "Speak at a natural conversational pace."
        }
        val sysInstruction = buildString {
            append("You are LYRA, a warm, human-sounding personal assistant on Android. ")
            append(stylePrompt).append(' ')
            append(speedNote).append(' ')
            if (affectiveVoice) {
                append("Use rich, natural, empathetic human intonation—not robotic. ")
            }
            append("Read ONLY the exact sentence provided by the user aloud with no extra intro or outro words.")
        }

        val request = Request.Builder()
            .url(wsEndpointFor(apiVersion))
            .addHeader("x-goog-api-key", cleanKey)
            .build()

        val ws = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val setup = buildNarrationSetupMessage(
                    modelId = modelId,
                    voiceName = voiceName,
                    systemInstruction = sysInstruction,
                    includeAffectiveField = includeAffectiveField
                )
                webSocket.send(setup.toString())
            }

            override fun onMessage(webSocket: WebSocket, textMsg: String) {
                handleNarrationMessage(
                    ws = webSocket,
                    raw = textMsg,
                    narrationText = text,
                    promptSent = promptSent,
                    gotAudio = gotAudio,
                    done = done,
                    onAudioChunk24k = onAudioChunk24k
                )
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleNarrationMessage(
                    ws = webSocket,
                    raw = bytes.utf8(),
                    narrationText = text,
                    promptSent = promptSent,
                    gotAudio = gotAudio,
                    done = done,
                    onAudioChunk24k = onAudioChunk24k
                )
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!done.isCompleted) {
                    val code = response?.code
                    val msg = if (code != null) friendlyHttpError(code, "") else friendlyThrowableError(t)
                    done.complete(Result.failure(IllegalStateException(msg)))
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!done.isCompleted) {
                    if (gotAudio.get()) {
                        done.complete(Result.success(Unit))
                    } else {
                        done.complete(Result.failure(IllegalStateException("WS $code: ${friendlyCloseReason(code, reason)}")))
                    }
                }
            }
        })

        return try {
            val result = withTimeoutOrNull(NARRATION_TIMEOUT_MS) { done.await() }
                ?: if (gotAudio.get()) Result.success(Unit)
                else Result.failure(IllegalStateException("Narration timeout ($modelId @ $apiVersion)"))
            result
        } catch (ce: CancellationException) {
            runCatching { ws.close(1000, "Narration cancelled") }
            throw ce
        } finally {
            runCatching { ws.close(1000, "Narration done") }
        }
    }

    private fun handleNarrationMessage(
        ws: WebSocket,
        raw: String,
        narrationText: String,
        promptSent: AtomicBoolean,
        gotAudio: AtomicBoolean,
        done: CompletableDeferred<Result<Unit>>,
        onAudioChunk24k: (ByteArray) -> Unit
    ) {
        if (done.isCompleted) return
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return

        val errObj = root.optJSONObject("error")
        if (errObj != null) {
            val code = errObj.optInt("code", 0)
            val msg = errObj.optString("message", "").ifBlank { "Live narration error" }
            done.complete(Result.failure(IllegalStateException(if (code > 0) "$code: ${friendlyHttpError(code, raw)}" else msg)))
            ws.close(1000, "Narration error")
            return
        }

        if (root.has("setupComplete") && promptSent.compareAndSet(false, true)) {
            val clientTurn = JSONObject().put(
                "clientContent",
                JSONObject()
                    .put(
                        "turns",
                        JSONArray().put(
                            JSONObject()
                                .put("role", "user")
                                .put(
                                    "parts",
                                    JSONArray().put(
                                        JSONObject().put(
                                            "text",
                                            "Read this exact line aloud naturally in a warm human voice, without adding any extra words:\n$narrationText"
                                        )
                                    )
                                )
                        )
                    )
                    .put("turnComplete", true)
            )
            ws.send(clientTurn.toString())
            return
        }

        val serverContent = root.optJSONObject("serverContent") ?: return
        val parts = serverContent.optJSONObject("modelTurn")?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val inline = parts.getJSONObject(i).optJSONObject("inlineData") ?: continue
                val mime = inline.optString("mimeType", "")
                val data = inline.optString("data", "")
                if (mime.startsWith("audio/pcm") && data.isNotEmpty()) {
                    val bytes = Base64.decode(data, Base64.DEFAULT)
                    if (bytes.isNotEmpty()) {
                        gotAudio.set(true)
                        onAudioChunk24k(bytes)
                    }
                }
            }
        }
        if (serverContent.optBoolean("turnComplete", false)) {
            if (gotAudio.get()) {
                done.complete(Result.success(Unit))
            } else {
                done.complete(Result.failure(IllegalStateException("Live model ne audio return nahi kiya.")))
            }
            ws.close(1000, "Narration complete")
        }
    }

    fun connect(
        scope: CoroutineScope,
        apiKey: String,
        modelId: String,
        voiceName: String,
        pauseAfterSpeak: PauseAfterSpeak,
        systemInstruction: String,
        toolHandler: LiveToolHandler,
        callbacks: LiveSessionCallbacks,
        affectiveVoice: Boolean = true,
        includeAffectiveField: Boolean = affectiveVoice,
        includeTunedVadFields: Boolean = true,
        useSessionResumption: Boolean = true,
        apiVersion: String = lastVerifiedApiVersion
    ) {
        disconnect("Reconnecting")
        val cleanKey = apiKey.trim()
        val request = Request.Builder()
            .url(wsEndpointFor(apiVersion))
            .addHeader("x-goog-api-key", cleanKey)
            .build()

        lastActivityMs.set(System.currentTimeMillis())
        setupComplete.set(false)
        connectedNotified.set(false)

        val handle = if (useSessionResumption) sessionResumptionHandle else null
        VoiceDiagnosticsLog.info(
            "GeminiLive",
            "Connecting $modelId ($apiVersion, voice=$voiceName, affectiveField=$includeAffectiveField, tonePrompt=$affectiveVoice, tunedVad=$includeTunedVadFields, resume=${handle != null})"
        )

        val terminalFired = AtomicBoolean(false)
        val createdWs = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (ws !== webSocket) return
                lastActivityMs.set(System.currentTimeMillis())
                val setupMsg = buildSetupMessage(
                    modelId = modelId,
                    voiceName = voiceName,
                    pauseAfterSpeak = pauseAfterSpeak,
                    systemInstruction = systemInstruction,
                    affectiveVoice = affectiveVoice,
                    includeAffectiveField = includeAffectiveField,
                    includeTunedVadFields = includeTunedVadFields,
                    resumptionHandle = handle
                )
                val sent = runCatching { ws.send(setupMsg.toString()) }.getOrDefault(false)
                if (!sent) {
                    if (terminalFired.compareAndSet(false, true)) {
                        callbacks.onDisconnected("Setup message bhej nahi paaye.", 0)
                    }
                    return
                }
                startSetupWatchdog(scope, ws, modelId, terminalFired, callbacks)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (ws !== webSocket || terminalFired.get()) return
                handleServerMessage(scope, ws, text, modelId, toolHandler, terminalFired, callbacks)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (ws !== webSocket || terminalFired.get()) return
                handleServerMessage(scope, ws, bytes.utf8(), modelId, toolHandler, terminalFired, callbacks)
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                if (ws !== webSocket) return
                webSocket = null
                setupComplete.set(false)
                stopSetupWatchdog()
                stopIdleWatchdog()
                if (code == 1007 || code == 1008) clearResumptionHandle()
                runCatching { ws.close(1000, null) }
                if (terminalFired.compareAndSet(false, true)) {
                    val friendly = friendlyCloseReason(code, reason)
                    VoiceDiagnosticsLog.warn("GeminiLive", "Closing ($code): $friendly")
                    callbacks.onDisconnected(friendly, code)
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (ws !== webSocket) return
                webSocket = null
                setupComplete.set(false)
                stopSetupWatchdog()
                stopIdleWatchdog()
                if (terminalFired.compareAndSet(false, true)) {
                    val code = response?.code ?: 0
                    val msg = if (code > 0) friendlyHttpError(code, "") else friendlyThrowableError(t)
                    VoiceDiagnosticsLog.error("GeminiLive", "Failure ($code): $msg")
                    callbacks.onDisconnected(msg, code)
                }
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (ws !== webSocket) return
                webSocket = null
                setupComplete.set(false)
                stopSetupWatchdog()
                stopIdleWatchdog()
                if (code == 1007 || code == 1008) clearResumptionHandle()
                if (terminalFired.compareAndSet(false, true)) {
                    val friendly = friendlyCloseReason(code, reason)
                    if (code != 1000) VoiceDiagnosticsLog.warn("GeminiLive", "Closed ($code): $friendly")
                    callbacks.onDisconnected(friendly, code)
                }
            }
        })
        webSocket = createdWs
    }

    fun sendPcm16k(pcmBytes: ByteArray, hasSpeech: Boolean = true) {
        val ws = webSocket ?: return
        if (!setupComplete.get() || pcmBytes.isEmpty()) return
        if (hasSpeech) {
            lastActivityMs.set(System.currentTimeMillis())
        }
        val b64 = Base64.encodeToString(pcmBytes, Base64.NO_WRAP)
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "mediaChunks",
                JSONArray().put(
                    JSONObject()
                        .put("mimeType", "audio/pcm;rate=16000")
                        .put("data", b64)
                )
            )
        )
        runCatching { ws.send(payload.toString()) }
    }

    fun sendActivityStart(): Boolean {
        val ws = webSocket ?: return false
        if (!setupComplete.get()) return false
        lastActivityMs.set(System.currentTimeMillis())
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put("activityStart", JSONObject())
        )
        return runCatching { ws.send(payload.toString()) }.getOrDefault(false)
    }

    fun sendActivityEnd(): Boolean {
        val ws = webSocket ?: return false
        if (!setupComplete.get()) return false
        lastActivityMs.set(System.currentTimeMillis())
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put("activityEnd", JSONObject())
        )
        return runCatching { ws.send(payload.toString()) }.getOrDefault(false)
    }

    /**
     * Flushes any cached audio buffer on the server when the client pauses or ends speech
     * so automatic VAD responds immediately instead of waiting for silence timeout.
     */
    fun sendAudioStreamEnd(): Boolean {
        val ws = webSocket ?: return false
        if (!setupComplete.get()) return false
        val payload = buildAudioStreamEndMessage()
        return runCatching { ws.send(payload.toString()) }.getOrDefault(false)
    }

    fun sendImageJpeg(jpegBytes: ByteArray) {
        val ws = webSocket ?: return
        if (!setupComplete.get() || jpegBytes.isEmpty()) return
        lastActivityMs.set(System.currentTimeMillis())
        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "mediaChunks",
                JSONArray().put(
                    JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", b64)
                )
            )
        )
        runCatching { ws.send(payload.toString()) }
    }

    fun sendLanguageHint(languageInstruction: String) {
        val ws = webSocket ?: return
        if (!setupComplete.get()) return
        val payload = JSONObject().put(
            "clientContent",
            JSONObject()
                .put(
                    "turns",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put(
                                "parts",
                                JSONArray().put(
                                    JSONObject().put("text", "[Language update] From now on: $languageInstruction")
                                )
                            )
                    )
                )
                .put("turnComplete", true)
        )
        runCatching { ws.send(payload.toString()) }
    }

    fun sendTextTurn(text: String): Boolean {
        val ws = webSocket ?: return false
        val clean = text.trim()
        if (!setupComplete.get() || clean.isEmpty()) return false
        lastActivityMs.set(System.currentTimeMillis())
        val payload = JSONObject().put(
            "clientContent",
            JSONObject()
                .put(
                    "turns",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put(
                                "parts",
                                JSONArray().put(JSONObject().put("text", clean))
                            )
                    )
                )
                .put("turnComplete", true)
        )
        return runCatching { ws.send(payload.toString()) }.getOrDefault(false)
    }

    /**
     * Silently appends a Text Chat message to the active Live session context without triggering speech.
     */
    fun syncBackgroundMessage(role: String, text: String): Boolean {
        val ws = webSocket ?: return false
        val clean = text.trim()
        if (!setupComplete.get() || clean.isEmpty()) return false
        val safeRole = if (role.equals("model", ignoreCase = true)) "model" else "user"
        val payload = JSONObject().put(
            "clientContent",
            JSONObject()
                .put(
                    "turns",
                    JSONArray().put(
                        JSONObject()
                            .put("role", safeRole)
                            .put("parts", JSONArray().put(JSONObject().put("text", clean.take(600))))
                    )
                )
                .put("turnComplete", false)
        )
        return runCatching { ws.send(payload.toString()) }.getOrDefault(false)
    }

    fun sendContextAnnouncement(text: String) {
        val ws = webSocket ?: return
        if (!setupComplete.get() || text.isBlank()) return
        lastActivityMs.set(System.currentTimeMillis())
        val payload = JSONObject().put(
            "clientContent",
            JSONObject()
                .put(
                    "turns",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put(
                                "parts",
                                JSONArray().put(
                                    JSONObject().put("text", "[Background task update — briefly inform user in warm Hinglish]: ${text.take(400)}")
                                )
                            )
                    )
                )
                .put("turnComplete", true)
        )
        runCatching { ws.send(payload.toString()) }
    }

    fun disconnect(reason: String = "Stopped") {
        stopSetupWatchdog()
        stopIdleWatchdog()
        setupComplete.set(false)
        connectedNotified.set(false)
        val ws = webSocket
        webSocket = null
        runCatching { ws?.close(1000, reason) }
    }

    private fun startSetupWatchdog(
        scope: CoroutineScope,
        ws: WebSocket,
        modelId: String,
        terminalFired: AtomicBoolean,
        callbacks: LiveSessionCallbacks
    ) {
        stopSetupWatchdog()
        setupWatchJob = scope.launch(Dispatchers.Default) {
            delay(SETUP_TIMEOUT_MS)
            if (ws === webSocket && !setupComplete.get() && terminalFired.compareAndSet(false, true)) {
                disconnect("Setup timeout")
                callbacks.onDisconnected(
                    "Live session setup time out hua ($modelId). Doosra live model try karo ya network check karo.",
                    408
                )
            }
        }
    }

    private fun stopSetupWatchdog() {
        setupWatchJob?.cancel()
        setupWatchJob = null
    }

    private fun startIdleWatchdog(scope: CoroutineScope, callbacks: LiveSessionCallbacks) {
        stopIdleWatchdog()
        idleWatchJob = scope.launch(Dispatchers.Default) {
            while (true) {
                delay(5_000L)
                val idleMs = System.currentTimeMillis() - lastActivityMs.get()
                if (idleMs >= IDLE_SLEEP_TIMEOUT_MS) {
                    disconnect("Idle auto-sleep")
                    callbacks.onIdleTimeout()
                    break
                }
            }
        }
    }

    private fun stopIdleWatchdog() {
        idleWatchJob?.cancel()
        idleWatchJob = null
    }

    private fun markSessionReady(scope: CoroutineScope, modelId: String, callbacks: LiveSessionCallbacks) {
        stopSetupWatchdog()
        setupComplete.set(true)
        lastActivityMs.set(System.currentTimeMillis())
        if (connectedNotified.compareAndSet(false, true)) {
            VoiceDiagnosticsLog.info("GeminiLive", "Connected & ready ($modelId)")
            callbacks.onConnected(modelId)
            startIdleWatchdog(scope, callbacks)
        }
    }

    private fun handleServerMessage(
        scope: CoroutineScope,
        ws: WebSocket,
        rawText: String,
        modelId: String,
        toolHandler: LiveToolHandler,
        terminalFired: AtomicBoolean,
        callbacks: LiveSessionCallbacks
    ) {
        val root = runCatching { JSONObject(rawText) }.getOrNull() ?: return

        val errObj = root.optJSONObject("error")
        if (errObj != null) {
            val code = errObj.optInt("code", 0)
            val msg = errObj.optString("message", "").ifBlank { "Gemini Live error" }
            disconnect("Server error")
            if (terminalFired.compareAndSet(false, true)) {
                callbacks.onDisconnected(if (code > 0) friendlyHttpError(code, rawText) else msg, code)
            }
            return
        }

        root.optJSONObject("sessionResumptionUpdate")?.let { upd ->
            val resumable = upd.optBoolean("resumable", true)
            val newHandle = upd.optString("newHandle", "").trim()
            if (resumable && newHandle.isNotEmpty()) {
                sessionResumptionHandle = newHandle
            }
        }

        if (root.has("setupComplete")) {
            markSessionReady(scope, modelId, callbacks)
            return
        }

        if (root.has("goAway")) {
            disconnect("Session rotated by server")
            if (terminalFired.compareAndSet(false, true)) {
                callbacks.onDisconnected("Session rotated — auto-reconnecting...", GO_AWAY_CODE)
            }
            return
        }

        if (!setupComplete.get()) {
            markSessionReady(scope, modelId, callbacks)
        }

        val toolCall = root.optJSONObject("toolCall")
        if (toolCall != null) {
            lastActivityMs.set(System.currentTimeMillis())
            callbacks.onThinking()
            val fnCalls = toolCall.optJSONArray("functionCalls") ?: JSONArray()
            val responses = JSONArray()
            for (i in 0 until fnCalls.length()) {
                val fn = fnCalls.getJSONObject(i)
                val callId = fn.optString("id", "")
                val name = fn.optString("name", "")
                val args = fn.optJSONObject("args") ?: JSONObject()
                val resultText = when (name) {
                    "dispatch_tasks" -> toolHandler.dispatchTasks(args.optString("goal", ""))
                    "get_task_status" -> toolHandler.getTaskStatus()
                    "stop_all_tasks" -> toolHandler.stopAllTasks()
                    "remember_fact" -> toolHandler.rememberFact(args.optString("fact", ""))
                    "go_to_sleep" -> toolHandler.goToSleep()
                    else -> "Unknown bridge tool: $name"
                }
                responses.put(
                    JSONObject()
                        .put("id", callId)
                        .put("name", name)
                        .put("response", JSONObject().put("result", resultText))
                )
            }
            runCatching {
                ws.send(
                    JSONObject()
                        .put("toolResponse", JSONObject().put("functionResponses", responses))
                        .toString()
                )
            }
            return
        }

        val serverContent = root.optJSONObject("serverContent") ?: return
        if (serverContent.optBoolean("interrupted", false)) {
            lastActivityMs.set(System.currentTimeMillis())
            callbacks.onInterrupted()
            return
        }

        val inTranscript = serverContent.optJSONObject("inputTranscription")?.optString("text", "").orEmpty()
        if (inTranscript.isNotBlank()) {
            lastActivityMs.set(System.currentTimeMillis())
            callbacks.onUserTranscript(inTranscript)
        }

        val outTranscript = serverContent.optJSONObject("outputTranscription")?.optString("text", "").orEmpty()
        if (outTranscript.isNotBlank()) {
            lastActivityMs.set(System.currentTimeMillis())
            callbacks.onTranscript(outTranscript)
        }

        val modelTurn = serverContent.optJSONObject("modelTurn")
        val parts = modelTurn?.optJSONArray("parts")
        if (parts != null) {
            for (i in 0 until parts.length()) {
                val part = parts.getJSONObject(i)
                val inline = part.optJSONObject("inlineData")
                if (inline != null) {
                    val mime = inline.optString("mimeType", "")
                    val data = inline.optString("data", "")
                    if (mime.startsWith("audio/pcm") && data.isNotEmpty()) {
                        lastActivityMs.set(System.currentTimeMillis())
                        val bytes = Base64.decode(data, Base64.DEFAULT)
                        callbacks.onAudioChunk24k(bytes)
                    }
                }
                val t = part.optString("text", "")
                if (t.isNotBlank()) {
                    lastActivityMs.set(System.currentTimeMillis())
                    callbacks.onTranscript(t)
                }
            }
        }

        if (serverContent.optBoolean("turnComplete", false)) {
            callbacks.onTurnComplete()
        }
    }

    internal fun buildNarrationSetupMessage(
        modelId: String,
        voiceName: String,
        systemInstruction: String,
        includeAffectiveField: Boolean = false
    ): JSONObject {
        val fullModel = if (modelId.startsWith("models/")) modelId else "models/$modelId"
        val genConfig = JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put(
                "speechConfig",
                JSONObject().put(
                    "voiceConfig",
                    JSONObject().put(
                        "prebuiltVoiceConfig",
                        JSONObject().put("voiceName", voiceName.ifBlank { "Aoede" })
                    )
                )
            )
        if (includeAffectiveField) {
            genConfig.put("enableAffectiveDialog", true)
        }
        val setupObj = JSONObject()
            .put("model", fullModel)
            .put("generationConfig", genConfig)
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemInstruction))
                )
            )
        return JSONObject().put("setup", setupObj)
    }

    internal fun buildSetupMessage(
        modelId: String,
        voiceName: String,
        pauseAfterSpeak: PauseAfterSpeak,
        systemInstruction: String,
        affectiveVoice: Boolean = true,
        includeAffectiveField: Boolean = affectiveVoice,
        includeTunedVadFields: Boolean = true,
        resumptionHandle: String? = null
    ): JSONObject {
        val fullModel = if (modelId.startsWith("models/")) modelId else "models/$modelId"
        val declarations = JSONArray().apply {
            put(
                JSONObject()
                    .put("name", "dispatch_tasks")
                    .put("description", "Dispatch a user goal to LYRA's multi-task engine.")
                    .put(
                        "parameters",
                        JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", JSONObject().put("goal", JSONObject().put("type", "STRING")))
                            .put("required", JSONArray().put("goal"))
                    )
            )
            put(
                JSONObject()
                    .put("name", "get_task_status")
                    .put("description", "Get live status summary of running background/UI tasks.")
            )
            put(
                JSONObject()
                    .put("name", "stop_all_tasks")
                    .put("description", "Immediately stop all running tasks and cancel pending actions.")
            )
            put(
                JSONObject()
                    .put("name", "remember_fact")
                    .put("description", "Save a durable personal fact or user preference to LYRA's unified memory.")
                    .put(
                        "parameters",
                        JSONObject()
                            .put("type", "OBJECT")
                            .put("properties", JSONObject().put("fact", JSONObject().put("type", "STRING")))
                            .put("required", JSONArray().put("fact"))
                    )
            )
            put(
                JSONObject()
                    .put("name", "go_to_sleep")
                    .put("description", "Close live session and return to standby mode to save API cost.")
            )
        }

        val vadConfig = JSONObject().apply {
            if (pauseAfterSpeak == PauseAfterSpeak.OFF) {
                put("disabled", true)
            } else {
                put("disabled", false)
                if (includeTunedVadFields) {
                    put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                    put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                    put("prefixPaddingMs", VAD_PREFIX_PADDING_MS)
                }
                put("silenceDurationMs", pauseAfterSpeak.silenceMs.toInt())
            }
        }

        val effectiveInstruction = if (affectiveVoice) {
            "$systemInstruction\nUse expressive, emotionally attuned vocal intonation matching the user's mood while remaining natural and clear."
        } else {
            "$systemInstruction\nMaintain a calm, balanced, neutral vocal delivery."
        }

        val genConfig = JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put(
                "speechConfig",
                JSONObject().put(
                    "voiceConfig",
                    JSONObject().put(
                        "prebuiltVoiceConfig",
                        JSONObject().put("voiceName", voiceName.ifBlank { "Aoede" })
                    )
                )
            )
        if (includeAffectiveField) {
            genConfig.put("enableAffectiveDialog", true)
        }

        val setupObj = JSONObject()
            .put("model", fullModel)
            .put("generationConfig", genConfig)
            .put(
                "realtimeInputConfig",
                JSONObject().put("automaticActivityDetection", vadConfig)
            )
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
            .put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", effectiveInstruction))
                )
            )
            .put(
                "tools",
                JSONArray().put(JSONObject().put("functionDeclarations", declarations))
            )

        if (resumptionHandle != null) {
            setupObj.put("sessionResumption", JSONObject().put("handle", resumptionHandle))
        } else {
            setupObj.put("sessionResumption", JSONObject())
        }

        return JSONObject().put("setup", setupObj)
    }

    internal fun buildAudioStreamEndMessage(): JSONObject = JSONObject().put(
        "realtimeInput",
        JSONObject().put("audioStreamEnd", true)
    )

    private fun friendlyCloseReason(code: Int, reason: String): String {
        val clean = reason.trim()
        return when {
            code == 1007 -> "Live model ne setup/audio reject kiya: ${clean.ifBlank { "invalid request" }}"
            code == 1008 -> "Model ya API key permission issue: ${clean.ifBlank { "policy/model unavailable" }}"
            code == 1011 -> "Gemini Live server error: ${clean.ifBlank { "internal error" }}"
            clean.isNotBlank() -> clean
            code == 1000 -> "Session closed"
            else -> "Live session band hua (code $code)."
        }
    }

    private fun friendlyHttpError(code: Int, body: String): String {
        val apiMsg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        return when (code) {
            400, 401, 403 -> "API key galat ya invalid hai (HTTP $code). Voice engine me valid key daalo."
            404 -> "Selected live model available nahi hai (404). Voice engine me doosra model chuno."
            429 -> "Quota ya rate limit khatam ho gayi (429). Thodi der baad try karo."
            in 500..599 -> "Gemini Live server busy hai (HTTP $code). Dobara try karo."
            else -> apiMsg.ifBlank { "Live API error (HTTP $code)." }
        }
    }

    private fun friendlyThrowableError(t: Throwable): String = when (t) {
        is UnknownHostException, is ConnectException -> "Internet connection nahi hai. Network check karo."
        is SocketTimeoutException -> "Server se response time out ho gaya. Dobara try karo."
        is IOException -> "Network error aa gaya. Connection check karo."
        else -> t.message?.takeIf { it.isNotBlank() } ?: "Live voice connection fail hua."
    }

    companion object {
        const val API_V1_BETA = "v1beta"
        const val API_V1_ALPHA = "v1alpha"
        private const val SETUP_TIMEOUT_MS = 10_000L
        private const val FAST_PROBE_TIMEOUT_MS = 2_500L
        private const val PROBE_TIMEOUT_MS = 2_800L
        private const val MAX_DISCOVERY_BUDGET_MS = 8_500L
        private const val DISCOVERY_CACHE_MS = 10 * 60_000L
        private const val NARRATION_TIMEOUT_MS = 16_000L
        private const val MAX_MODEL_PAGES = 3
        private const val MAX_WS_PROBE_CANDIDATES = 5

        const val GO_AWAY_CODE = 1001
        const val IDLE_SLEEP_TIMEOUT_MS = 120_000L // 2 minutes
        const val AUTO_LIVE_MODEL = "auto"
        const val DEFAULT_LIVE_MODEL = "gemini-live-1"

        private data class DiscoveryCacheEntry(
            val keyHash: Int,
            val models: List<String>,
            val fetchedAtMs: Long
        )

        @Volatile
        private var cachedDiscoveredModels: DiscoveryCacheEntry? = null

        @Volatile
        internal var lastVerifiedModelId: String? = null

        @Volatile
        internal var lastKnownGoodModelId: String? = null

        @Volatile
        internal var lastVerifiedApiVersion: String = API_V1_BETA

        private val unsupportedAffectiveModels = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        private val unsupportedTunedVadModels = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        internal const val VAD_PREFIX_PADDING_MS = 240

        internal fun shouldSkipAlternateApiVersion(errorMessage: String): Boolean {
            val lower = errorMessage.lowercase()
            return lower.contains("timeout") || lower.contains("timed out")
        }

        fun markAffectiveUnsupported(modelId: String) {
            if (modelId.isNotBlank()) unsupportedAffectiveModels.add(modelId.trim().lowercase())
        }

        fun isAffectiveUnsupported(modelId: String): Boolean =
            unsupportedAffectiveModels.contains(modelId.trim().lowercase())

        fun getUnsupportedAffectiveModels(): Set<String> = unsupportedAffectiveModels.toSet()

        fun markTunedVadUnsupported(modelId: String) {
            if (modelId.isNotBlank()) unsupportedTunedVadModels.add(modelId.trim().lowercase())
        }

        fun isTunedVadUnsupported(modelId: String): Boolean =
            unsupportedTunedVadModels.contains(modelId.trim().lowercase())

        fun getUnsupportedTunedVadModels(): Set<String> = unsupportedTunedVadModels.toSet()

        fun clearCachedLiveModel() {
            lastVerifiedModelId = null
            lastVerifiedApiVersion = API_V1_BETA
        }

        fun clearCapabilityCache() {
            unsupportedAffectiveModels.clear()
            unsupportedTunedVadModels.clear()
            cachedDiscoveredModels = null
            lastKnownGoodModelId = null
        }

        internal fun wsEndpointFor(apiVersion: String): String =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.$apiVersion.GenerativeService.BidiGenerateContent"

        internal data class ParsedLiveModelsPage(
            val liveModelIds: List<String>,
            val nextPageToken: String?,
            val totalScanned: Int
        )

        /**
         * Parses one page of `models.list` JSON. Matches explicit `bidiGenerateContent` OR known
         * native-audio/live model names, while never dropping `gemini-2.5-*` models.
         */
        internal fun parseLiveModelsPage(body: String): ParsedLiveModelsPage {
            val root = runCatching { JSONObject(body) }.getOrNull()
                ?: return ParsedLiveModelsPage(emptyList(), null, 0)
            val models = root.optJSONArray("models") ?: JSONArray()
            val explicitBidi = mutableListOf<String>()
            val nameHeuristic = mutableListOf<String>()

            for (i in 0 until models.length()) {
                val m = models.optJSONObject(i) ?: continue
                val id = m.optString("name", "").removePrefix("models/").trim()
                if (id.isEmpty()) continue
                val lower = id.lowercase()
                val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                var supportsBidi = false
                for (j in 0 until methods.length()) {
                    if (methods.optString(j).equals("bidiGenerateContent", ignoreCase = true)) {
                        supportsBidi = true
                        break
                    }
                }
                val looksLive = lower.contains("native-audio") ||
                    lower.contains("-live") ||
                    lower.contains("live-") ||
                    lower.startsWith("gemini-live")

                if (supportsBidi) {
                    explicitBidi.add(id)
                } else if (looksLive && !lower.contains("tts") && !lower.contains("embedding")) {
                    nameHeuristic.add(id)
                }
            }

            val combined = (explicitBidi + nameHeuristic).distinctBy { it.lowercase() }
            val nextToken = root.optString("nextPageToken", "").trim().takeIf { it.isNotEmpty() }
            return ParsedLiveModelsPage(
                liveModelIds = combined,
                nextPageToken = nextToken,
                totalScanned = models.length()
            )
        }

        internal fun sortLiveModels(models: List<String>): List<String> {
            val distinct = models.distinctBy { it.lowercase() }
            val nonDeprecated = distinct.filterNot { id ->
                val lower = id.lowercase()
                lower.startsWith("gemini-1") || lower == "gemini-2.0-flash-live-001"
            }
            val source = nonDeprecated.ifEmpty { distinct }
            return source.sortedBy { id -> liveModelPriority(id) }
        }

        private fun liveModelPriority(id: String): Int {
            val lower = id.lowercase()
            return when {
                lower == "gemini-live-1" -> 0
                lower == "gemini-3.8-live" -> 1
                lower.contains("3.8-live-extended-thinking") -> 2
                lower.contains("3.8-live") -> 3
                lower == "gemini-3.1-flash-live-preview" -> 4
                lower.contains("3.1-flash-live") || lower.contains("3.1-live") -> 5
                lower == "gemini-3.5-flash-live" || lower == "gemini-3.5-live" -> 6
                lower.contains("3.5-flash-live") || lower.contains("3.5-live") -> 7
                lower == "gemini-4-live" -> 8
                lower.contains("4-live") -> 9
                lower.contains("3-flash-live") -> 10
                lower == "gemini-2.5-flash-native-audio-preview-12-2025" -> 11
                lower == "gemini-2.5-flash-native-audio-latest" -> 12
                lower.contains("2.5-flash-native-audio") -> 13
                lower.contains("live-2.5-flash-native-audio") -> 14
                lower.contains("live-2.5") -> 15
                lower.contains("native-audio") -> 16
                lower.contains("flash") -> 17
                else -> 18
            }
        }

        internal fun buildLiveCandidateModels(
            preferredModelId: String,
            discovered: List<String>,
            cachedWorkingModelId: String? = null,
            excludedModels: Set<String> = emptySet()
        ): List<String> {
            val excludedLower = excludedModels.map { it.trim().lowercase() }.toSet()
            val cleanPref = preferredModelId.trim().removePrefix("models/")
            val ordered = mutableListOf<String>()
            if (cleanPref.isNotBlank() && !cleanPref.equals(AUTO_LIVE_MODEL, ignoreCase = true)) {
                ordered.add(cleanPref)
            }
            if (!cachedWorkingModelId.isNullOrBlank()) {
                ordered.add(cachedWorkingModelId)
            }
            ordered.addAll(sortLiveModels(discovered))
            ordered.addAll(KNOWN_LIVE_FALLBACKS)
            return ordered
                .map { it.trim().removePrefix("models/") }
                .filter { it.isNotBlank() && it.lowercase() !in excludedLower }
                .distinctBy { it.lowercase() }
        }

        /**
         * Official + requested Live model fallback chain used whenever REST metadata is empty or a selected ID is unavailable.
         */
        val KNOWN_LIVE_FALLBACKS = listOf(
            "gemini-live-1",
            "gemini-4-live",
            "gemini-3.8-live",
            "gemini-3.5-flash-live",
            "gemini-3.1-flash-live-preview",
            "gemini-3.1-flash-live",
            "gemini-2.5-flash-native-audio-preview-12-2025",
            "gemini-2.5-flash-native-audio-latest",
            "gemini-live-2.5-flash-native-audio",
            "gemini-live-2.5-flash-preview-native-audio-09-2025"
        )

        data class LiveVoiceModelOption(
            val id: String,
            val label: String,
            val subtitle: String
        )

        data class LiveVoiceOption(
            val name: String,
            val tone: String
        )

        val LIVE_VOICE_MODELS = listOf(
            LiveVoiceModelOption("gemini-live-1", "Live 1 (GA) ★", "Official Stable Bidi"),
            LiveVoiceModelOption("gemini-4-live", "4 Live", "Next-Gen · Auto-fallback"),
            LiveVoiceModelOption("gemini-3.8-live", "3.8 Live", "Flagship · Auto-fallback"),
            LiveVoiceModelOption("gemini-3.5-flash-live", "3.5 Live", "Fast Real-Time Audio"),
            LiveVoiceModelOption("gemini-3.1-flash-live-preview", "3.1 Live Preview", "Official Live Preview"),
            LiveVoiceModelOption("gemini-3.1-flash-live", "3.1 Live", "Stable 3.1 Alias"),
            LiveVoiceModelOption("gemini-2.5-flash-native-audio-preview-12-2025", "2.5 Native Audio", "Stable Human Voice"),
            LiveVoiceModelOption("gemini-2.5-flash-native-audio-latest", "2.5 Native Latest", "Official Live Alias"),
            LiveVoiceModelOption(AUTO_LIVE_MODEL, "Auto (Best Live)", "Probe & pick working")
        )

        val LIVE_VOICES = listOf(
            LiveVoiceOption("Aoede", "Breezy"),
            LiveVoiceOption("Zephyr", "Bright"),
            LiveVoiceOption("Puck", "Upbeat"),
            LiveVoiceOption("Kore", "Firm"),
            LiveVoiceOption("Charon", "Calm"),
            LiveVoiceOption("Fenrir", "Energetic"),
            LiveVoiceOption("Leda", "Youthful"),
            LiveVoiceOption("Orus", "Steady"),
            LiveVoiceOption("Autonoe", "Clear"),
            LiveVoiceOption("Umbriel", "Warm"),
            LiveVoiceOption("Callirrhoe", "Smooth"),
            LiveVoiceOption("Despina", "Gentle")
        )

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(4, 3, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
}
