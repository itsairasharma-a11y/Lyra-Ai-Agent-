package com.lyra.ai.ui.screens.chat

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.ai.core.data.AttachmentReader
import com.lyra.ai.core.data.ChatRepository
import com.lyra.ai.core.data.MemoryCategory
import com.lyra.ai.core.data.MemoryStore
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.SelectedAttachment
import com.lyra.ai.core.data.db.ChatMessageEntity
import com.lyra.ai.core.data.db.ChatSessionEntity
import com.lyra.ai.core.llm.LlmMessage
import com.lyra.ai.core.llm.LlmRouter
import com.lyra.ai.core.llm.StreamEvent
import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.core.tools.TaskDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray

data class ChatUiState(
    val activeSessionId: Long = -1L,
    val sessions: List<ChatSessionEntity> = emptyList(),
    val messages: List<ChatMessageEntity> = emptyList(),
    val input: String = "",
    val pendingAttachment: SelectedAttachment? = null,
    val isStreaming: Boolean = false,
    val streamingBuffer: String = "",
    val statusText: String = "LYRA is live",
    val hasKey: Boolean = false,
    val errorBanner: String? = null,
    val agentToolsEnabled: Boolean = true
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val chatRepo: ChatRepository,
    private val memoryStore: MemoryStore,
    private val prefsRepo: PreferencesRepository,
    private val apiKeyStore: ApiKeyStore,
    private val llmRouter: LlmRouter,
    private val taskDispatcher: TaskDispatcher? = null
) : ViewModel() {

    private val activeSessionIdFlow = MutableStateFlow(-1L)
    private val localState = MutableStateFlow(ChatUiState())
    private var streamingJob: Job? = null
    private var latestAttachmentInSession: SelectedAttachment? = null

    private val messagesFlow = activeSessionIdFlow.flatMapLatest { sessionId ->
        if (sessionId <= 0L) flowOf(emptyList())
        else chatRepo.observeMessages(sessionId)
    }

    val uiState: StateFlow<ChatUiState> = combine(
        localState,
        chatRepo.sessionsFlow,
        messagesFlow,
        activeSessionIdFlow,
        prefsRepo.prefsFlow
    ) { local, sessions, messages, sessionId, prefs ->
        val hasKey = apiKeyStore.hasProviderKey(prefs.activeProvider.name)
        local.copy(
            activeSessionId = sessionId,
            sessions = sessions,
            messages = messages,
            hasKey = hasKey,
            statusText = when {
                local.isStreaming -> "LYRA likh rahi hai (${prefs.activeProvider.label})..."
                !hasKey -> "${prefs.activeProvider.label} key missing — Settings me jodo"
                local.agentToolsEnabled -> "LYRA Agent · ${prefs.activeProvider.label}"
                else -> "LYRA Chat · ${prefs.activeProvider.label}"
            }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ChatUiState(hasKey = apiKeyStore.hasGeminiKey())
    )

    init {
        viewModelScope.launch {
            activeSessionIdFlow.value = chatRepo.getOrCreateActiveSession()
        }
        // Forward background TaskDispatcher completion summaries back into active chat thread
        taskDispatcher?.let { dispatcher ->
            viewModelScope.launch {
                dispatcher.batchCompletionEvents.collect { event ->
                    val sid = activeSessionIdFlow.value
                    if (sid > 0L) {
                        val prefix = if (event.allOk) "✅ Agent done" else "⚠️ Agent update"
                        chatRepo.addMessage(
                            sessionId = sid,
                            role = "model",
                            content = "$prefix (${event.goal.take(50)}):\n${event.summary}",
                            isError = !event.allOk
                        )
                    }
                }
            }
        }
    }

    fun toggleAgentTools() {
        localState.update { it.copy(agentToolsEnabled = !it.agentToolsEnabled) }
    }

    fun updateInput(text: String) {
        localState.update { it.copy(input = text, errorBanner = null) }
    }

    fun dismissError() {
        localState.update { it.copy(errorBanner = null) }
    }

    fun attachUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            AttachmentReader.readFromUri(context, uri).fold(
                onSuccess = { att ->
                    localState.update { it.copy(pendingAttachment = att, errorBanner = null) }
                },
                onFailure = { err ->
                    localState.update { it.copy(errorBanner = err.message ?: "File attach nahi ho paayi.") }
                }
            )
        }
    }

    fun clearAttachment() {
        localState.update { it.copy(pendingAttachment = null) }
    }

    fun sendPrompt(overrideText: String? = null) {
        val text = (overrideText ?: localState.value.input).trim()
        val attachment = localState.value.pendingAttachment
        if ((text.isEmpty() && attachment == null) || localState.value.isStreaming) return

        viewModelScope.launch {
            val prefs = prefsRepo.getSnapshot()
            val apiKey = apiKeyStore.getProviderKey(prefs.activeProvider.name)
            if (apiKey.isNullOrBlank()) {
                localState.update {
                    it.copy(errorBanner = "Pehle Voice engine me ${prefs.activeProvider.label} API key save karo.")
                }
                return@launch
            }

            val sessionId = if (activeSessionIdFlow.value > 0L) {
                activeSessionIdFlow.value
            } else {
                chatRepo.getOrCreateActiveSession().also { activeSessionIdFlow.value = it }
            }

            val existing = chatRepo.getMessages(sessionId)
            val isFirstUserMsg = existing.none { it.role == "user" }

            chatRepo.addMessage(
                sessionId = sessionId,
                role = "user",
                content = text,
                attachmentName = attachment?.name,
                attachmentMime = attachment?.mimeType,
                attachmentUri = attachment?.uri
            )
            if (isFirstUserMsg) {
                chatRepo.updateSessionTitleIfFirst(sessionId, text.ifBlank { attachment?.name ?: "Nayi baat" })
            }

            // Route obvious executable phone/Termux/web actions directly to TaskDispatcher when enabled.
            val shouldDispatchAction = localState.value.agentToolsEnabled &&
                attachment == null &&
                taskDispatcher != null &&
                TaskDispatcher.looksLikeActionRequest(text)

            if (shouldDispatchAction) {
                localState.update {
                    it.copy(input = if (overrideText == null) "" else it.input, pendingAttachment = null, errorBanner = null)
                }
                chatRepo.addMessage(
                    sessionId = sessionId,
                    role = "model",
                    content = "Action task shuru kar rahi hoon: \"$text\". Completion result yahin update hoga."
                )
                taskDispatcher.dispatch(text)
                if (prefs.autoRememberAfterChat) {
                    extractAndSaveFactsAsync(text, "", prefs, apiKey)
                }
                return@launch
            }

            latestAttachmentInSession = attachment
            localState.update {
                it.copy(
                    input = if (overrideText == null) "" else it.input,
                    pendingAttachment = null,
                    isStreaming = true,
                    streamingBuffer = "",
                    errorBanner = null
                )
            }

            val updatedMessages = chatRepo.getMessages(sessionId)
            val validRecent = updatedMessages.filter { !it.isError }.takeLast(20)
            val historyForApi = validRecent.mapIndexed { idx, entity ->
                val isLastUser = idx == validRecent.lastIndex && entity.role == "user"
                LlmMessage(
                    role = entity.role,
                    text = entity.content,
                    attachment = if (isLastUser) latestAttachmentInSession?.llmAttachment else null
                )
            }

            val memoryBlock = memoryStore.buildRelevantMemoryContext(text)
            val systemPrompt = buildString {
                appendLine(prefs.persona)
                appendLine(prefs.language.instruction)
                appendLine(prefs.voicePreset.stylePrompt)
                if (prefs.userName.isNotBlank()) appendLine("The user's name is ${prefs.userName}.")
                if (memoryBlock.isNotBlank()) {
                    appendLine()
                    appendLine(memoryBlock)
                }
            }.trim()

            val replyBuffer = StringBuilder()
            streamingJob?.cancel()
            streamingJob = viewModelScope.launch {
                prefsRepo.incrementUsage()
                llmRouter.streamChat(
                    type = prefs.activeProvider,
                    customBaseUrl = prefs.customBaseUrl,
                    apiKey = apiKey,
                    modelId = prefs.modelFor(prefs.activeProvider),
                    systemInstruction = systemPrompt,
                    history = historyForApi,
                    thinkingMode = prefs.thinkingMode
                ).collect { event ->
                    when (event) {
                        is StreamEvent.Delta -> {
                            replyBuffer.append(event.text)
                            localState.update { it.copy(streamingBuffer = replyBuffer.toString()) }
                        }
                        is StreamEvent.Error -> {
                            chatRepo.addMessage(sessionId = sessionId, role = "model", content = event.message, isError = true)
                            localState.update {
                                it.copy(isStreaming = false, streamingBuffer = "", errorBanner = event.message)
                            }
                        }
                        StreamEvent.Done -> {
                            val finalText = replyBuffer.toString().ifBlank { "Mujhe koi jawab nahi mila. Dobara poochho." }
                            chatRepo.addMessage(sessionId = sessionId, role = "model", content = finalText)
                            localState.update { it.copy(isStreaming = false, streamingBuffer = "") }
                            if (prefs.autoRememberAfterChat && text.length >= 12) {
                                extractAndSaveFactsAsync(text, finalText, prefs, apiKey)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun extractAndSaveFactsAsync(
        userText: String,
        modelReply: String,
        prefs: com.lyra.ai.core.data.UserPrefs,
        apiKey: String
    ) {
        viewModelScope.launch {
            runCatching {
                val extractionPrompt = buildString {
                    appendLine("Extract 0 to 2 durable personal facts or preferences about the user from this message.")
                    appendLine("Ignore greetings, temporary commands, questions, or secrets/passwords.")
                    appendLine("Reply ONLY with a JSON array of short strings (e.g. [\"User likes dark mode\"]) or [] if nothing durable.")
                    appendLine()
                    appendLine("User message: ${userText.take(400)}")
                    if (modelReply.isNotBlank()) appendLine("Assistant reply: ${modelReply.take(200)}")
                }
                val res = llmRouter.generateText(
                    type = prefs.activeProvider,
                    customBaseUrl = prefs.customBaseUrl,
                    apiKey = apiKey,
                    modelId = prefs.modelFor(prefs.activeProvider),
                    systemInstruction = "Extract only explicit, durable user preferences/facts. Never invent facts or save passwords/keys.",
                    prompt = extractionPrompt,
                    jsonMode = true
                )
                val raw = res.getOrNull()?.trim().orEmpty()
                val start = raw.indexOf('[')
                val end = raw.lastIndexOf(']')
                if (start in 0 until end) {
                    val arr = JSONArray(raw.substring(start, end + 1))
                    for (i in 0 until arr.length().coerceAtMost(2)) {
                        val fact = arr.optString(i, "").trim()
                        if (fact.length in 5..140) {
                            memoryStore.addMemory(MemoryCategory.FACT, fact)
                        }
                    }
                }
            }
        }
    }

    fun stopStreaming() {
        streamingJob?.cancel()
        val partial = localState.value.streamingBuffer.trim()
        val sessionId = activeSessionIdFlow.value
        localState.update { it.copy(isStreaming = false, streamingBuffer = "") }
        if (partial.isNotEmpty() && sessionId > 0L) {
            viewModelScope.launch { chatRepo.addMessage(sessionId = sessionId, role = "model", content = partial) }
        }
    }

    fun clearCurrentChat() {
        stopStreaming()
        val sessionId = activeSessionIdFlow.value
        if (sessionId <= 0L) return
        viewModelScope.launch { chatRepo.clearSession(sessionId) }
    }

    fun startNewSession() {
        stopStreaming()
        viewModelScope.launch { activeSessionIdFlow.value = chatRepo.createNewSession("Nayi baat") }
    }

    fun selectSession(sessionId: Long) {
        stopStreaming()
        activeSessionIdFlow.value = sessionId
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            chatRepo.deleteSession(sessionId)
            if (activeSessionIdFlow.value == sessionId) {
                activeSessionIdFlow.value = chatRepo.getOrCreateActiveSession()
            }
        }
    }
}
