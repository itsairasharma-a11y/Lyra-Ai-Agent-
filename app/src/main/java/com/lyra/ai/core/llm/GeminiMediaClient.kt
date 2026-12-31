package com.lyra.ai.core.llm

import android.util.Base64
import com.lyra.ai.core.voice.VoiceDiagnosticsLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class GeneratedImageResult(
    val bytes: ByteArray,
    val mimeType: String,
    val caption: String,
    val modelUsed: String
)

data class GeneratedVideoResult(
    val bytes: ByteArray,
    val mimeType: String,
    val modelUsed: String
)

/**
 * Gemini Image (native `generateContent` + Imagen `:predict`) and Veo Video (`:predictLongRunning`)
 * REST client using `x-goog-api-key` strictly in headers (never in URLs or logs).
 */
class GeminiMediaClient(
    private val okHttpClient: OkHttpClient = defaultClient()
) : ImageGenerationProvider, VideoGenerationProvider {

    override val id: String = "gemini_cloud_media"
    override val displayLabel: String = "Gemini Cloud"
    override val isAvailable: Boolean = true

    override suspend fun generateImage(
        apiKey: String,
        prompt: String,
        referenceImageBase64: String?,
        referenceImageMime: String?,
        onStatus: (String) -> Unit
    ): Result<GeneratedImageResult> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanPrompt = prompt.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key missing hai. Voice engine me save karo."))
        }
        if (cleanPrompt.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Image prompt khaali hai."))
        }

        val discovered = discoverMediaModels(cleanKey)
        val candidates = buildImageCandidateModels(
            discovered = discovered.imageModels,
            hasReferenceImage = !referenceImageBase64.isNullOrBlank()
        )
        val errors = mutableListOf<Pair<String, String>>()

        for ((idx, modelId) in candidates.withIndex()) {
            val isImagen = modelId.lowercase().startsWith("imagen-")
            if (isImagen && !referenceImageBase64.isNullOrBlank()) {
                // Imagen :predict text-to-image doesn't take generic chat inline editing input here
                continue
            }
            if (idx > 0) {
                onStatus("Image model '$modelId' try ho raha hai...")
            } else {
                onStatus("Image ban rahi hai ($modelId)...")
            }

            val res = if (isImagen) {
                callImagenPredict(cleanKey, modelId, cleanPrompt)
            } else {
                callGeminiImageGenerate(
                    cleanKey = cleanKey,
                    modelId = modelId,
                    prompt = cleanPrompt,
                    referenceBase64 = referenceImageBase64,
                    referenceMime = referenceImageMime
                )
            }

            if (res.isSuccess) {
                val result = res.getOrThrow()
                VoiceDiagnosticsLog.info("GeminiMedia", "Image generated via ${result.modelUsed}")
                return@withContext Result.success(result)
            }

            val msg = res.exceptionOrNull()?.message.orEmpty().ifBlank { "Unknown error" }
            errors.add(modelId to msg)
            VoiceDiagnosticsLog.warn("GeminiMedia", "Image model '$modelId' failed: $msg")
            if (msg.contains("API key galat", ignoreCase = true) ||
                msg.contains("Internet connection", ignoreCase = true)
            ) {
                return@withContext Result.failure(IllegalStateException(msg))
            }
        }

        Result.failure(IllegalStateException(summarizeMediaErrors("Image", errors)))
    }

    override suspend fun generateVideo(
        apiKey: String,
        prompt: String,
        referenceImageBase64: String?,
        referenceImageMime: String?,
        onStatus: (String) -> Unit
    ): Result<GeneratedVideoResult> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanPrompt = prompt.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key missing hai. Voice engine me save karo."))
        }
        if (cleanPrompt.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Video prompt khaali hai."))
        }

        val discovered = discoverMediaModels(cleanKey)
        val candidates = buildVideoCandidateModels(discovered.videoModels)
        val errors = mutableListOf<Pair<String, String>>()
        var lastError = "Veo video model aapki API key par available nahi hai."

        for ((idx, modelId) in candidates.withIndex()) {
            if (idx > 0) {
                onStatus("Video model '$modelId' try ho raha hai...")
            } else {
                onStatus("Video request bheji ($modelId)...")
            }

            val startRes = startVeoLongRunning(
                cleanKey = cleanKey,
                modelId = modelId,
                prompt = cleanPrompt,
                referenceBase64 = referenceImageBase64,
                referenceMime = referenceImageMime
            )
            if (startRes.isFailure) {
                val msg = startRes.exceptionOrNull()?.message.orEmpty().ifBlank { lastError }
                lastError = msg
                errors.add(modelId to msg)
                VoiceDiagnosticsLog.warn("GeminiMedia", "Video model '$modelId' failed: $msg")
                if (msg.contains("API key galat", ignoreCase = true) ||
                    msg.contains("Internet connection", ignoreCase = true)
                ) {
                    return@withContext Result.failure(IllegalStateException(lastError))
                }
                continue
            }

            val opName = startRes.getOrThrow().trimStart('/')
            val startedMs = System.currentTimeMillis()
            var pollCount = 0
            while (pollCount < MAX_VIDEO_POLLS) {
                pollCount++
                val elapsedSec = ((System.currentTimeMillis() - startedMs) / 1000L).coerceAtLeast(1L)
                onStatus("Veo video bana raha hai ($modelId · ${elapsedSec}s)...")
                delay(VIDEO_POLL_INTERVAL_MS)

                val pollReq = Request.Builder()
                    .url("${GeminiClient.HOST}/${GeminiClient.API_V1_BETA}/$opName")
                    .addHeader("x-goog-api-key", cleanKey)
                    .get()
                    .build()

                val pollRes = runCatching {
                    okHttpClient.newCall(pollReq).execute().use { resp ->
                        resp.code to resp.body?.string().orEmpty()
                    }
                }.getOrElse { err ->
                    lastError = err.message ?: "Video status check fail hua."
                    continue
                }

                val (code, body) = pollRes
                if (code !in 200..299) {
                    lastError = parseHttpError(code, body)
                    if (code in setOf(401, 403, 404)) break
                    continue
                }

                when (val outcome = parseVideoOperationPoll(body)) {
                    is VideoPollOutcome.Pending -> continue
                    is VideoPollOutcome.Failed -> {
                        return@withContext Result.failure(IllegalStateException(outcome.message))
                    }
                    is VideoPollOutcome.CompletedBytes -> {
                        val rawBytes = Base64.decode(outcome.base64, Base64.DEFAULT)
                        VoiceDiagnosticsLog.info("GeminiMedia", "Video generated inline via $modelId (${rawBytes.size} bytes)")
                        return@withContext Result.success(
                            GeneratedVideoResult(
                                bytes = rawBytes,
                                mimeType = outcome.mimeType,
                                modelUsed = modelId
                            )
                        )
                    }
                    is VideoPollOutcome.CompletedUri -> {
                        onStatus("Video download ho raha hai ($modelId)...")
                        val dlRes = downloadGoogleApisMedia(cleanKey, outcome.uri, outcome.mimeType)
                        if (dlRes.isSuccess) {
                            val rawBytes = dlRes.getOrThrow()
                            VoiceDiagnosticsLog.info("GeminiMedia", "Video downloaded via $modelId (${rawBytes.size} bytes)")
                            return@withContext Result.success(
                                GeneratedVideoResult(
                                    bytes = rawBytes,
                                    mimeType = outcome.mimeType,
                                    modelUsed = modelId
                                )
                            )
                        }
                        return@withContext Result.failure(
                            dlRes.exceptionOrNull() ?: IllegalStateException("Video download fail hua.")
                        )
                    }
                }
            }
            return@withContext Result.failure(
                IllegalStateException("Video generation time out ho gaya ($modelId). Dobara try karo.")
            )
        }

        Result.failure(IllegalStateException(summarizeMediaErrors("Video", errors)))
    }

    private fun callGeminiImageGenerate(
        cleanKey: String,
        modelId: String,
        prompt: String,
        referenceBase64: String?,
        referenceMime: String?
    ): Result<GeneratedImageResult> = runCatching {
        val parts = JSONArray()
        if (!referenceBase64.isNullOrBlank()) {
            parts.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", referenceMime?.ifBlank { "image/jpeg" } ?: "image/jpeg")
                        .put("data", referenceBase64)
                )
            )
        }
        parts.put(JSONObject().put("text", prompt))

        val payload = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            put(
                "generationConfig",
                JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
            )
        }
        val req = Request.Builder()
            .url("${GeminiClient.HOST}/${GeminiClient.API_V1_BETA}/models/$modelId:generateContent")
            .addHeader("x-goog-api-key", cleanKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code !in 200..299) {
                error(parseHttpError(resp.code, body))
            }
            val parsed = parseGeneratedImageResponse(body)
                ?: error("Model '$modelId' ne image return nahi ki. Doosra prompt try karo.")
            GeneratedImageResult(
                bytes = Base64.decode(parsed.base64, Base64.DEFAULT),
                mimeType = parsed.mimeType,
                caption = parsed.caption,
                modelUsed = modelId
            )
        }
    }

    private fun callImagenPredict(
        cleanKey: String,
        modelId: String,
        prompt: String
    ): Result<GeneratedImageResult> = runCatching {
        val payload = JSONObject().apply {
            put("instances", JSONArray().put(JSONObject().put("prompt", prompt)))
            put("parameters", JSONObject().put("sampleCount", 1))
        }
        val req = Request.Builder()
            .url("${GeminiClient.HOST}/${GeminiClient.API_V1_BETA}/models/$modelId:predict")
            .addHeader("x-goog-api-key", cleanKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code !in 200..299) {
                error(parseHttpError(resp.code, body))
            }
            val parsed = parseImagenPredictResponse(body)
                ?: error("Imagen '$modelId' ne image return nahi ki.")
            GeneratedImageResult(
                bytes = Base64.decode(parsed.base64, Base64.DEFAULT),
                mimeType = parsed.mimeType,
                caption = "",
                modelUsed = modelId
            )
        }
    }

    private fun startVeoLongRunning(
        cleanKey: String,
        modelId: String,
        prompt: String,
        referenceBase64: String?,
        referenceMime: String?
    ): Result<String> = runCatching {
        val instance = JSONObject().apply {
            put("prompt", prompt)
            if (!referenceBase64.isNullOrBlank()) {
                put(
                    "image",
                    JSONObject()
                        .put("bytesBase64Encoded", referenceBase64)
                        .put("mimeType", referenceMime?.ifBlank { "image/jpeg" } ?: "image/jpeg")
                )
            }
        }
        val payload = JSONObject().apply {
            put("instances", JSONArray().put(instance))
            put(
                "parameters",
                JSONObject()
                    .put("sampleCount", 1)
                    .put("aspectRatio", "16:9")
            )
        }
        val req = Request.Builder()
            .url("${GeminiClient.HOST}/${GeminiClient.API_V1_BETA}/models/$modelId:predictLongRunning")
            .addHeader("x-goog-api-key", cleanKey)
            .post(payload.toString().toRequestBody(JSON_MEDIA))
            .build()

        okHttpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code !in 200..299) {
                error(parseHttpError(resp.code, body))
            }
            parseVideoOperationName(body)
                ?: error("Veo operation ID nahi mila ($modelId).")
        }
    }

    private fun downloadGoogleApisMedia(
        cleanKey: String,
        uri: String,
        mimeType: String
    ): Result<ByteArray> = runCatching {
        require(isSafeGoogleApisUri(uri)) { "Unsafe video download URL rejected." }
        val req = Request.Builder()
            .url(uri)
            .addHeader("x-goog-api-key", cleanKey)
            .get()
            .build()
        okHttpClient.newCall(req).execute().use { resp ->
            if (resp.code !in 200..299) {
                error("Video download HTTP ${resp.code}")
            }
            resp.body?.bytes() ?: error("Downloaded video khaali hai ($mimeType).")
        }
    }

    private fun discoverMediaModels(cleanKey: String): DiscoveredMediaModels {
        val now = System.currentTimeMillis()
        cachedDiscovery?.let { cached ->
            if (now - cached.fetchedAtMs < DISCOVERY_CACHE_MS) return cached
        }
        val imageIds = mutableListOf<String>()
        val videoIds = mutableListOf<String>()
        var pageToken: String? = null
        runCatching {
            repeat(3) {
                val base = "${GeminiClient.HOST}/${GeminiClient.API_V1_BETA}/models?pageSize=1000"
                val url = if (!pageToken.isNullOrBlank()) {
                    "$base&pageToken=${URLEncoder.encode(pageToken, "UTF-8")}"
                } else base
                val req = Request.Builder()
                    .url(url)
                    .addHeader("x-goog-api-key", cleanKey)
                    .get()
                    .build()
                okHttpClient.newCall(req).execute().use { resp ->
                    if (resp.code !in 200..299) return@repeat
                    val page = parseMediaModelsPage(resp.body?.string().orEmpty())
                    imageIds.addAll(page.imageModels)
                    videoIds.addAll(page.videoModels)
                    pageToken = page.nextPageToken
                    if (pageToken == null) return@repeat
                }
            }
        }
        val result = DiscoveredMediaModels(
            imageModels = imageIds.distinctBy { it.lowercase() },
            videoModels = videoIds.distinctBy { it.lowercase() },
            fetchedAtMs = now
        )
        if (result.imageModels.isNotEmpty() || result.videoModels.isNotEmpty()) {
            cachedDiscovery = result
        }
        return result
    }

    private fun parseHttpError(code: Int, body: String): String {
        val apiMsg = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("")
        return when (code) {
            401, 403 -> "API key galat ya permission denied ($code)."
            404 -> apiMsg.ifBlank { "Model available nahi hai (404)." }
            429 -> apiMsg.ifBlank { "Rate limit / quota hit (429). Billing ya quota check karo." }
            else -> apiMsg.ifBlank { "HTTP error $code" }
        }
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private const val DISCOVERY_CACHE_MS = 10 * 60_000L
        private const val VIDEO_POLL_INTERVAL_MS = 5_000L
        private const val MAX_VIDEO_POLLS = 36 // up to ~3 min

        @Volatile
        private var cachedDiscovery: DiscoveredMediaModels? = null

        private data class DiscoveredMediaModels(
            val imageModels: List<String>,
            val videoModels: List<String>,
            val fetchedAtMs: Long
        )

        internal data class ParsedImageData(
            val base64: String,
            val mimeType: String,
            val caption: String
        )

        internal sealed interface VideoPollOutcome {
            data object Pending : VideoPollOutcome
            data class CompletedUri(val uri: String, val mimeType: String) : VideoPollOutcome
            data class CompletedBytes(val base64: String, val mimeType: String) : VideoPollOutcome
            data class Failed(val message: String) : VideoPollOutcome
        }

        internal data class ParsedMediaModelsPage(
            val imageModels: List<String>,
            val videoModels: List<String>,
            val nextPageToken: String?
        )

        fun clearDiscoveryCache() {
            cachedDiscovery = null
        }

        val RETIRED_MEDIA_MODELS: Set<String> = setOf(
            "imagen-3.0-generate-002",
            "imagen-3.0-generate-001",
            "veo-2.0-generate-001",
            "gemini-2.0-flash-exp-image-generation"
        )

        val FALLBACK_IMAGE_MODELS: List<String> = listOf(
            "gemini-2.5-flash-image",
            "gemini-2.0-flash-preview-image-generation",
            "gemini-3.1-flash-image-preview",
            "gemini-2.5-flash-image-preview",
            "imagen-4.0-fast-generate-001",
            "imagen-4.0-generate-001"
        )

        val FALLBACK_VIDEO_MODELS: List<String> = listOf(
            "veo-3.1-generate-001",
            "veo-3.1-fast-generate-001",
            "veo-3.0-generate-001",
            "veo-3.0-fast-generate-001"
        )

        /**
         * Strictly checks `supportedGenerationMethods` so we never send `:predict` to a
         * `generateContent`-only model or `:predictLongRunning` to an unsupported model.
         */
        internal fun parseMediaModelsPage(body: String): ParsedMediaModelsPage {
            val root = runCatching { JSONObject(body) }.getOrNull()
                ?: return ParsedMediaModelsPage(emptyList(), emptyList(), null)
            val arr = root.optJSONArray("models") ?: JSONArray()
            val imageIds = mutableListOf<String>()
            val videoIds = mutableListOf<String>()

            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val id = m.optString("name", "").removePrefix("models/").trim()
                val lower = id.lowercase()
                if (id.isBlank() ||
                    lower in RETIRED_MEDIA_MODELS ||
                    lower.contains("tts") ||
                    lower.contains("embedding") ||
                    lower.contains("live")
                ) {
                    continue
                }

                val methodsArr = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                val methods = buildSet {
                    for (j in 0 until methodsArr.length()) {
                        add(methodsArr.optString(j).lowercase())
                    }
                }
                val supportsGenerate = "generatecontent" in methods
                val supportsPredict = "predict" in methods
                val supportsLongRunning = "predictlongrunning" in methods

                val isNativeImage = (lower.contains("image") || lower.contains("nano-banana")) &&
                    !lower.contains("vision") &&
                    !lower.startsWith("imagen-")
                val isImagen = lower.startsWith("imagen-")
                val isVeo = lower.startsWith("veo-") ||
                    (lower.contains("video") && lower.contains("generate")) ||
                    (lower.contains("omni") && lower.contains("video"))

                if ((isNativeImage && supportsGenerate) || (isImagen && supportsPredict)) {
                    imageIds.add(id)
                }
                if (isVeo && supportsLongRunning) {
                    videoIds.add(id)
                }
            }
            val nextToken = root.optString("nextPageToken", "").trim().takeIf { it.isNotEmpty() }
            return ParsedMediaModelsPage(
                imageModels = imageIds.distinctBy { it.lowercase() },
                videoModels = videoIds.distinctBy { it.lowercase() },
                nextPageToken = nextToken
            )
        }

        internal fun summarizeMediaErrors(kind: String, errors: List<Pair<String, String>>): String {
            if (errors.isEmpty()) {
                return "$kind model aapki API key par available nahi hai. Billing check karo ya baad me Local model connect karo."
            }
            // Prioritize quota/billing/permission errors ahead of 404 model-not-found fallbacks
            val prioritized = errors.sortedBy { (_, msg) ->
                val l = msg.lowercase()
                when {
                    l.contains("429") || l.contains("quota") || l.contains("rate limit") || l.contains("billing") -> 0
                    l.contains("403") || l.contains("permission") || l.contains("api key") -> 1
                    l.contains("404") || l.contains("not found") -> 3
                    else -> 2
                }
            }
            val allNotFound = prioritized.all { (_, msg) ->
                val l = msg.lowercase()
                l.contains("404") || l.contains("not found")
            }
            val topMsg = prioritized.first().let { (model, msg) -> "$model: ${msg.take(140)}" }
            return if (allNotFound) {
                "$kind ke liye koi active cloud model is API key par nahi mila (${errors.size} tried — $topMsg). Paid Gemini billing check karo ya baad me Local $kind model use karo."
            } else {
                "$kind generate nahi ho paya — $topMsg"
            }
        }

        internal fun buildImageCandidateModels(
            discovered: List<String>,
            hasReferenceImage: Boolean
        ): List<String> {
            val combined = (discovered.sortedBy { imagePriority(it) } + FALLBACK_IMAGE_MODELS)
                .map { it.trim().removePrefix("models/") }
                .filter { it.isNotBlank() && it.lowercase() !in RETIRED_MEDIA_MODELS }
                .distinctBy { it.lowercase() }
            return if (hasReferenceImage) {
                // Prioritize multimodal Gemini image models for photo editing
                combined.sortedBy { if (it.lowercase().startsWith("imagen-")) 1 else 0 }
            } else {
                combined
            }
        }

        internal fun buildVideoCandidateModels(discovered: List<String>): List<String> =
            (discovered.sortedBy { videoPriority(it) } + FALLBACK_VIDEO_MODELS)
                .map { it.trim().removePrefix("models/") }
                .filter { it.isNotBlank() && it.lowercase() !in RETIRED_MEDIA_MODELS }
                .distinctBy { it.lowercase() }

        private fun imagePriority(id: String): Int {
            val l = id.lowercase()
            return when {
                l.contains("2.5") && l.contains("flash-image") && !l.contains("preview") -> 0
                l.contains("2.5") && l.contains("image") -> 1
                l.contains("2.0") && l.contains("image") -> 2
                l.contains("3.1") && l.contains("image") -> 3
                l.contains("nano-banana") && !l.contains("pro") -> 4
                l.contains("nano-banana") -> 5
                l.startsWith("gemini-") && l.contains("image") -> 6
                l.startsWith("imagen-4") -> 7
                else -> 8
            }
        }

        private fun videoPriority(id: String): Int {
            val l = id.lowercase()
            return when {
                l.startsWith("veo-3.1") && !l.contains("preview") && !l.contains("fast") -> 0
                l.startsWith("veo-3.1") -> 1
                l.startsWith("veo-3.0") -> 2
                l.startsWith("veo-3") -> 3
                l.contains("omni") && l.contains("video") -> 4
                else -> 5
            }
        }

        internal fun parseGeneratedImageResponse(body: String): ParsedImageData? {
            val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
            val candidates = root.optJSONArray("candidates") ?: return null
            if (candidates.length() == 0) return null
            val parts = candidates.getJSONObject(0)
                .optJSONObject("content")
                ?.optJSONArray("parts") ?: return null

            var b64: String? = null
            var mime = "image/png"
            val caption = StringBuilder()

            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (p.optBoolean("thought", false)) continue
                val inline = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data")
                if (inline != null && b64 == null) {
                    val data = inline.optString("data", "")
                    if (data.isNotBlank()) {
                        b64 = data
                        mime = inline.optString("mimeType", "").ifBlank {
                            inline.optString("mime_type", "image/png")
                        }
                    }
                }
                val text = p.optString("text", "")
                if (text.isNotBlank()) {
                    if (caption.isNotEmpty()) caption.append('\n')
                    caption.append(text.trim())
                }
            }
            return b64?.let { ParsedImageData(it, mime, caption.toString()) }
        }

        internal fun parseImagenPredictResponse(body: String): ParsedImageData? {
            val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
            val predictions = root.optJSONArray("predictions") ?: return null
            if (predictions.length() == 0) return null
            val first = predictions.optJSONObject(0) ?: return null
            val data = first.optString("bytesBase64Encoded", "")
            if (data.isBlank()) return null
            val mime = first.optString("mimeType", "image/png").ifBlank { "image/png" }
            return ParsedImageData(data, mime, "")
        }

        internal fun parseVideoOperationName(body: String): String? {
            val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
            return root.optString("name", "").trim().takeIf { it.isNotEmpty() }
        }

        internal fun parseVideoOperationPoll(body: String): VideoPollOutcome {
            val root = runCatching { JSONObject(body) }.getOrNull()
                ?: return VideoPollOutcome.Pending
            if (!root.optBoolean("done", false)) return VideoPollOutcome.Pending

            val errObj = root.optJSONObject("error")
            if (errObj != null) {
                val msg = errObj.optString("message", "Video generation fail hui.")
                return VideoPollOutcome.Failed(msg)
            }

            val resp = root.optJSONObject("response")
                ?: return VideoPollOutcome.Failed("Video response khaali aaya.")

            val samples = resp.optJSONObject("generateVideoResponse")
                ?.optJSONArray("generatedSamples")
                ?: resp.optJSONArray("generatedVideos")

            if (samples != null && samples.length() > 0) {
                val videoObj = samples.optJSONObject(0)?.optJSONObject("video")
                if (videoObj != null) {
                    val uri = videoObj.optString("uri", "").trim()
                    val mime = videoObj.optString("mimeType", "video/mp4").ifBlank { "video/mp4" }
                    if (uri.isNotEmpty()) {
                        return VideoPollOutcome.CompletedUri(uri, mime)
                    }
                    val b64 = videoObj.optString("bytesBase64Encoded", "").trim()
                    if (b64.isNotEmpty()) {
                        return VideoPollOutcome.CompletedBytes(b64, mime)
                    }
                }
            }

            val predictions = resp.optJSONArray("predictions")
            if (predictions != null && predictions.length() > 0) {
                val first = predictions.optJSONObject(0)
                val b64 = first?.optString("bytesBase64Encoded", "").orEmpty().trim()
                if (b64.isNotEmpty()) {
                    val mime = first?.optString("mimeType", "video/mp4").orEmpty().ifBlank { "video/mp4" }
                    return VideoPollOutcome.CompletedBytes(b64, mime)
                }
            }

            return VideoPollOutcome.Failed("Video generated nahi hua (safety filter ya empty output).")
        }

        internal fun isSafeGoogleApisUri(rawUri: String): Boolean {
            return runCatching {
                val parsed = URI(rawUri.trim())
                val scheme = parsed.scheme?.lowercase()
                val host = parsed.host?.lowercase().orEmpty()
                scheme == "https" && (host == "googleapis.com" || host.endsWith(".googleapis.com"))
            }.getOrDefault(false)
        }

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectionPool(ConnectionPool(4, 5, TimeUnit.MINUTES))
            .retryOnConnectionFailure(true)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
