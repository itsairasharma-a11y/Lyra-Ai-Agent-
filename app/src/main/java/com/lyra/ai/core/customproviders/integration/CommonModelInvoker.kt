package com.lyra.ai.core.customproviders.integration

import com.lyra.ai.core.customproviders.engine.UniversalCustomApiEngine
import com.lyra.ai.core.customproviders.model.AuthType
import com.lyra.ai.core.customproviders.model.CustomModelEntry
import com.lyra.ai.core.customproviders.model.CustomProviderConfig
import com.lyra.ai.core.customproviders.model.GenerationParams
import com.lyra.ai.core.customproviders.model.StudioPreferences
import com.lyra.ai.core.customproviders.model.UniversalStreamEvent
import com.lyra.ai.core.customproviders.storage.CustomProviderRepository
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.UserPrefs
import com.lyra.ai.core.llm.GeminiClient
import com.lyra.ai.core.llm.LlmMessage
import com.lyra.ai.core.llm.StreamEvent
import com.lyra.ai.core.security.ApiKeyStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

data class StudioActiveRoute(
    val provider: CustomProviderConfig,
    val modelId: String,
    val modelMeta: CustomModelEntry?,
    val studioPrefs: StudioPreferences
)

/**
 * Unified model invocation bridge connecting Universal Custom Provider Studio
 * with all LYRA subsystems (Chat, TaskPlanner, AgentOrchestrator, CodingAssistant,
 * AgenticRunner, and Skill Engine) while leaving built-in Gemini & Gemini Live untouched.
 */
