package com.lyra.ai.core.llm

import kotlinx.coroutines.flow.Flow

data class LlmModelInfo(
    val id: String,
    val displayName: String,
    val description: String = ""
)

data class LlmAttachment(
    val name: String,
    val mimeType: String,
    val base64Data: String? = null,
    val textContent: String? = null
)

data class LlmMessage(
    val role: String, // "user" or "model"
    val text: String,
    val attachment: LlmAttachment? = null
)

sealed interface StreamEvent {
    data class Delta(val text: String) : StreamEvent
    data class Status(val message: String) : StreamEvent
    data class ModelSelected(val modelId: String) : StreamEvent
    data class Error(val message: String) : StreamEvent
    data object Done : StreamEvent
}

data class ConnectionTestResult(
    val ok: Boolean,
    val message: String,
    val latencyMs: Long = 0L
)

/**
 * Provider abstraction supporting Gemini and OpenAI-compatible endpoints.
 */
interface LlmProvider {
    val providerName: String

    suspend fun listModels(apiKey: String): Result<List<LlmModelInfo>>

    suspend fun testConnection(apiKey: String, modelId: String): ConnectionTestResult

    suspend fun generateText(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        prompt: String,
        jsonMode: Boolean = false
    ): Result<String>

    fun streamChat(
        apiKey: String,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        thinkingMode: Boolean = false
    ): Flow<StreamEvent>
}
