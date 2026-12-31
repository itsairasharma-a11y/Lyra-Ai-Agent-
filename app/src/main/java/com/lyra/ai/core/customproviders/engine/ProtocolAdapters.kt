package com.lyra.ai.core.customproviders.engine

import com.lyra.ai.core.customproviders.model.AuthType
import com.lyra.ai.core.customproviders.model.CapabilitySource
import com.lyra.ai.core.customproviders.model.CustomModelEntry
import com.lyra.ai.core.customproviders.model.CustomProviderConfig
import com.lyra.ai.core.customproviders.model.GenerationParams
import com.lyra.ai.core.customproviders.model.ProtocolType
import com.lyra.ai.core.customproviders.model.UniversalTokenUsage
import com.lyra.ai.core.llm.LlmMessage
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

data class PreparedHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String>,
    val bodyJson: String?,
    val expectSseStream: Boolean
)

data class ParsedCompletionResult(
    val text: String,
    val usage: UniversalTokenUsage
)

data class ParsedStreamChunk(
    val deltaText: String = "",
    val usage: UniversalTokenUsage? = null,
    val done: Boolean = false,
    val errorMessage: String? = null
)

interface ProtocolAdapter {
    val protocol: ProtocolType

    fun prepareChatRequest(
        config: CustomProviderConfig,
        secret: String?,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        params: GenerationParams,
        stream: Boolean
    ): PreparedHttpRequest

    fun prepareModelsDiscoveryRequest(
        config: CustomProviderConfig,
        secret: String?
    ): PreparedHttpRequest?

    fun parseFullResponse(
        config: CustomProviderConfig,
        rawBody: String
    ): Result<ParsedCompletionResult>

    fun parseStreamDataLine(
        config: CustomProviderConfig,
        eventName: String?,
        dataLine: String
    ): ParsedStreamChunk

    fun parseErrorMessage(
        config: CustomProviderConfig,
        statusCode: Int,
        rawBody: String
    ): String

    fun parseDiscoveredModels(
        config: CustomProviderConfig,
        rawBody: String
    ): Result<List<CustomModelEntry>>
}

object ProtocolAdapterRegistry {
    private val adapters: Map<ProtocolType, ProtocolAdapter> = mapOf(
        ProtocolType.OPENAI_CHAT_COMPLETIONS to OpenAiChatCompletionsAdapter(),
        ProtocolType.OPENAI_RESPONSES to OpenAiResponsesAdapter(),
        ProtocolType.ANTHROPIC_MESSAGES to AnthropicMessagesAdapter(),
        ProtocolType.GEMINI_NATIVE to GeminiNativeAdapter(),
        ProtocolType.CUSTOM_REST_HTTP to CustomRestHttpAdapter()
    )

    fun get(protocol: ProtocolType): ProtocolAdapter =
        adapters[protocol] ?: adapters.getValue(ProtocolType.OPENAI_CHAT_COMPLETIONS)

    fun all(): List<ProtocolAdapter> = ProtocolType.entries.map { get(it) }
}