class CommonModelInvoker(
    val repository: CustomProviderRepository,
    val engine: UniversalCustomApiEngine,
    private val geminiClient: GeminiClient,
    private val apiKeyStore: ApiKeyStore,
    private val prefsRepo: PreferencesRepository
) {
    suspend fun resolveActiveStudioRoute(): StudioActiveRoute? {
        val sp = repository.prefsStore.getSnapshot()
        if (!sp.routeLyraToStudioProvider || sp.activeLyraProviderId.isBlank()) return null
        val provider = repository.getProvider(sp.activeLyraProviderId) ?: return null
        val modelId = sp.activeLyraModelId.ifBlank { sp.defaultModelId }.trim()
        if (modelId.isEmpty()) return null
        val meta = repository.getModel(provider.id, modelId)
        return StudioActiveRoute(provider, modelId, meta, sp)
    }

    suspend fun isStudioRoutingEnabled(): Boolean = resolveActiveStudioRoute() != null

    suspend fun hasReadyCredentialForStudio(): Boolean {
        val route = resolveActiveStudioRoute() ?: return false
        return route.provider.authType == AuthType.NONE || repository.vault.hasSecret(route.provider.id)
    }

    suspend fun generateText(
        systemInstruction: String,
        prompt: String,
        jsonMode: Boolean = false
    ): Result<String>? {
        val route = resolveActiveStudioRoute() ?: return null
        val structuredJson = jsonMode &&
            route.provider.protocol.supportsStructuredOutput &&
            route.modelMeta?.supportsStructuredOutput != false

        val params = GenerationParams(
            temperature = if (jsonMode) 0.25f else 0.7f,
            maxOutputTokens = 2048,
            structuredJsonMode = structuredJson,
            streamResponse = false
        )
        val res = engine.generateOnce(
            providerId = route.provider.id,
            modelId = route.modelId,
            systemInstruction = systemInstruction,
            history = listOf(LlmMessage(role = "user", text = prompt)),
            params = params
        )
        if (res.isSuccess) {
            return Result.success(res.getOrThrow().text)
        }

        val err = res.exceptionOrNull() ?: IllegalStateException("Custom provider error")
        if (route.studioPrefs.fallbackToGeminiOnError) {
            val geminiKey = apiKeyStore.getGeminiKey().orEmpty()
            if (geminiKey.isNotBlank()) {
                val userPrefs = prefsRepo.getSnapshot()
                return geminiClient.generateText(
                    apiKey = geminiKey,
                    modelId = userPrefs.modelFor(com.lyra.ai.core.llm.LlmProviderType.GEMINI),
                    systemInstruction = systemInstruction,
                    prompt = prompt,
                    jsonMode = jsonMode
                )
            }
        }
        return Result.failure(err)
    }

    fun streamChat(
        systemInstruction: String,
        history: List<LlmMessage>,
        thinkingMode: Boolean = false
    ): Flow<StreamEvent> = flow {
        val route = resolveActiveStudioRoute()
        if (route == null) {
            emit(StreamEvent.Error("Custom Studio route active nahi hai."))
            return@flow
        }

        val hasImage = history.any { it.attachment?.mimeType?.startsWith("image/") == true }
        if (hasImage && route.modelMeta?.supportsVision == false) {
            val msg = "Selected model (${route.modelId}) vision/image input support nahi karta (API metadata). Dusra vision model chuno ya fallback enable karo."
            if (route.studioPrefs.fallbackToGeminiOnError) {
                val geminiKey = apiKeyStore.getGeminiKey().orEmpty()
                if (geminiKey.isNotBlank()) {
                    emit(StreamEvent.Status("Vision unsupported — Gemini fallback active..."))
                    val prefs = prefsRepo.getSnapshot()
                    geminiClient.streamChat(
                        apiKey = geminiKey,
                        modelId = prefs.modelFor(com.lyra.ai.core.llm.LlmProviderType.GEMINI),
                        systemInstruction = systemInstruction,
                        history = history,
                        thinkingMode = thinkingMode
                    ).collect { emit(it) }
                    return@flow
                }
            }
            emit(StreamEvent.Error(msg))
            return@flow
        }

        emit(StreamEvent.ModelSelected("${route.provider.name} · ${route.modelId}"))

        val streamAllowed = route.provider.supportsStreamingOverride &&
            route.provider.protocol.supportsSseStreaming &&
            (route.modelMeta?.supportsStreaming != false)

        val params = GenerationParams(
            temperature = if (thinkingMode) 0.5f else 0.7f,
            maxOutputTokens = 2048,
            streamResponse = streamAllowed
        )

        var receivedAnyDelta = false
        var failedMessage: String? = null
        var completed = false

        engine.streamExecution(
            providerId = route.provider.id,
            modelId = route.modelId,
            systemInstruction = systemInstruction,
            history = history,
            params = params,
            savePlaygroundHistory = false
        ).collect { ev ->
            when (ev) {
                is UniversalStreamEvent.Started -> Unit
                is UniversalStreamEvent.Delta -> {
                    receivedAnyDelta = true
                    emit(StreamEvent.Delta(ev.text))
                }
                is UniversalStreamEvent.UsageUpdate -> Unit
                is UniversalStreamEvent.Completed -> {
                    completed = true
                    emit(StreamEvent.Done)
                }
                is UniversalStreamEvent.Cancelled -> {
                    if (receivedAnyDelta) emit(StreamEvent.Done)
                    else emit(StreamEvent.Error("Request cancelled."))
                }
                is UniversalStreamEvent.Failed -> {
                    failedMessage = ev.message
                }
            }
        }

        if (!completed && failedMessage != null) {
            if (!receivedAnyDelta && route.studioPrefs.fallbackToGeminiOnError) {
                val geminiKey = apiKeyStore.getGeminiKey().orEmpty()
                if (geminiKey.isNotBlank()) {
                    emit(StreamEvent.Status("${route.provider.name} failed (${failedMessage.take(60)}) — Gemini fallback..."))
                    val prefs = prefsRepo.getSnapshot()
                    geminiClient.streamChat(
                        apiKey = geminiKey,
                        modelId = prefs.modelFor(com.lyra.ai.core.llm.LlmProviderType.GEMINI),
                        systemInstruction = systemInstruction,
                        history = history,
                        thinkingMode = thinkingMode
                    ).collect { emit(it) }
                    return@flow
                }
            }
            emit(StreamEvent.Error(failedMessage))
        }
    }
}
