package com.lyra.ai.core.customproviders.model

import org.json.JSONArray
import org.json.JSONObject

enum class StudioScreen(val label: String, val shortLabel: String) {
    DASHBOARD("Dashboard", "Home"),
    PROVIDERS("Provider Explorer", "Providers"),
    BUILDER("Provider Builder", "Builder"),
    ADAPTERS("Protocol Adapters", "Adapters"),
    MODELS("Model Explorer", "Models"),
    PLAYGROUND("API Playground", "Playground"),
    CONSOLE("Live API Console", "Console"),
    ANALYTICS("Usage & Analytics", "Analytics"),
    SETTINGS("Studio Settings", "Settings")
}

enum class ProtocolType(
    val label: String,
    val badge: String,
    val defaultChatPath: String,
    val defaultModelsPath: String,
    val defaultStreamingPath: String,
    val defaultHttpMethod: String,
    val isStandardProtocol: Boolean,
    val supportsSystemPrompt: Boolean,
    val supportsTemperature: Boolean,
    val supportsTopP: Boolean,
    val supportsMaxTokens: Boolean,
    val supportsStopSequences: Boolean,
    val supportsToolsConfig: Boolean,
    val supportsStructuredOutput: Boolean,
    val supportsSseStreaming: Boolean
) {
    OPENAI_CHAT_COMPLETIONS(
        label = "OpenAI Chat Completions",
        badge = "OAI-Chat",
        defaultChatPath = "/chat/completions",
        defaultModelsPath = "/models",
        defaultStreamingPath = "/chat/completions",
        defaultHttpMethod = "POST",
        isStandardProtocol = true,
        supportsSystemPrompt = true,
        supportsTemperature = true,
        supportsTopP = true,
        supportsMaxTokens = true,
        supportsStopSequences = true,
        supportsToolsConfig = true,
        supportsStructuredOutput = true,
        supportsSseStreaming = true
    ),
    OPENAI_RESPONSES(
        label = "OpenAI Responses API",
        badge = "OAI-Resp",
        defaultChatPath = "/responses",
        defaultModelsPath = "/models",
        defaultStreamingPath = "/responses",
        defaultHttpMethod = "POST",
        isStandardProtocol = true,
        supportsSystemPrompt = true,
        supportsTemperature = true,
        supportsTopP = true,
        supportsMaxTokens = true,
        supportsStopSequences = false,
        supportsToolsConfig = true,
        supportsStructuredOutput = true,
        supportsSseStreaming = true
    ),
    ANTHROPIC_MESSAGES(
        label = "Anthropic Messages API",
        badge = "Anthropic",
        defaultChatPath = "/messages",
        defaultModelsPath = "/models",
        defaultStreamingPath = "/messages",
        defaultHttpMethod = "POST",
        isStandardProtocol = true,
        supportsSystemPrompt = true,
        supportsTemperature = true,
        supportsTopP = true,
        supportsMaxTokens = true,
        supportsStopSequences = true,
        supportsToolsConfig = true,
        supportsStructuredOutput = false,
        supportsSseStreaming = true
    ),
    GEMINI_NATIVE(
        label = "Gemini Native REST API",
        badge = "Gemini-Native",
        defaultChatPath = "/models/{{model}}:generateContent",
        defaultModelsPath = "/models",
        defaultStreamingPath = "/models/{{model}}:streamGenerateContent?alt=sse",
        defaultHttpMethod = "POST",
        isStandardProtocol = true,
        supportsSystemPrompt = true,
        supportsTemperature = true,
        supportsTopP = true,
        supportsMaxTokens = true,
        supportsStopSequences = true,
        supportsToolsConfig = true,
        supportsStructuredOutput = true,
        supportsSseStreaming = true
    ),
    CUSTOM_REST_HTTP(
        label = "Custom REST / Proprietary HTTP",
        badge = "Custom-HTTP",
        defaultChatPath = "/generate",
        defaultModelsPath = "",
        defaultStreamingPath = "",
        defaultHttpMethod = "POST",
        isStandardProtocol = false,
        supportsSystemPrompt = true,
        supportsTemperature = true,
        supportsTopP = true,
        supportsMaxTokens = true,
        supportsStopSequences = true,
        supportsToolsConfig = false,
        supportsStructuredOutput = false,
        supportsSseStreaming = true
    )
}