internal object AdapterAuthBuilder {
    fun buildUrlAndHeaders(
        config: CustomProviderConfig,
        secret: String?,
        rawEndpointPath: String,
        modelId: String = "",
        extraHeaders: Map<String, String> = emptyMap()
    ): Pair<String, Map<String, String>> {
        val base = config.baseUrl.trim().trimEnd('/')
        val renderedPath = RequestTemplateRenderer.renderEndpointPath(rawEndpointPath, modelId)
        val combinedUrl = when {
            renderedPath.isEmpty() -> base
            renderedPath.startsWith("http://", ignoreCase = true) ||
                renderedPath.startsWith("https://", ignoreCase = true) -> renderedPath
            renderedPath.startsWith("/") -> "$base$renderedPath"
            else -> "$base/$renderedPath"
        }

        val queryPairs = LinkedHashMap<String, String>()
        config.queryParamsMap().forEach { (k, v) -> queryPairs[k] = v }

        val headers = LinkedHashMap<String, String>()
        headers["Accept"] = "application/json"
        headers["Content-Type"] = "application/json"

        val trimmedSecret = secret?.trim().orEmpty()
        if (trimmedSecret.isNotEmpty()) {
            when (config.authType) {
                AuthType.BEARER_TOKEN -> {
                    val hName = config.authHeaderName.ifBlank { "Authorization" }
                    val prefix = config.authHeaderPrefix.ifEmpty { "Bearer " }
                    headers[hName] = "$prefix$trimmedSecret"
                }
                AuthType.API_KEY_HEADER -> {
                    val hName = config.authHeaderName.ifBlank { "x-api-key" }
                    headers[hName] = "${config.authHeaderPrefix}$trimmedSecret"
                }
                AuthType.BASIC_AUTH -> {
                    val hName = config.authHeaderName.ifBlank { "Authorization" }
                    val encoded = if (trimmedSecret.contains(':')) {
                        android.util.Base64.encodeToString(trimmedSecret.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
                    } else trimmedSecret
                    val prefix = config.authHeaderPrefix.ifEmpty { "Basic " }
                    headers[hName] = "$prefix$encoded"
                }
                AuthType.CUSTOM_HEADER_TEMPLATE -> {
                    val hName = config.authHeaderName.ifBlank { "X-Custom-Auth" }
                    headers[hName] = "${config.authHeaderPrefix}$trimmedSecret"
                }
                AuthType.QUERY_PARAM -> {
                    val qName = config.authQueryParamName.ifBlank { "key" }
                    queryPairs[qName] = trimmedSecret
                }
                AuthType.NONE -> Unit
            }
        }

        extraHeaders.forEach { (k, v) -> if (k.isNotBlank()) headers[k] = v }
        config.customHeadersMap().forEach { (k, v) -> if (k.isNotBlank()) headers[k] = v }

        val finalUrl = appendQueryParams(combinedUrl, queryPairs)
        return finalUrl to headers
    }

    private fun appendQueryParams(url: String, params: Map<String, String>): String {
        if (params.isEmpty()) return url
        val sep = if ('?' in url) "&" else "?"
        val encoded = params.entries.joinToString("&") { (k, v) ->
            val ek = java.net.URLEncoder.encode(k, "UTF-8")
            val ev = java.net.URLEncoder.encode(v, "UTF-8")
            "$ek=$ev"
        }
        return "$url$sep$encoded"
    }

    fun defaultErrorExtractor(config: CustomProviderConfig, statusCode: Int, rawBody: String): String {
        if (config.errorMessagePath.isNotBlank()) {
            JsonPathExtractor.extractString(rawBody, config.errorMessagePath)?.let {
                return "HTTP $statusCode: $it"
            }
        }
        val standard = JsonPathExtractor.extractString(
            rawBody,
            "error.message|message|detail|error_description|error"
        )
        return if (!standard.isNullOrBlank()) {
            "HTTP $statusCode: $standard"
        } else {
            "HTTP $statusCode: ${rawBody.take(240).ifBlank { "Request failed" }}"
        }
    }

    /**
     * Parses `/models` response WITHOUT inventing capabilities based only on model name.
     * Leaves undocumented capabilities as `null` (`Unknown`) and marks `CapabilitySource.API_DISCOVERED`
     * only when metadata fields actually exist in the API payload.
     */
    fun parseStandardModelsCatalog(providerId: String, rawBody: String): Result<List<CustomModelEntry>> = runCatching {
        val root = JSONTokener(rawBody.trim()).nextValue()
        val array = when (root) {
            is JSONArray -> root
            is JSONObject -> {
                root.optJSONArray("data")
                    ?: root.optJSONArray("models")
                    ?: root.optJSONArray("items")
                    ?: JSONArray()
            }
            else -> JSONArray()
        }
        buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val rawId = obj.optString("id", "")
                    .ifBlank { obj.optString("name", "") }
                    .removePrefix("models/")
                    .trim()
                if (rawId.isEmpty()) continue
                val display = obj.optString("display_name", "")
                    .ifBlank { obj.optString("displayName", "") }
                    .ifBlank { obj.optString("name", "").removePrefix("models/") }
                    .ifBlank { rawId }

                val ctx = JsonPathExtractor.extractInt(obj, "context_length|context_window|inputTokenLimit|max_input_tokens")
                val maxOut = JsonPathExtractor.extractInt(obj, "max_output_tokens|outputTokenLimit|top_provider.max_completion_tokens")

                // Only infer capability booleans when EXPLICIT metadata exists in JSON payload.
                val explicitVision = parseModalitiesCapability(obj, "vision", "image")
                    ?: JsonPathExtractor.extractBoolean(obj, "supports_vision|capabilities.vision|vision")
                val explicitAudio = parseModalitiesCapability(obj, "audio", "speech")
                    ?: JsonPathExtractor.extractBoolean(obj, "supports_audio|capabilities.audio|audio")
                val explicitTools = JsonPathExtractor.extractBoolean(obj, "supports_tools|capabilities.tools|tools|function_calling")
                    ?: hasGeminiMethod(obj, "functionCalling")
                val explicitJson = JsonPathExtractor.extractBoolean(obj, "supports_structured_outputs|capabilities.structured_outputs|structured_outputs|json_mode")
                val explicitStream = JsonPathExtractor.extractBoolean(obj, "supports_streaming|capabilities.streaming|streaming")
                    ?: hasGeminiMethod(obj, "streamGenerateContent")

                val pricingObj = obj.optJSONObject("pricing")
                val inCost = pricingObj?.optString("prompt")?.toDoubleOrNull()?.let { it * 1_000_000.0 }
                    ?: if (obj.has("input_cost_per_1m")) obj.optDouble("input_cost_per_1m") else null
                val outCost = pricingObj?.optString("completion")?.toDoubleOrNull()?.let { it * 1_000_000.0 }
                    ?: if (obj.has("output_cost_per_1m")) obj.optDouble("output_cost_per_1m") else null

                val hasMetadata = ctx != null || maxOut != null || explicitVision != null ||
                    explicitAudio != null || explicitTools != null || explicitJson != null || explicitStream != null

                add(
                    CustomModelEntry(
                        id = "$providerId::$rawId",
                        providerId = providerId,
                        modelId = rawId,
                        displayName = display,
                        category = obj.optString("type", "").ifBlank {
                            obj.optString("owned_by", "Discovered")
                        },
                        contextWindow = ctx,
                        maxOutputTokens = maxOut,
                        supportsStreaming = explicitStream,
                        supportsVision = explicitVision,
                        supportsAudio = explicitAudio,
                        supportsTools = explicitTools,
                        supportsStructuredOutput = explicitJson,
                        capabilitySource = if (hasMetadata) CapabilitySource.API_DISCOVERED else CapabilitySource.UNVERIFIED,
                        isAvailable = true,
                        inputCostPer1MUsd = inCost,
                        outputCostPer1MUsd = outCost
                    )
                )
            }
        }
    }

    private fun parseModalitiesCapability(obj: JSONObject, vararg terms: String): Boolean? {
        val modalityArr = obj.optJSONObject("architecture")?.optJSONArray("input_modalities")
            ?: obj.optJSONArray("input_modalities")
            ?: obj.optJSONArray("modalities")
            ?: return null
        val values = buildList {
            for (i in 0 until modalityArr.length()) {
                add(modalityArr.optString(i, "").lowercase())
            }
        }
        return values.any { m -> terms.any { t -> m.contains(t) } }
    }

    private fun hasGeminiMethod(obj: JSONObject, methodName: String): Boolean? {
        val arr = obj.optJSONArray("supportedGenerationMethods") ?: return null
        for (i in 0 until arr.length()) {
            if (arr.optString(i, "").equals(methodName, ignoreCase = true)) return true
        }
        return false
    }

    fun buildMediaContentPartsOrText(m: LlmMessage): Any {
        val att = m.attachment ?: return m.text
        if (att.mimeType.startsWith("image/") && !att.base64Data.isNullOrBlank()) {
            return JSONArray().apply {
                if (m.text.isNotBlank()) put(JSONObject().put("type", "text").put("text", m.text))
                put(
                    JSONObject().put("type", "image_url").put(
                        "image_url",
                        JSONObject().put("url", "data:${att.mimeType};base64,${att.base64Data}")
                    )
                )
            }
        }
        val extraText = att.textContent?.take(8_000)
        return if (!extraText.isNullOrBlank()) {
            "${m.text}\n\n[Attachment ${att.name}]:\n$extraText".trim()
        } else {
            m.text
        }
    }
}

