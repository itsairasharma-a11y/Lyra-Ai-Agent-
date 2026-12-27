package com.lyra.ai.core.llm

import kotlinx.coroutines.flow.Flow

class LlmRouter(
    val geminiClient: GeminiClient = GeminiClient()
) {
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
    ): Result<String> = providerFor(type, customBaseUrl).generateText(
        apiKey, modelId, systemInstruction, prompt, jsonMode
    )

    fun streamChat(
        type: LlmProviderType,
        customBaseUrl: String,
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        thinkingMode: Boolean = false
    ): Flow<StreamEvent> = providerFor(type, customBaseUrl).streamChat(
        apiKey, modelId, systemInstruction, history, thinkingMode
    )
}