enum class AuthType(val label: String, val defaultHeaderName: String, val defaultPrefix: String) {
    BEARER_TOKEN("Bearer Token (Authorization)", "Authorization", "Bearer "),
    API_KEY_HEADER("API-Key Header", "x-api-key", ""),
    QUERY_PARAM("Query Parameter", "", ""),
    BASIC_AUTH("Basic Auth Header", "Authorization", "Basic "),
    CUSTOM_HEADER_TEMPLATE("Custom Header Scheme", "X-Custom-Auth", ""),
    NONE("No Authentication", "", "")
}

enum class ProviderHealthStatus(val label: String) {
    CONNECTED("Connected"),
    UNTESTED("Untested"),
    ERROR("Error"),
    DISABLED("Disabled"),
    NEEDS_TRUST_CONFIRM("Unconfirmed Endpoint")
}

enum class CapabilitySource(val label: String) {
    API_DISCOVERED("API Metadata"),
    TESTED("Live Tested"),
    DOCUMENTED_MANUAL("Manual Spec"),
    UNVERIFIED("Unknown")
}

data class CustomProviderConfig(
    val id: String,
    val name: String,
    val websiteUrl: String = "",
    val baseUrl: String,
    val authType: AuthType = AuthType.BEARER_TOKEN,
    val authHeaderName: String = AuthType.BEARER_TOKEN.defaultHeaderName,
    val authHeaderPrefix: String = AuthType.BEARER_TOKEN.defaultPrefix,
    val authQueryParamName: String = "key",
    val secretRefKey: String = "vault:cps_$id",
    val protocol: ProtocolType = ProtocolType.OPENAI_CHAT_COMPLETIONS,
    val customHeadersJson: String = "{}",
    val queryParamsJson: String = "{}",
    val chatEndpoint: String = protocol.defaultChatPath,
    val modelsEndpoint: String = protocol.defaultModelsPath,
    val streamingEndpoint: String = protocol.defaultStreamingPath,
    val httpMethod: String = protocol.defaultHttpMethod,
    val requestBodyTemplate: String = "",
    val responseExtractPath: String = "",
    val streamDeltaPath: String = "",
    val errorMessagePath: String = "",
    val usagePath: String = "",
    val timeoutSec: Int = 60,
    val maxRetries: Int = 1,
    val supportsStreamingOverride: Boolean = true,
    val enabled: Boolean = true,
    val endpointTrustConfirmed: Boolean = false,
    val trustedEndpointSignature: String = "",
    val healthStatus: ProviderHealthStatus = ProviderHealthStatus.UNTESTED,
    val lastLatencyMs: Long = 0L,
    val lastErrorSummary: String = "",
    val notes: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun customHeadersMap(): Map<String, String> = parseStringMap(customHeadersJson)
    fun queryParamsMap(): Map<String, String> = parseStringMap(queryParamsJson)

    fun endpointSignature(): String =
        "${baseUrl.trim().trimEnd('/')}|${chatEndpoint.trim()}|${modelsEndpoint.trim()}|${streamingEndpoint.trim()}|${authType.name}"

    fun compatibilityBadge(): String = if (protocol.isStandardProtocol) {
        "Standard (${protocol.badge})"
    } else {
        "Proprietary Mapping"
    }

    companion object {
        fun parseStringMap(rawJson: String): Map<String, String> {
            if (rawJson.isBlank()) return emptyMap()
            return runCatching {
                val obj = JSONObject(rawJson)
                buildMap {
                    obj.keys().forEach { key ->
                        val v = obj.optString(key, "")
                        if (key.isNotBlank()) put(key.trim(), v)
                    }
                }
            }.getOrDefault(emptyMap())
        }

        fun serializeStringMap(map: Map<String, String>): String {
            val obj = JSONObject()
            map.forEach { (k, v) -> if (k.isNotBlank()) obj.put(k.trim(), v) }
            return obj.toString()
        }
    }
}