class OpenAiChatCompletionsAdapter : ProtocolAdapter {
    override val protocol = ProtocolType.OPENAI_CHAT_COMPLETIONS

    override fun prepareChatRequest(
        config: CustomProviderConfig,
        secret: String?,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        params: GenerationParams,
        stream: Boolean
    ): PreparedHttpRequest {
        val path = if (stream) {
            config.streamingEndpoint.ifBlank { config.chatEndpoint.ifBlank { protocol.defaultStreamingPath } }
        } else {
            config.chatEndpoint.ifBlank { protocol.defaultChatPath }
        }
        val extraHeaders = if (stream) mapOf("Accept" to "text/event-stream") else emptyMap()
        val (url, headers) = AdapterAuthBuilder.buildUrlAndHeaders(config, secret, path, modelId, extraHeaders)

        val body = if (config.requestBodyTemplate.isNotBlank()) {
            RequestTemplateRenderer.renderBodyTemplate(
                config.requestBodyTemplate, modelId, systemInstruction, history, params, stream
            )
        } else {
            JSONObject().apply {
                put("model", modelId)
                put("messages", JSONArray().apply {
                    if (systemInstruction.isNotBlank()) {
                        put(JSONObject().put("role", "system").put("content", systemInstruction))
                    }
                    history.forEach { msg ->
                        val role = if (msg.role == "model") "assistant" else msg.role
                        put(JSONObject().put("role", role).put("content", AdapterAuthBuilder.buildMediaContentPartsOrText(msg)))
                    }
                })
                params.temperature?.let { put("temperature", it.toDouble()) }
                params.topP?.let { put("top_p", it.toDouble()) }
                params.maxOutputTokens?.let { put("max_tokens", it) }
                if (params.stopSequences.isNotEmpty()) {
                    put("stop", JSONArray(params.stopSequences))
                }
                if (params.structuredJsonMode) {
                    put("response_format", JSONObject().put("type", "json_object"))
                }
                if (params.toolsJson.isNotBlank()) {
                    runCatching { JSONArray(params.toolsJson) }.getOrNull()?.let { put("tools", it) }
                }
                put("stream", stream)
                if (stream) {
                    put("stream_options", JSONObject().put("include_usage", true))
                }
            }.toString()
        }

        return PreparedHttpRequest(
            method = config.httpMethod.ifBlank { "POST" }.uppercase(),
            url = url,
            headers = headers,
            bodyJson = body,
            expectSseStream = stream
        )
    }

