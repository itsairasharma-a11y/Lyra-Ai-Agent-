package com.lyra.ai.core.llm

import com.lyra.ai.core.voice.VoiceDiagnosticsLog

enum class MediaIntent {
    NONE,
    IMAGE,
    VIDEO
}

/**
 * Pluggable contract for both cloud (Gemini/Imagen) and future local on-device / LAN image models
 * (e.g., Stable Diffusion, FLUX quantized, or Termux/local server endpoint).
 */
interface ImageGenerationProvider {
    val id: String
    val displayLabel: String
    val isAvailable: Boolean

    suspend fun generateImage(
        apiKey: String,
        prompt: String,
        referenceImageBase64: String? = null,
        referenceImageMime: String? = null,
        onStatus: (String) -> Unit = {}
    ): Result<GeneratedImageResult>
}

/**
 * Pluggable contract for cloud (Gemini Veo) and future local video generation backends.
 */
interface VideoGenerationProvider {
    val id: String
    val displayLabel: String
    val isAvailable: Boolean

    suspend fun generateVideo(
        apiKey: String,
        prompt: String,
        referenceImageBase64: String? = null,
        referenceImageMime: String? = null,
        onStatus: (String) -> Unit = {}
    ): Result<GeneratedVideoResult>
}

/**
 * Unified media router used directly by Chat mode so users never have to switch between
 * separate Chat/Image/Video tabs. Future local image/video models can be plugged in via
 * [registerLocalImageProvider] / [registerLocalVideoProvider] with zero UI changes.
 */
class MediaGenerationRouter(
    private val cloudImageProvider: ImageGenerationProvider,
    private val cloudVideoProvider: VideoGenerationProvider
) {
    @Volatile
    private var localImageProvider: ImageGenerationProvider? = null

    @Volatile
    private var localVideoProvider: VideoGenerationProvider? = null

    fun registerLocalImageProvider(provider: ImageGenerationProvider?) {
        localImageProvider = provider
    }

    fun registerLocalVideoProvider(provider: VideoGenerationProvider?) {
        localVideoProvider = provider
    }

    fun hasLocalImageProvider(): Boolean = localImageProvider?.isAvailable == true

    fun activeImageProviderLabel(): String {
        val local = localImageProvider
        return if (local != null && local.isAvailable) local.displayLabel else cloudImageProvider.displayLabel
    }

    fun activeVideoProviderLabel(): String {
        val local = localVideoProvider
        return if (local != null && local.isAvailable) local.displayLabel else cloudVideoProvider.displayLabel
    }

    suspend fun generateImage(
        apiKey: String,
        prompt: String,
        referenceImageBase64: String? = null,
        referenceImageMime: String? = null,
        onStatus: (String) -> Unit = {}
    ): Result<GeneratedImageResult> {
        val local = localImageProvider
        if (local != null && local.isAvailable) {
            onStatus("${local.displayLabel} se image ban rahi hai...")
            val localRes = local.generateImage(
                apiKey = apiKey,
                prompt = prompt,
                referenceImageBase64 = referenceImageBase64,
                referenceImageMime = referenceImageMime,
                onStatus = onStatus
            )
            if (localRes.isSuccess) return localRes
            val localErr = localRes.exceptionOrNull()?.message.orEmpty()
            VoiceDiagnosticsLog.warn("MediaRouter", "Local image provider '${local.id}' failed: $localErr")
            if (apiKey.isBlank()) {
                return localRes
            }
            onStatus("${local.displayLabel} fail hua — cloud image try ho raha hai...")
        }
        return cloudImageProvider.generateImage(
            apiKey = apiKey,
            prompt = prompt,
            referenceImageBase64 = referenceImageBase64,
            referenceImageMime = referenceImageMime,
            onStatus = onStatus
        )
    }

    suspend fun generateVideo(
        apiKey: String,
        prompt: String,
        referenceImageBase64: String? = null,
        referenceImageMime: String? = null,
        onStatus: (String) -> Unit = {}
    ): Result<GeneratedVideoResult> {
        val local = localVideoProvider
        if (local != null && local.isAvailable) {
            onStatus("${local.displayLabel} se video ban raha hai...")
            val localRes = local.generateVideo(
                apiKey = apiKey,
                prompt = prompt,
                referenceImageBase64 = referenceImageBase64,
                referenceImageMime = referenceImageMime,
                onStatus = onStatus
            )
            if (localRes.isSuccess) return localRes
            val localErr = localRes.exceptionOrNull()?.message.orEmpty()
            VoiceDiagnosticsLog.warn("MediaRouter", "Local video provider '${local.id}' failed: $localErr")
            if (apiKey.isBlank()) {
                return localRes
            }
            onStatus("${local.displayLabel} fail hua — cloud video try ho raha hai...")
        }
        return cloudVideoProvider.generateVideo(
            apiKey = apiKey,
            prompt = prompt,
            referenceImageBase64 = referenceImageBase64,
            referenceImageMime = referenceImageMime,
            onStatus = onStatus
        )
    }
}

