package com.lyra.ai.core.llm

import com.lyra.ai.core.customproviders.integration.CommonModelInvoker
import com.lyra.ai.core.data.UserPrefs
import com.lyra.ai.core.security.ApiKeyStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

class LlmRouter(
    val geminiClient: GeminiClient = GeminiClient()
) {
    @Volatile
    var customStudioInvoker: CommonModelInvoker? = null

    suspend fun isStudioRouteActive(): Boolean =
        customStudioInvoker?.isStudioRoutingEnabled() == true

    suspend fun hasUsableLlmRoute(prefs: UserPrefs, apiKeyStore: ApiKeyStore): Boolean {
        val invoker = customStudioInvoker
        if (invoker != null && invoker.isStudioRoutingEnabled()) {
            return true
        }
        return apiKeyStore.hasProviderKey(prefs.activeProvider.name)
    }

    suspend fun resolveExecutionKey(prefs: UserPrefs, apiKeyStore: ApiKeyStore): String {
        val invoker = customStudioInvoker
        if (invoker != null && invoker.isStudioRoutingEnabled()) {
            return "studio_routed"
        }
        return apiKeyStore.getProviderKey(prefs.activeProvider.name).orEmpty()
    }

    fun providerFor(type: LlmProviderType, customBaseUrl: String = ""): LlmProvider {
        return when (type) {
            LlmProviderType.GEMINI -> geminiClient
            LlmProviderType.CUSTOM -> OpenAiCompatClient(
                providerName = type.label,
                baseUrlProvider = { customBaseUrl }
            )
            else -> OpenAiCompatClient(
                providerName = type.label,
                baseUrlProvider = { type.defaultBaseUrl }
            )
        }
    }

    suspend fun generateText(
        type: LlmProviderType,
        customBaseUrl: String,
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        prompt: String,
        jsonMode: Boolean = false
    ): Result<String> {
        val studioResult = customStudioInvoker?.generateText(systemInstruction, prompt, jsonMode)
        if (studioResult != null) return studioResult
        return providerFor(type, customBaseUrl).generateText(
            apiKey, modelId, systemInstruction, prompt, jsonMode
        )
    }

    fun streamChat(
        type: LlmProviderType,
        customBaseUrl: String,
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        thinkingMode: Boolean = false
    ): Flow<StreamEvent> = flow {
        val invoker = customStudioInvoker
        if (invoker != null && invoker.isStudioRoutingEnabled()) {
            emitAll(invoker.streamChat(systemInstruction, history, thinkingMode))
        } else {
            emitAll(
                providerFor(type, customBaseUrl).streamChat(
                    apiKey, modelId, systemInstruction, history, thinkingMode
                )
            )
        }
    }
}