    override fun prepareModelsDiscoveryRequest(config: CustomProviderConfig, secret: String?): PreparedHttpRequest? {
        val path = config.modelsEndpoint.trim()
        if (path.isEmpty()) return null
        val (url, headers) = AdapterAuthBuilder.buildUrlAndHeaders(config, secret, path)
        return PreparedHttpRequest("GET", url, headers, null, false)
    }

    override fun parseFullResponse(config: CustomProviderConfig, rawBody: String): Result<ParsedCompletionResult> = runCatching {
        val root = JSONTokener(rawBody.trim()).nextValue()
        val path = config.responseExtractPath.ifBlank { "choices[0].message.content|choices[0].text|output_text" }
        val text = JsonPathExtractor.extractStringFromParsed(root, path)
            ?: error("Response content extract nahi ho paaya.")
        val usage = JsonPathExtractor.extractUsage(root, config.usagePath) ?: UniversalTokenUsage()
        ParsedCompletionResult(text, usage)
    }

    override fun parseStreamDataLine(config: CustomProviderConfig, eventName: String?, dataLine: String): ParsedStreamChunk {
        if (dataLine == "[DONE]") return ParsedStreamChunk(done = true)
        val root = runCatching { JSONObject(dataLine) }.getOrNull() ?: return ParsedStreamChunk()
        val err = JsonPathExtractor.extractStringFromParsed(root, config.errorMessagePath.ifBlank { "error.message" })
        if (!err.isNullOrBlank()) return ParsedStreamChunk(errorMessage = err, done = true)
        val deltaPath = config.streamDeltaPath.ifBlank { "choices[0].delta.content|choices[0].delta.text|choices[0].text" }
        val delta = JsonPathExtractor.extractStringFromParsed(root, deltaPath).orEmpty()
        val usage = JsonPathExtractor.extractUsage(root, config.usagePath)
        val finishReason = JsonPathExtractor.extractStringFromParsed(root, "choices[0].finish_reason")
        return ParsedStreamChunk(
            deltaText = delta,
            usage = usage,
            done = finishReason == "stop" && usage == null && delta.isEmpty()
        )
    }

    override fun parseErrorMessage(config: CustomProviderConfig, statusCode: Int, rawBody: String): String =
        AdapterAuthBuilder.defaultErrorExtractor(config, statusCode, rawBody)

    override fun parseDiscoveredModels(config: CustomProviderConfig, rawBody: String): Result<List<CustomModelEntry>> =
        AdapterAuthBuilder.parseStandardModelsCatalog(config.id, rawBody)
}

class OpenAiResponsesAdapter : ProtocolAdapter {
    override val protocol = ProtocolType.OPENAI_RESPONSES

    override fun prepareChatRequest(
        config: CustomProviderConfig,
        secret: String?,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        params: GenerationParams,
        stream: Boolean
    ): PreparedHttpRequest {
        val path = if (stream) {
            config.streamingEndpoint.ifBlank { config.chatEndpoint.ifBlank { protocol.defaultStreamingPath } }
        } else {
            config.chatEndpoint.ifBlank { protocol.defaultChatPath }
        }
        val extraHeaders = if (stream) mapOf("Accept" to "text/event-stream") else emptyMap()
        val (url, headers) = AdapterAuthBuilder.buildUrlAndHeaders(config, secret, path, modelId, extraHeaders)

        val body = if (config.requestBodyTemplate.isNotBlank()) {
            RequestTemplateRenderer.renderBodyTemplate(
                config.requestBodyTemplate, modelId, systemInstruction, history, params, stream
            )
        } else {
            JSONObject().apply {
                put("model", modelId)
                if (systemInstruction.isNotBlank()) put("instructions", systemInstruction)
                put("input", JSONArray().apply {
                    history.forEach { msg ->
                        val role = if (msg.role == "model") "assistant" else msg.role
                        val att = msg.attachment
                        if (att != null && att.mimeType.startsWith("image/") && !att.base64Data.isNullOrBlank()) {
                            put(
                                JSONObject().put("role", role).put(
                                    "content",
                                    JSONArray().apply {
                                        if (msg.text.isNotBlank()) put(JSONObject().put("type", "input_text").put("text", msg.text))
                                        put(
                                            JSONObject()
                                                .put("type", "input_image")
                                                .put("image_url", "data:${att.mimeType};base64,${att.base64Data}")
                                        )
                                    }
                                )
                            )
                        } else {
                            put(JSONObject().put("role", role).put("content", msg.text))
                        }
                    }
                })
                params.temperature?.let { put("temperature", it.toDouble()) }
                params.topP?.let { put("top_p", it.toDouble()) }
                params.maxOutputTokens?.let { put("max_output_tokens", it) }
                if (params.structuredJsonMode) {
                    put("text", JSONObject().put("format", JSONObject().put("type", "json_object")))
                }
                if (params.toolsJson.isNotBlank()) {
                    runCatching { JSONArray(params.toolsJson) }.getOrNull()?.let { put("tools", it) }
                }
                put("stream", stream)
            }.toString()
        }

        return PreparedHttpRequest(
            method = config.httpMethod.ifBlank { "POST" }.uppercase(),
            url = url,
            headers = headers,
            bodyJson = body,
            expectSseStream = stream
        )
    }