/**
 * Pure-JVM Hinglish + English intent detector so Chat mode automatically handles
 * image and video creation/editing without forcing separate mode tabs.
 */
object ChatMediaIntentDetector {

    private val softwareBuildRegex = Regex(
        """\b(app|apk|website|web\s*app|webapp|android\s*app|ios\s*app|software|script|code|python|kotlin|html|css|react|generator\s+app|editor\s+app|player\s+app|tool\s+app|api|project|ui\s+code|component)\b"""
    )

    private val codingVerbWithProductRegex = Regex(
        """\b(logo\s+generator|image\s+generator|photo\s+editor|video\s+editor|video\s+player|image\s+viewer|wallpaper\s+app|reel\s+maker)\b"""
    )

    private val informationalPrefixRegex = Regex(
        """^(what|why|how|who|where|when|which|explain|define|tell me about|difference between|kya|kaise|kyu|kyun|kaun|batao|samjhao|list)\b"""
    )

    private val informationalPhrasesRegex = Regex(
        """\b(kaise banate|kaise banaye|kaise banau|how to make|how to create|how to generate|how to edit|best apps|apps batao|prompt ideas|give me prompts|prompt likh do|write a prompt|tips for|tutorial|matlab kya)\b"""
    )

    private val videoNounRegex = Regex(
        """\b(video|videos|clip|clips|reel|reels|short\s+video|animation|animated\s+video|motion\s+video|movie\s+clip)\b"""
    )

    private val imageNounRegex = Regex(
        """\b(image|images|photo|photos|picture|pictures|pic|pics|img|logo|poster|banner|thumbnail|wallpaper|avatar|icon|drawing|sketch|illustration|portrait|art|artwork|sticker|meme|tasveer|tasvir|chitra|फोटो|इमेज|तस्वीर|लोगो)\b"""
    )

    private val createVerbRegex = Regex(
        """\b(banao|banado|bana\s+do|bana\s+de|banade|banani|banwana|banwao|bna|bnado|bna\s+do|generate|genrate|create|make|draw|design|render|paint|sketch|produce|dikhao|बनाओ|बना\s+दो|बना\s+दे|ड्रा)\b"""
    )

    private val animateVerbRegex = Regex(
        """\b(animate|motion\s+me\s+badlo|video\s+me\s+badlo|video\s+bana|is\s+photo\s+ka\s+video|turn\s+(this\s+)?(photo|image|pic)\s+into\s+(a\s+)?video|image\s*to\s*video|img2vid)\b"""
    )

    private val editImageRegex = Regex(
        """\b(edit\s+(this\s+)?(photo|image|pic)|remove\s+background|background\s+(hatao|change\s+karo|badlo)|cartoon\s+me\s+badlo|anime\s+style|convert\s+(this\s+)?(photo|image|pic)|restyle|colorize|enhance\s+(this\s+)?(photo|image|pic)|is\s+(photo|image|pic)\s+ko)\b"""
    )

    private val externalAiTargetRegex = Regex(
        """\b(chatgpt|chat\s*gpt|gemini\s+app|flow\s+ai)\s+(pe|par|me|mein|se|ko|prompt|app|in|on)\b|\b(in|on|via|using|with|from|use|ask|open|bhejo|pu[cs]ho)\s+(chatgpt|chat\s*gpt|gemini\s+app|flow\s+ai)\b"""
    )

