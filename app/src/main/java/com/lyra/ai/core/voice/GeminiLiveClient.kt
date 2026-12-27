package com.lyra.ai.core.voice

import android.util.Base64
import com.lyra.ai.core.data.PauseAfterSpeak
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

interface LiveToolHandler {
    fun dispatchTasks(goal: String): String
    fun getTaskStatus(): String
    fun stopAllTasks(): String
    fun goToSleep(): String
}

interface LiveSessionCallbacks {
    fun onConnected(modelId: String)
    fun onAudioChunk24k(pcmBytes: ByteArray)
    fun onTranscript(text: String)
    fun onThinking()
    fun onInterrupted()
    fun onTurnComplete()
    fun onIdleTimeout()
    fun onDisconnected(reason: String)
}

/**
 * Gemini v1beta BidiGenerateContent WebSocket client.
 * - Authenticates via `x-goog-api-key` header ONLY (never URL params).
 * - Dynamically resolves a Live-capable model from `models.list` (no hardcoded model ID).
 * - Registers exactly four bridge tools: dispatch_tasks, get_task_status, stop_all_tasks, go_to_sleep.
 * - Enforces a 2-minute idle auto-sleep timer that closes the WebSocket fully (zero API cost).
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

    suspend fun listLiveModels(apiKey: String): Result<List<String>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key missing hai."))
        }
        val req = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models")
            .addHeader("x-goog-api-key", cleanKey)
            .get()
            .build()

        runCatching {
            okHttpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code !in 200..299) {
                    error(friendlyHttpError(resp.code, body))
                }
                val models = JSONObject(body).optJSONArray("models") ?: JSONArray()
                val liveModels = mutableListOf<String>()
                for (i in 0 until models.length()) {
                    val m = models.getJSONObject(i)
                    val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                    var supportsBidi = false
                    for (j in 0 until methods.length()) {
                        if (methods.optString(j).equals("bidiGenerateContent", ignoreCase = true)) {
                            supportsBidi = true
                            break
                        }
                    }
                    if (supportsBidi) {
                        val id = m.optString("name", "").removePrefix("models/")
                        if (id.isNotBlank()) liveModels.add(id)
                    }
                }
                val modernLive = liveModels.filterNot {
                    val lower = it.lowercase()
                    lower.startsWith("gemini-1") || lower.startsWith("gemini-2")
                }
                val source = modernLive.ifEmpty { liveModels }
                source.distinct().sortedBy { id ->
                    when {
                        id.equals("gemini-3.8-live", ignoreCase = true) -> 0
                        id.contains("3.8-live-extended-thinking", ignoreCase = true) -> 1
                        id.contains("3.8-live", ignoreCase = true) -> 2
                        id.contains("3.5-flash-live", ignoreCase = true) -> 3
                        id.contains("3.1-flash-live", ignoreCase = true) -> 4
                        id.contains("3-flash-live", ignoreCase = true) -> 5
                        id.contains("flash", ignoreCase = true) -> 6
                        else -> 7
                    }
                }
            }
        }.recoverCatching { err ->
            throw IllegalStateException(friendlyThrowableError(err))
        }
    }

    suspend fun discoverLiveModelId(
        apiKey: String,
        preferredModelId: String = DEFAULT_LIVE_MODEL
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanPref = preferredModelId.trim().removePrefix("models/")
        val liveModelsResult = listLiveModels(apiKey)
        liveModelsResult.mapCatching { liveModels ->
            if (liveModels.isEmpty()) {
                error("Account me koi Live (bidiGenerateContent) model available nahi mila.")
            }
            if (cleanPref.isNotBlank() && !cleanPref.equals(AUTO_LIVE_MODEL, ignoreCase = true)) {
                liveModels.firstOrNull { it.equals(cleanPref, ignoreCase = true) }
                    ?.let { return@mapCatching it }
            }
            liveModels.firstOrNull { it.equals("gemini-3.8-live", ignoreCase = true) }
                ?: liveModels.firstOrNull { it.contains("3.8-live", ignoreCase = true) }
                ?: liveModels.firstOrNull { it.contains("3.5-flash-live", ignoreCase = true) }
                ?: liveModels.firstOrNull { it.contains("3.1-flash-live", ignoreCase = true) }
                ?: liveModels.firstOrNull { it.contains("flash", ignoreCase = true) }
                ?: liveModels.first()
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
        callbacks: LiveSessionCallbacks
    ) {
        disconnect("Reconnecting")
        val cleanKey = apiKey.trim()
        val request = Request.Builder()
            .url(WS_ENDPOINT)
            .addHeader("x-goog-api-key", cleanKey)
            .build()

        lastActivityMs.set(System.currentTimeMillis())
        setupComplete.set(false)
        connectedNotified.set(false)

        val createdWs = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (ws !== webSocket) return
                lastActivityMs.set(System.currentTimeMillis())
                val setupMsg = buildSetupMessage(modelId, voiceName, pauseAfterSpeak, systemInstruction)
                ws.send(setupMsg.toString())
                startSetupWatchdog(scope, ws, modelId, callbacks)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (ws !== webSocket) return
                handleServerMessage(scope, ws, text, modelId, toolHandler, callbacks)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (ws !== webSocket) return
                handleServerMessage(scope, ws, bytes.utf8(), modelId, toolHandler, callbacks)
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                if (ws !== webSocket) return
                webSocket = null
                setupComplete.set(false)
                stopSetupWatchdog()
                stopIdleWatchdog()
                runCatching { ws.close(1000, null) }
                callbacks.onDisconnected(friendlyCloseReason(code, reason))
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (ws !== webSocket) return
                webSocket = null
                setupComplete.set(false)
                val code = response?.code
                val msg = when {
                    code != null -> friendlyHttpError(code, "")
                    else -> friendlyThrowableError(t)
                }
                stopSetupWatchdog()
                stopIdleWatchdog()
                callbacks.onDisconnected(msg)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (ws !== webSocket) return
                webSocket = null
                setupComplete.set(false)
                stopSetupWatchdog()
                stopIdleWatchdog()
                callbacks.onDisconnected(friendlyCloseReason(code, reason))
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
        ws.send(payload.toString())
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
        ws.send(payload.toString())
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
        ws.send(payload.toString())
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
        callbacks: LiveSessionCallbacks
    ) {
        stopSetupWatchdog()
        setupWatchJob = scope.launch(Dispatchers.Default) {
            delay(SETUP_TIMEOUT_MS)
            if (ws === webSocket && !setupComplete.get()) {
                disconnect("Setup timeout")
                callbacks.onDisconnected("Live session setup time out hua ($modelId). Doosra live model try karo ya network check karo.")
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
        callbacks: LiveSessionCallbacks
    ) {
        val root = runCatching { JSONObject(rawText) }.getOrNull() ?: return

        // Surface explicit server errors cleanly
        val errObj = root.optJSONObject("error")
        if (errObj != null) {
            val code = errObj.optInt("code", 0)
            val msg = errObj.optString("message", "").ifBlank { "Gemini Live error" }
            disconnect("Server error")
            callbacks.onDisconnected(if (code > 0) friendlyHttpError(code, rawText) else msg)
            return
        }

        // Wait for setupComplete acknowledgment before streaming mic PCM
        if (root.has("setupComplete")) {
            markSessionReady(scope, modelId, callbacks)
            return
        }

        // Server warning before closing session
        if (root.has("goAway")) {
            disconnect("Session rotated by server")
            callbacks.onDisconnected("Session time limit poora hua. Wake tap karke dobara connect karo.")
            return
        }

        // Fallback if server sends content before explicit setupComplete
        if (!setupComplete.get()) {
            markSessionReady(scope, modelId, callbacks)
        }

        // Tool calls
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
            ws.send(
                JSONObject()
                    .put("toolResponse", JSONObject().put("functionResponses", responses))
                    .toString()
            )
            return
        }

        val serverContent = root.optJSONObject("serverContent") ?: return
        if (serverContent.optBoolean("interrupted", false)) {
            lastActivityMs.set(System.currentTimeMillis())
            callbacks.onInterrupted()
            return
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

    private fun buildSetupMessage(
        modelId: String,
        voiceName: String,
        pauseAfterSpeak: PauseAfterSpeak,
        systemInstruction: String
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
                    .put("name", "go_to_sleep")
                    .put("description", "Close live session and return to sleep/wake mode to save API cost.")
            )
        }

        val vadConfig = JSONObject().apply {
            if (pauseAfterSpeak == PauseAfterSpeak.OFF) {
                put("disabled", true)
            } else {
                put("disabled", false)
                put("silenceDurationMs", pauseAfterSpeak.silenceMs.toInt())
            }
        }

        return JSONObject().put(
            "setup",
            JSONObject()
                .put("model", fullModel)
                .put(
                    "generationConfig",
                    JSONObject()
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
                )
                .put(
                    "realtimeInputConfig",
                    JSONObject().put("automaticActivityDetection", vadConfig)
                )
                .put("outputAudioTranscription", JSONObject())
                .put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemInstruction))
                    )
                )
                .put(
                    "tools",
                    JSONArray().put(JSONObject().put("functionDeclarations", declarations))
                )
        )
    }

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
        private const val WS_ENDPOINT =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        private const val SETUP_TIMEOUT_MS = 15_000L
        const val IDLE_SLEEP_TIMEOUT_MS = 120_000L // 2 minutes
        const val AUTO_LIVE_MODEL = "auto"
        const val DEFAULT_LIVE_MODEL = "gemini-3.8-live"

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
            LiveVoiceModelOption("gemini-3.8-live", "3.8 Live ★", "Flagship · Native Audio"),
            LiveVoiceModelOption("gemini-3.8-live-extended-thinking", "3.8 Thinking", "Deep Reasoning Live"),
            LiveVoiceModelOption("gemini-3.5-flash-live", "3.5 Flash Live", "Fast Real-Time Audio"),
            LiveVoiceModelOption("gemini-3.1-flash-live-preview", "3.1 Flash Live", "Low-Latency Preview"),
            LiveVoiceModelOption("gemini-3-flash-live", "3 Flash Live", "Balanced Live Audio"),
            LiveVoiceModelOption(AUTO_LIVE_MODEL, "Auto (Latest)", "models.list se best choose")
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
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS) // infinite read timeout for WebSocket
            .pingInterval(25, TimeUnit.SECONDS)
            .build()
    }
}