    override fun prepareModelsDiscoveryRequest(config: CustomProviderConfig, secret: String?): PreparedHttpRequest? {
        val path = config.modelsEndpoint.trim()
        if (path.isEmpty()) return null
        val (url, headers) = AdapterAuthBuilder.buildUrlAndHeaders(config, secret, path)
        return PreparedHttpRequest("GET", url, headers, null, false)
    }

    override fun parseFullResponse(config: CustomProviderConfig, rawBody: String): Result<ParsedCompletionResult> = runCatching {
        val root = JSONTokener(rawBody.trim()).nextValue()
        val path = config.responseExtractPath.ifBlank {
            "output_text|output[0].content[0].text|output[0].content|choices[0].message.content"
        }
        val text = JsonPathExtractor.extractStringFromParsed(root, path)
            ?: extractOutputArrayText(root as? JSONObject)
            ?: error("OpenAI Responses payload me text nahi mila.")
        val usage = JsonPathExtractor.extractUsage(root, config.usagePath) ?: UniversalTokenUsage()
        ParsedCompletionResult(text, usage)
    }

    private fun extractOutputArrayText(obj: JSONObject?): String? {
        val outArr = obj?.optJSONArray("output") ?: return null
        val sb = StringBuilder()
        for (i in 0 until outArr.length()) {
            val item = outArr.optJSONObject(i) ?: continue
            val contentArr = item.optJSONArray("content") ?: continue
            for (j in 0 until contentArr.length()) {
                val c = contentArr.optJSONObject(j) ?: continue
                val t = c.optString("text", "")
                if (t.isNotEmpty()) sb.append(t)
            }
        }
        return sb.toString().takeIf { it.isNotEmpty() }
    }

    override fun parseStreamDataLine(config: CustomProviderConfig, eventName: String?, dataLine: String): ParsedStreamChunk {
        if (dataLine == "[DONE]") return ParsedStreamChunk(done = true)
        val root = runCatching { JSONObject(dataLine) }.getOrNull() ?: return ParsedStreamChunk()
        val type = root.optString("type", eventName.orEmpty())
        if (type == "error" || type == "response.failed") {
            val msg = JsonPathExtractor.extractStringFromParsed(root, "error.message|response.error.message|message")
                ?: "Responses stream failed"
            return ParsedStreamChunk(errorMessage = msg, done = true)
        }
        if (type == "response.output_text.delta") {
            return ParsedStreamChunk(deltaText = root.optString("delta", ""))
        }
        if (type == "response.completed") {
            val usage = JsonPathExtractor.extractUsage(root, "response.usage|usage")
            return ParsedStreamChunk(usage = usage, done = true)
        }
        val customDelta = config.streamDeltaPath.takeIf { it.isNotBlank() }?.let {
            JsonPathExtractor.extractStringFromParsed(root, it).orEmpty()
        }.orEmpty()
        return ParsedStreamChunk(deltaText = customDelta)
    }

    override fun parseErrorMessage(config: CustomProviderConfig, statusCode: Int, rawBody: String): String =
        AdapterAuthBuilder.defaultErrorExtractor(config, statusCode, rawBody)

    override fun parseDiscoveredModels(config: CustomProviderConfig, rawBody: String): Result<List<CustomModelEntry>> =
        AdapterAuthBuilder.parseStandardModelsCatalog(config.id, rawBody)
}

class AnthropicMessagesAdapter : ProtocolAdapter {
    override val protocol = ProtocolType.ANTHROPIC_MESSAGES