    fun detect(text: String, hasImageAttachment: Boolean = false): MediaIntent {
        val raw = text.trim()
        if (raw.length < 4) return MediaIntent.NONE
        val lower = raw.lowercase()

        // Skip external AI app routing (e.g. "tum chatgpt me LYRA AI ka logo image banao")
        if (externalAiTargetRegex.containsMatchIn(lower)) return MediaIntent.NONE

        // Skip questions or requests asking for instructions / prompts rather than media output
        if (informationalPhrasesRegex.containsMatchIn(lower)) return MediaIntent.NONE
        if (raw.endsWith("?")) {
            val politeCommand = Regex("""\b(can you|could you|please|zara)\s+(make|create|generate|draw|banao)\b""")
            if (!politeCommand.containsMatchIn(lower)) return MediaIntent.NONE
        }
        if (informationalPrefixRegex.containsMatchIn(lower) && !createVerbRegex.containsMatchIn(lower)) {
            return MediaIntent.NONE
        }

        // Never hijack explicit software/app/website build requests (e.g. "photo editor app banao", "logo generator website")
        if (codingVerbWithProductRegex.containsMatchIn(lower)) return MediaIntent.NONE
        if (softwareBuildRegex.containsMatchIn(lower)) {
            // Allow "app ka logo ki photo banao" AND "photo banao logo lyra ai app ka" — those request a visual asset!
            val assetForApp = Regex(
                """\b(app|website|channel|game|brand|company)\s+(ka|ki|ke|'s|for|ke\s+liye)?\s*([a-z0-9_-]+\s+){0,2}(logo|icon|banner|poster|thumbnail|photo|image|wallpaper|video|intro\s+video|promo\s+video)\b"""
            )
            val assetBeforeApp = Regex(
                """\b(logo|icon|banner|poster|thumbnail|photo|image|wallpaper|intro\s+video|promo\s+video|video)\s+([a-z0-9_-]+\s+){0,4}(app|website|channel|game|brand|company)\s+(ka|ki|ke|ke\s+liye)\b"""
            )
            val assetForEnglish = Regex(
                """\b(logo|icon|banner|poster|thumbnail|photo|image|wallpaper|video)\s+for\s+(my\s+|the\s+|our\s+|an?\s+)?([a-z0-9_-]+\s+){0,2}(app|website|channel|game|brand|company)\b"""
            )
            val isExplicitAppBuild = Regex("""\b(app|apk|website|web\s*app|script|code|software)\s+(banao|banado|bana\s+do|build|create|make)\b""")
            if (isExplicitAppBuild.containsMatchIn(lower) ||
                (!assetForApp.containsMatchIn(lower) &&
                    !assetBeforeApp.containsMatchIn(lower) &&
                    !assetForEnglish.containsMatchIn(lower))
            ) {
                return MediaIntent.NONE
            }
        }

        // Explicit video requests (or animating an attached image)
        if (animateVerbRegex.containsMatchIn(lower)) return MediaIntent.VIDEO
        if (videoNounRegex.containsMatchIn(lower) && createVerbRegex.containsMatchIn(lower)) {
            return MediaIntent.VIDEO
        }

        // Explicit image editing when user attaches an image or refers to "this photo"
        if (hasImageAttachment && editImageRegex.containsMatchIn(lower)) return MediaIntent.IMAGE
        if (editImageRegex.containsMatchIn(lower) && imageNounRegex.containsMatchIn(lower)) {
            return MediaIntent.IMAGE
        }

        // Explicit image generation requests (e.g., "ek photo banao app ka logo ki", "create a futuristic cat image", "draw a sunset")
        if (imageNounRegex.containsMatchIn(lower) && createVerbRegex.containsMatchIn(lower)) {
            return MediaIntent.IMAGE
        }

        val directDraw = Regex("""^(draw|paint|sketch|illustrate|generate\s+an?\s+image|create\s+an?\s+image|make\s+an?\s+image|generate\s+a?\s+video|create\s+a?\s+video|make\s+a?\s+video)\b""")
        if (directDraw.containsMatchIn(lower)) {
            return if (lower.contains("video")) MediaIntent.VIDEO else MediaIntent.IMAGE
        }

        return MediaIntent.NONE
    }
}