data class CustomModelEntry(
    val id: String,
    val providerId: String,
    val modelId: String,
    val displayName: String,
    val category: String = "General",
    val contextWindow: Int? = null,
    val maxOutputTokens: Int? = null,
    val supportsStreaming: Boolean? = null,
    val supportsVision: Boolean? = null,
    val supportsAudio: Boolean? = null,
    val supportsTools: Boolean? = null,
    val supportsStructuredOutput: Boolean? = null,
    val capabilitySource: CapabilitySource = CapabilitySource.UNVERIFIED,
    val isAvailable: Boolean = true,
    val lastTestedAtMs: Long = 0L,
    val lastLatencyMs: Long = 0L,
    val inputCostPer1MUsd: Double? = null,
    val outputCostPer1MUsd: Double? = null
)

data class GenerationParams(
    val temperature: Float? = 0.7f,
    val topP: Float? = null,
    val maxOutputTokens: Int? = 1024,
    val stopSequences: List<String> = emptyList(),
    val structuredJsonMode: Boolean = false,
    val toolsJson: String = "",
    val streamResponse: Boolean = true
)

data class UniversalTokenUsage(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    val exactFromApi: Boolean = false
)

data class UniversalExecutionPreview(
    val method: String,
    val redactedUrl: String,
    val redactedHeaders: Map<String, String>,
    val redactedBody: String,
    val protocolLabel: String
)

sealed interface UniversalStreamEvent {
    data class Started(val preview: UniversalExecutionPreview) : UniversalStreamEvent
    data class Delta(val text: String) : UniversalStreamEvent
    data class UsageUpdate(val usage: UniversalTokenUsage) : UniversalStreamEvent
    data class Completed(
        val fullText: String,
        val httpStatus: Int,
        val latencyMs: Long,
        val usage: UniversalTokenUsage,
        val rawResponsePreview: String
    ) : UniversalStreamEvent
    data class Cancelled(val latencyMs: Long, val partialText: String) : UniversalStreamEvent
    data class Failed(
        val message: String,
        val httpStatus: Int? = null,
        val latencyMs: Long = 0L,
        val rawErrorBody: String = ""
    ) : UniversalStreamEvent
}