    override fun prepareChatRequest(
        config: CustomProviderConfig,
        secret: String?,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        params: GenerationParams,
        stream: Boolean
    ): PreparedHttpRequest {
        val path = if (stream) {
            config.streamingEndpoint.ifBlank { config.chatEndpoint.ifBlank { protocol.defaultStreamingPath } }
        } else {
            config.chatEndpoint.ifBlank { protocol.defaultChatPath }
        }
        val extra = linkedMapOf("anthropic-version" to "2023-06-01")
        if (stream) extra["Accept"] = "text/event-stream"

        // Anthropic standard uses x-api-key if user picked BEARER default accidentally? Respect explicit user config,
        // while defaulting Anthropic builder presets to API_KEY_HEADER ("x-api-key").
        val (url, headers) = AdapterAuthBuilder.buildUrlAndHeaders(config, secret, path, modelId, extra)

        val body = if (config.requestBodyTemplate.isNotBlank()) {
            RequestTemplateRenderer.renderBodyTemplate(
                config.requestBodyTemplate, modelId, systemInstruction, history, params, stream
            )
        } else {
            JSONObject().apply {
                put("model", modelId)
                put("max_tokens", params.maxOutputTokens ?: 1024)
                if (systemInstruction.isNotBlank()) put("system", systemInstruction)
                put("messages", JSONArray().apply {
                    history.forEach { msg ->
                        val role = if (msg.role == "model") "assistant" else "user"
                        val att = msg.attachment
                        if (att != null && att.mimeType.startsWith("image/") && !att.base64Data.isNullOrBlank()) {
                            put(
                                JSONObject().put("role", role).put(
                                    "content",
                                    JSONArray().apply {
                                        put(
                                            JSONObject().put("type", "image").put(
                                                "source",
                                                JSONObject()
                                                    .put("type", "base64")
                                                    .put("media_type", att.mimeType)
                                                    .put("data", att.base64Data)
                                            )
                                        )
                                        if (msg.text.isNotBlank()) {
                                            put(JSONObject().put("type", "text").put("text", msg.text))
                                        }
                                    }
                                )
                            )
                        } else {
                            put(JSONObject().put("role", role).put("content", msg.text))
                        }
                    }
                })
                params.temperature?.let { put("temperature", it.toDouble()) }
                params.topP?.let { put("top_p", it.toDouble()) }
                if (params.stopSequences.isNotEmpty()) {
                    put("stop_sequences", JSONArray(params.stopSequences))
                }
                if (params.toolsJson.isNotBlank()) {
                    runCatching { JSONArray(params.toolsJson) }.getOrNull()?.let { put("tools", it) }
                }
                put("stream", stream)
            }.toString()
        }

        return PreparedHttpRequest(
            method = config.httpMethod.ifBlank { "POST" }.uppercase(),
            url = url,
            headers = headers,
            bodyJson = body,
            expectSseStream = stream
        )
    }

    override fun prepareModelsDiscoveryRequest(config: CustomProviderConfig, secret: String?): PreparedHttpRequest? {
        val path = config.modelsEndpoint.trim()
        if (path.isEmpty()) return null
        val (url, headers) = AdapterAuthBuilder.buildUrlAndHeaders(
            config, secret, path, extraHeaders = mapOf("anthropic-version" to "2023-06-01")
        )
        return PreparedHttpRequest("GET", url, headers, null, false)
    }

    override fun parseFullResponse(config: CustomProviderConfig, rawBody: String): Result<ParsedCompletionResult> = runCatching {
        val root = JSONTokener(rawBody.trim()).nextValue()
        val path = config.responseExtractPath.ifBlank { "content[0].text|content" }
        val text = JsonPathExtractor.extractStringFromParsed(root, path)
            ?: error("Anthropic response me text nahi mila.")
        val usage = JsonPathExtractor.extractUsage(root, config.usagePath) ?: UniversalTokenUsage()
        ParsedCompletionResult(text, usage)
    }

    override fun parseStreamDataLine(config: CustomProviderConfig, eventName: String?, dataLine: String): ParsedStreamChunk {
        if (dataLine == "[DONE]") return ParsedStreamChunk(done = true)
        val root = runCatching { JSONObject(dataLine) }.getOrNull() ?: return ParsedStreamChunk()
        val type = root.optString("type", eventName.orEmpty())
        return when (type) {
            "error" -> ParsedStreamChunk(
                errorMessage = JsonPathExtractor.extractStringFromParsed(root, "error.message|message") ?: "Anthropic error",
                done = true
            )
            "content_block_delta" -> {
                val delta = JsonPathExtractor.extractStringFromParsed(
                    root,
                    config.streamDeltaPath.ifBlank { "delta.text|delta.partial_json" }
                ).orEmpty()
                ParsedStreamChunk(deltaText = delta)
            }
            "message_delta" -> ParsedStreamChunk(usage = JsonPathExtractor.extractUsage(root, "usage"))
            "message_start" -> ParsedStreamChunk(usage = JsonPathExtractor.extractUsage(root, "message.usage"))
            "message_stop" -> ParsedStreamChunk(done = true)
            else -> ParsedStreamChunk()
        }
    }

    override fun parseErrorMessage(config: CustomProviderConfig, statusCode: Int, rawBody: String): String =
        AdapterAuthBuilder.defaultErrorExtractor(config, statusCode, rawBody)

    override fun parseDiscoveredModels(config: CustomProviderConfig, rawBody: String): Result<List<CustomModelEntry>> =
        AdapterAuthBuilder.parseStandardModelsCatalog(config.id, rawBody)
}

class GeminiNativeAdapter : ProtocolAdapter {
    override val protocol = ProtocolType.GEMINI_NATIVE

    override fun prepareChatRequest(
        config: CustomProviderConfig,
        secret: String?,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        params: GenerationParams,
        stream: Boolean
    ): PreparedHttpRequest {
        val rawPath = if (stream) {
            config.streamingEndpoint.ifBlank { protocol.defaultStreamingPath }
        } else {
            config.chatEndpoint.ifBlank { protocol.defaultChatPath }
        }
        val extraHeaders = if (stream) mapOf("Accept" to "text/event-stream") else emptyMap()
        val (url, headers) = AdapterAuthBuilder.buildUrlAndHeaders(config, secret, rawPath, modelId, extraHeaders)

        val body = if (config.requestBodyTemplate.isNotBlank()) {
            RequestTemplateRenderer.renderBodyTemplate(
                config.requestBodyTemplate, modelId, systemInstruction, history, params, stream
            )
        } else {
            JSONObject().apply {
                if (systemInstruction.isNotBlank()) {
                    put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction))))
                }
                put("contents", JSONArray().apply {
                    history.forEach { msg ->
                        val role = if (msg.role == "model") "model" else "user"
                        val parts = JSONArray()
                        val att = msg.attachment
                        if (att != null && !att.base64Data.isNullOrBlank()) {
                            parts.put(
                                JSONObject().put(
                                    "inlineData",
                                    JSONObject().put("mimeType", att.mimeType).put("data", att.base64Data)
                                )
                            )
                        }
                        if (msg.text.isNotBlank()) parts.put(JSONObject().put("text", msg.text))
                        put(JSONObject().put("role", role).put("parts", parts))
                    }
                })
                val genCfg = JSONObject()
                params.temperature?.let { genCfg.put("temperature", it.toDouble()) }
                params.topP?.let { genCfg.put("topP", it.toDouble()) }
                params.maxOutputTokens?.let { genCfg.put("maxOutputTokens", it) }
                if (params.stopSequences.isNotEmpty()) genCfg.put("stopSequences", JSONArray(params.stopSequences))
                if (params.structuredJsonMode) genCfg.put("responseMimeType", "application/json")
                if (genCfg.length() > 0) put("generationConfig", genCfg)
                if (params.toolsJson.isNotBlank()) {
                    runCatching { JSONArray(params.toolsJson) }.getOrNull()?.let { put("tools", it) }
                }
            }.toString()
        }

        return PreparedHttpRequest(
            method = config.httpMethod.ifBlank { "POST" }.uppercase(),
            url = url,
            headers = headers,
            bodyJson = body,
            expectSseStream = stream
        )
    }

    override fun prepareModelsDiscoveryRequest(config: CustomProviderConfig, secret: String?): PreparedHttpRequest? {
        val path = config.modelsEndpoint.trim()
        if (path.isEmpty()) return null
        val (url, headers) = AdapterAuthBuilder.buildUrlAndHeaders(config, secret, path)
        return PreparedHttpRequest("GET", url, headers, null, false)
    }

    override fun parseFullResponse(config: CustomProviderConfig, rawBody: String): Result<ParsedCompletionResult> = runCatching {
        val root = JSONTokener(rawBody.trim()).nextValue()
        val path = config.responseExtractPath.ifBlank { "candidates[0].content.parts[0].text|candidates[0].content.parts" }
        val text = JsonPathExtractor.extractStringFromParsed(root, path)
            ?: error("Gemini response me candidates text nahi mila.")
        val usage = JsonPathExtractor.extractUsage(root, config.usagePath) ?: UniversalTokenUsage()
        ParsedCompletionResult(text, usage)
    }

    override fun parseStreamDataLine(config: CustomProviderConfig, eventName: String?, dataLine: String): ParsedStreamChunk {
        if (dataLine == "[DONE]") return ParsedStreamChunk(done = true)
        val root = runCatching { JSONObject(dataLine) }.getOrNull() ?: return ParsedStreamChunk()
        val err = JsonPathExtractor.extractStringFromParsed(root, config.errorMessagePath.ifBlank { "error.message" })
        if (!err.isNullOrBlank()) return ParsedStreamChunk(errorMessage = err, done = true)
        val delta = JsonPathExtractor.extractStringFromParsed(
            root,
            config.streamDeltaPath.ifBlank { "candidates[0].content.parts[0].text|candidates[0].content.parts" }
        ).orEmpty()
        val usage = JsonPathExtractor.extractUsage(root, config.usagePath)
        return ParsedStreamChunk(deltaText = delta, usage = usage)
    }

    override fun parseErrorMessage(config: CustomProviderConfig, statusCode: Int, rawBody: String): String =
        AdapterAuthBuilder.defaultErrorExtractor(config, statusCode, rawBody)

    override fun parseDiscoveredModels(config: CustomProviderConfig, rawBody: String): Result<List<CustomModelEntry>> =
        AdapterAuthBuilder.parseStandardModelsCatalog(config.id, rawBody)
}