data class ConsoleLogItem(
    val id: Long = 0L,
    val requestId: String,
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val protocol: String,
    val httpMethod: String,
    val redactedUrl: String,
    val redactedHeaders: String,
    val redactedRequestBody: String,
    val redactedResponseBody: String,
    val httpStatus: Int?,
    val status: String, // SUCCESS, ERROR, CANCELLED, STREAMING
    val latencyMs: Long,
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int,
    val errorDetail: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class UsageRecordItem(
    val id: Long = 0L,
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val success: Boolean,
    val cancelled: Boolean = false,
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int,
    val estimatedCostUsd: Double? = null,
    val latencyMs: Long,
    val timestampMs: Long = System.currentTimeMillis()
)

data class PlaygroundHistoryItem(
    val id: Long = 0L,
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val systemInstruction: String,
    val prompt: String,
    val responseText: String,
    val paramsJson: String,
    val httpStatus: Int?,
    val latencyMs: Long,
    val totalTokens: Int,
    val isError: Boolean,
    val timestampMs: Long = System.currentTimeMillis()
)

data class StudioPreferences(
    val defaultProviderId: String = "",
    val defaultModelId: String = "",
    val routeLyraToStudioProvider: Boolean = false,
    val activeLyraProviderId: String = "",
    val activeLyraModelId: String = "",
    val fallbackToGeminiOnError: Boolean = false,
    val reducedMotion: Boolean = false,
    val enforceHttpsOnly: Boolean = true,
    val blockPrivateNetworks: Boolean = true,
    val monthlyTokenWarningLimit: Int = 500_000,
    val dailyRequestWarningLimit: Int = 250,
    val useStudioDarkMidnightTheme: Boolean = true
)

data class ModelDiscoveryOutcome(
    val ok: Boolean,
    val models: List<CustomModelEntry> = emptyList(),
    val message: String = "",
    val httpStatus: Int? = null,
    val latencyMs: Long = 0L
)

data class ProviderExportBundle(
    val schemaVersion: Int = 1,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val providers: List<CustomProviderConfig>,
    val models: List<CustomModelEntry>
) {
    fun toSafeJson(): String {
        val root = JSONObject()
        root.put("schemaVersion", schemaVersion)
        root.put("exportedAtMs", exportedAtMs)
        root.put("secretsIncluded", false)
        val provArr = JSONArray()
        providers.forEach { p ->
            provArr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("websiteUrl", p.websiteUrl)
                    put("baseUrl", p.baseUrl)
                    put("authType", p.authType.name)
                    put("authHeaderName", p.authHeaderName)
                    put("authHeaderPrefix", p.authHeaderPrefix)
                    put("authQueryParamName", p.authQueryParamName)
                    put("secretRefKey", p.secretRefKey) // Reference only, NEVER plaintext key!
                    put("protocol", p.protocol.name)
                    put("customHeadersJson", p.customHeadersJson)
                    put("queryParamsJson", p.queryParamsJson)
                    put("chatEndpoint", p.chatEndpoint)
                    put("modelsEndpoint", p.modelsEndpoint)
                    put("streamingEndpoint", p.streamingEndpoint)
                    put("httpMethod", p.httpMethod)
                    put("requestBodyTemplate", p.requestBodyTemplate)
                    put("responseExtractPath", p.responseExtractPath)
                    put("streamDeltaPath", p.streamDeltaPath)
                    put("errorMessagePath", p.errorMessagePath)
                    put("usagePath", p.usagePath)
                    put("timeoutSec", p.timeoutSec)
                    put("maxRetries", p.maxRetries)
                    put("supportsStreamingOverride", p.supportsStreamingOverride)
                    put("enabled", p.enabled)
                    put("notes", p.notes)
                }
            )
        }
        val modArr = JSONArray()
        models.forEach { m ->
            modArr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("providerId", m.providerId)
                    put("modelId", m.modelId)
                    put("displayName", m.displayName)
                    put("category", m.category)
                    m.contextWindow?.let { put("contextWindow", it) }
                    m.maxOutputTokens?.let { put("maxOutputTokens", it) }
                    m.supportsStreaming?.let { put("supportsStreaming", it) }
                    m.supportsVision?.let { put("supportsVision", it) }
                    m.supportsAudio?.let { put("supportsAudio", it) }
                    m.supportsTools?.let { put("supportsTools", it) }
                    m.supportsStructuredOutput?.let { put("supportsStructuredOutput", it) }
                    put("capabilitySource", m.capabilitySource.name)
                    m.inputCostPer1MUsd?.let { put("inputCostPer1MUsd", it) }
                    m.outputCostPer1MUsd?.let { put("outputCostPer1MUsd", it) }
                }
            )
        }
        root.put("providers", provArr)
        root.put("models", modArr)
        return root.toString(2)
    }

    companion object {
        fun fromSafeJson(raw: String): Result<ProviderExportBundle> = runCatching {
            val root = JSONObject(raw)
            val provArr = root.optJSONArray("providers") ?: JSONArray()
            val modArr = root.optJSONArray("models") ?: JSONArray()
            val providers = buildList {
                for (i in 0 until provArr.length()) {
                    val o = provArr.getJSONObject(i)
                    val id = o.optString("id").trim().ifBlank { "prov_${System.currentTimeMillis()}_$i" }
                    val proto = ProtocolType.entries.firstOrNull { it.name == o.optString("protocol") }
                        ?: ProtocolType.OPENAI_CHAT_COMPLETIONS
                    val auth = AuthType.entries.firstOrNull { it.name == o.optString("authType") }
                        ?: AuthType.BEARER_TOKEN
                    add(
                        CustomProviderConfig(
                            id = id,
                            name = o.optString("name", "Imported Provider").ifBlank { "Imported Provider" },
                            websiteUrl = o.optString("websiteUrl", ""),
                            baseUrl = o.optString("baseUrl", ""),
                            authType = auth,
                            authHeaderName = o.optString("authHeaderName", auth.defaultHeaderName),
                            authHeaderPrefix = o.optString("authHeaderPrefix", auth.defaultPrefix),
                            authQueryParamName = o.optString("authQueryParamName", "key"),
                            secretRefKey = o.optString("secretRefKey", "vault:cps_$id"),
                            protocol = proto,
                            customHeadersJson = o.optString("customHeadersJson", "{}"),
                            queryParamsJson = o.optString("queryParamsJson", "{}"),
                            chatEndpoint = o.optString("chatEndpoint", proto.defaultChatPath),
                            modelsEndpoint = o.optString("modelsEndpoint", proto.defaultModelsPath),
                            streamingEndpoint = o.optString("streamingEndpoint", proto.defaultStreamingPath),
                            httpMethod = o.optString("httpMethod", proto.defaultHttpMethod),
                            requestBodyTemplate = o.optString("requestBodyTemplate", ""),
                            responseExtractPath = o.optString("responseExtractPath", ""),
                            streamDeltaPath = o.optString("streamDeltaPath", ""),
                            errorMessagePath = o.optString("errorMessagePath", ""),
                            usagePath = o.optString("usagePath", ""),
                            timeoutSec = o.optInt("timeoutSec", 60).coerceIn(5, 300),
                            maxRetries = o.optInt("maxRetries", 1).coerceIn(0, 4),
                            supportsStreamingOverride = o.optBoolean("supportsStreamingOverride", true),
                            enabled = o.optBoolean("enabled", true),
                            endpointTrustConfirmed = false, // Always require fresh confirmation after import!
                            trustedEndpointSignature = "",
                            notes = o.optString("notes", "")
                        )
                    )
                }
            }
            val models = buildList {
                for (i in 0 until modArr.length()) {
                    val o = modArr.getJSONObject(i)
                    val pid = o.optString("providerId").trim()
                    val mid = o.optString("modelId").trim()
                    if (pid.isNotEmpty() && mid.isNotEmpty()) {
                        add(
                            CustomModelEntry(
                                id = o.optString("id", "$pid::$mid"),
                                providerId = pid,
                                modelId = mid,
                                displayName = o.optString("displayName", mid).ifBlank { mid },
                                category = o.optString("category", "General"),
                                contextWindow = if (o.has("contextWindow")) o.optInt("contextWindow") else null,
                                maxOutputTokens = if (o.has("maxOutputTokens")) o.optInt("maxOutputTokens") else null,
                                supportsStreaming = if (o.has("supportsStreaming")) o.optBoolean("supportsStreaming") else null,
                                supportsVision = if (o.has("supportsVision")) o.optBoolean("supportsVision") else null,
                                supportsAudio = if (o.has("supportsAudio")) o.optBoolean("supportsAudio") else null,
                                supportsTools = if (o.has("supportsTools")) o.optBoolean("supportsTools") else null,
                                supportsStructuredOutput = if (o.has("supportsStructuredOutput")) o.optBoolean("supportsStructuredOutput") else null,
                                capabilitySource = CapabilitySource.entries.firstOrNull { it.name == o.optString("capabilitySource") }
                                    ?: CapabilitySource.UNVERIFIED,
                                inputCostPer1MUsd = if (o.has("inputCostPer1MUsd")) o.optDouble("inputCostPer1MUsd") else null,
                                outputCostPer1MUsd = if (o.has("outputCostPer1MUsd")) o.optDouble("outputCostPer1MUsd") else null
                            )
                        )
                    }
                }
            }
            ProviderExportBundle(
                schemaVersion = root.optInt("schemaVersion", 1),
                exportedAtMs = root.optLong("exportedAtMs", System.currentTimeMillis()),
                providers = providers,
                models = models
            )
        }
    }
}