class CustomRestHttpAdapter : ProtocolAdapter {
    override val protocol = ProtocolType.CUSTOM_REST_HTTP

    override fun prepareChatRequest(
        config: CustomProviderConfig,
        secret: String?,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        params: GenerationParams,
        stream: Boolean
    ): PreparedHttpRequest {
        val rawPath = if (stream && config.streamingEndpoint.isNotBlank()) {
            config.streamingEndpoint
        } else {
            config.chatEndpoint.ifBlank { protocol.defaultChatPath }
        }
        val extraHeaders = if (stream && config.streamingEndpoint.isNotBlank()) {
            mapOf("Accept" to "text/event-stream")
        } else emptyMap()
        val (url, headers) = AdapterAuthBuilder.buildUrlAndHeaders(config, secret, rawPath, modelId, extraHeaders)

        val method = config.httpMethod.ifBlank { "POST" }.uppercase()
        val body = if (method == "GET" || method == "DELETE") {
            null
        } else if (config.requestBodyTemplate.isNotBlank()) {
            RequestTemplateRenderer.renderBodyTemplate(
                config.requestBodyTemplate, modelId, systemInstruction, history, params, stream
            )
        } else {
            val lastPrompt = history.lastOrNull { it.role == "user" }?.text ?: history.lastOrNull()?.text.orEmpty()
            JSONObject().apply {
                if (modelId.isNotBlank()) put("model", modelId)
                if (systemInstruction.isNotBlank()) put("system", systemInstruction)
                put("prompt", lastPrompt)
                put("messages", JSONArray().apply {
                    history.forEach { msg ->
                        put(JSONObject().put("role", if (msg.role == "model") "assistant" else msg.role).put("content", msg.text))
                    }
                })
                params.temperature?.let { put("temperature", it.toDouble()) }
                params.topP?.let { put("top_p", it.toDouble()) }
                params.maxOutputTokens?.let { put("max_tokens", it) }
                put("stream", stream)
            }.toString()
        }

        return PreparedHttpRequest(
            method = method,
            url = url,
            headers = headers,
            bodyJson = body,
            expectSseStream = stream && config.streamingEndpoint.isNotBlank() && config.supportsStreamingOverride
        )
    }

    override fun prepareModelsDiscoveryRequest(config: CustomProviderConfig, secret: String?): PreparedHttpRequest? {
        val path = config.modelsEndpoint.trim()
        if (path.isEmpty()) return null
        val (url, headers) = AdapterAuthBuilder.buildUrlAndHeaders(config, secret, path)
        return PreparedHttpRequest("GET", url, headers, null, false)
    }

    override fun parseFullResponse(config: CustomProviderConfig, rawBody: String): Result<ParsedCompletionResult> = runCatching {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) error("Empty response body")
        val path = config.responseExtractPath.ifBlank {
            "text|output|response|result|answer|content|message|data.text|data.output|choices[0].message.content|choices[0].text"
        }
        val parsed = runCatching { JSONTokener(trimmed).nextValue() }.getOrNull()
        val text = if (parsed != null) {
            JsonPathExtractor.extractStringFromParsed(parsed, path) ?: trimmed
        } else {
            trimmed
        }
        val usage = JsonPathExtractor.extractUsage(parsed, config.usagePath) ?: UniversalTokenUsage()
        ParsedCompletionResult(text, usage)
    }

    override fun parseStreamDataLine(config: CustomProviderConfig, eventName: String?, dataLine: String): ParsedStreamChunk {
        if (dataLine == "[DONE]") return ParsedStreamChunk(done = true)
        val parsed = runCatching { JSONTokener(dataLine).nextValue() }.getOrNull()
        if (parsed == null) return ParsedStreamChunk(deltaText = dataLine)
        val errPath = config.errorMessagePath.ifBlank { "error.message|error" }
        val err = JsonPathExtractor.extractStringFromParsed(parsed, errPath)
        if (!err.isNullOrBlank() && parsed is JSONObject && parsed.has("error")) {
            return ParsedStreamChunk(errorMessage = err, done = true)
        }
        val deltaPath = config.streamDeltaPath.ifBlank {
            "delta|text|content|token|choices[0].delta.content|data.text"
        }
        val delta = JsonPathExtractor.extractStringFromParsed(parsed, deltaPath).orEmpty()
        val usage = JsonPathExtractor.extractUsage(parsed, config.usagePath)
        return ParsedStreamChunk(deltaText = delta, usage = usage)
    }

    override fun parseErrorMessage(config: CustomProviderConfig, statusCode: Int, rawBody: String): String =
        AdapterAuthBuilder.defaultErrorExtractor(config, statusCode, rawBody)

    override fun parseDiscoveredModels(config: CustomProviderConfig, rawBody: String): Result<List<CustomModelEntry>> =
        AdapterAuthBuilder.parseStandardModelsCatalog(config.id, rawBody)
}
