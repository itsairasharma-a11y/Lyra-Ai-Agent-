package com.lyra.ai.ui.screens.chat

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.ai.core.brain.LyraUnifiedBrain
import com.lyra.ai.core.brain.UnifiedBrainState
import com.lyra.ai.core.coding.CodingAssistant
import com.lyra.ai.core.coding.CodingUiState
import com.lyra.ai.core.coding.DevJobManager
import com.lyra.ai.core.coding.DevJobRecord
import com.lyra.ai.core.coding.DevMode
import com.lyra.ai.core.data.AttachmentReader
import com.lyra.ai.core.data.ChatRepository
import com.lyra.ai.core.data.MediaStorageHelper
import com.lyra.ai.core.data.MemoryCategory
import com.lyra.ai.core.data.MemoryStore
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.SelectedAttachment
import com.lyra.ai.core.data.UnifiedMemoryEngine
import com.lyra.ai.core.data.db.ChatMessageEntity
import com.lyra.ai.core.data.db.ChatSessionEntity
import com.lyra.ai.core.llm.ChatMediaIntentDetector
import com.lyra.ai.core.llm.GeminiMediaClient
import com.lyra.ai.core.llm.LlmMessage
import com.lyra.ai.core.llm.LlmProviderType
import com.lyra.ai.core.llm.LlmRouter
import com.lyra.ai.core.llm.MediaGenerationRouter
import com.lyra.ai.core.llm.MediaIntent
import com.lyra.ai.core.llm.StreamEvent
import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.core.shizuku.ShizukuBridge
import com.lyra.ai.core.termux.TermuxBridge
import com.lyra.ai.core.tools.TaskDispatcher
import com.lyra.ai.core.update.AppUpdateManager
import com.lyra.ai.core.voice.LyraLiveService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import com.lyra.ai.core.update.UpdateUiState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray

data class ChatUiState(
    val activeSessionId: Long = -1L,
    val sessions: List<ChatSessionEntity> = emptyList(),
    val messages: List<ChatMessageEntity> = emptyList(),
    val input: String = "",
    val pendingAttachment: SelectedAttachment? = null,
    val activeMediaTask: MediaIntent = MediaIntent.NONE,
    val isStreaming: Boolean = false,
    val streamingBuffer: String = "",
    val streamingModelLabel: String? = null,
    val streamStatusNote: String? = null,
    val statusText: String = "LYRA is live",
    val hasKey: Boolean = false,
    val errorBanner: String? = null,
    val actionToast: String? = null,
    val canRetry: Boolean = false,
    val agentToolsEnabled: Boolean = true,
    val devPanelExpanded: Boolean = false,
    val lastBridgeCheck: String? = null,
    val termuxReady: Boolean = false,
    val shizukuReady: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val chatRepo: ChatRepository,
    private val memoryStore: MemoryStore,
    private val prefsRepo: PreferencesRepository,
    private val apiKeyStore: ApiKeyStore,
    private val llmRouter: LlmRouter,
    private val taskDispatcher: TaskDispatcher? = null,
    private val codingAssistant: CodingAssistant? = null,
    private val devJobManager: DevJobManager? = null,
    private val termuxBridge: TermuxBridge? = null,
    private val shizukuBridge: ShizukuBridge? = null,
    private val unifiedMemory: UnifiedMemoryEngine? = null,
    private val unifiedBrain: LyraUnifiedBrain? = null,
    private val appUpdateManager: AppUpdateManager? = null
) : ViewModel() {

    val brainState: StateFlow<UnifiedBrainState> = unifiedBrain?.state
        ?: MutableStateFlow(UnifiedBrainState())

    val codingState: StateFlow<CodingUiState> = codingAssistant?.state
        ?: MutableStateFlow(CodingUiState())

    val devJobs: StateFlow<List<DevJobRecord>> = devJobManager?.jobs
        ?: MutableStateFlow(emptyList())

    private val activeSessionIdFlow = MutableStateFlow(-1L)
    private val localState = MutableStateFlow(ChatUiState())
    private val geminiMediaClient = GeminiMediaClient()
    val mediaRouter = MediaGenerationRouter(
        cloudImageProvider = geminiMediaClient,
        cloudVideoProvider = geminiMediaClient
    )
    private var streamingJob: Job? = null
    private var latestAttachmentInSession: SelectedAttachment? = null
    private var lastFailedPrompt: String? = null
    private var lastFailedAttachment: SelectedAttachment? = null
    private var activeReplyModelLabel: String? = null

    private val messagesFlow = activeSessionIdFlow.flatMapLatest { sessionId ->
        if (sessionId <= 0L) flowOf(emptyList())
        else chatRepo.observeMessages(sessionId)
    }

    private val studioRouteFlow = llmRouter.customStudioInvoker?.let { inv ->
        combine(
            inv.repository.studioPrefsFlow,
            inv.repository.providersFlow
        ) { sp, providers ->
            if (sp.routeLyraToStudioProvider && sp.activeLyraProviderId.isNotBlank()) {
                val pName = providers.firstOrNull { it.id == sp.activeLyraProviderId }?.name ?: "Custom Provider"
                val mId = sp.activeLyraModelId.ifBlank { sp.defaultModelId }.ifBlank { "auto" }
                "$pName · $mId"
            } else null
        }
    } ?: flowOf(null)

    val uiState: StateFlow<ChatUiState> = combine(
        localState,
        chatRepo.sessionsFlow,
        messagesFlow,
        activeSessionIdFlow,
        prefsRepo.prefsFlow
    ) { local, sessions, messages, sessionId, prefs ->
        Triple(local to sessions, messages to sessionId, prefs)
    }.combine(studioRouteFlow) { (localAndSessions, messagesAndSession, prefs), studioLabel ->
        val (local, sessions) = localAndSessions
        val (messages, sessionId) = messagesAndSession
        val hasStudio = !studioLabel.isNullOrBlank()
        val hasKey = hasStudio || apiKeyStore.hasProviderKey(prefs.activeProvider.name)
        val activeLabel = studioLabel ?: prefs.modelFor(prefs.activeProvider)
        local.copy(
            activeSessionId = sessionId,
            sessions = sessions,
            messages = messages,
            hasKey = hasKey,
            statusText = when {
                local.isStreaming && local.activeMediaTask == MediaIntent.IMAGE -> "Image ban rahi hai (${mediaRouter.activeImageProviderLabel()})..."
                local.isStreaming && local.activeMediaTask == MediaIntent.VIDEO -> "Video ban raha hai (${mediaRouter.activeVideoProviderLabel()})..."
                local.isStreaming -> "LYRA likh rahi hai (${local.streamingModelLabel ?: activeLabel})..."
                !hasKey && !mediaRouter.hasLocalImageProvider() -> "${prefs.activeProvider.label} key missing — Settings me jodo"
                hasStudio -> "LYRA Studio · $activeLabel"
                local.agentToolsEnabled -> "LYRA Unified · $activeLabel"
                else -> "LYRA Chat · $activeLabel"
            }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ChatUiState(hasKey = apiKeyStore.hasGeminiKey())
    )

    init {
        viewModelScope.launch {
            val sid = chatRepo.getOrCreateActiveSession()
            activeSessionIdFlow.value = sid
            chatRepo.setActiveSession(sid)
            unifiedMemory?.updateShortTerm(activeSessionId = sid)
            refreshBridgeHealth()
        }
        // Keep ChatViewModel synced if another component switches active session
        viewModelScope.launch {
            chatRepo.activeSessionId.collect { sid ->
                if (sid > 0L && sid != activeSessionIdFlow.value) {
                    activeSessionIdFlow.value = sid
                }
            }
        }
        codingAssistant?.let { coder ->
            viewModelScope.launch {
                coder.state.collect { cs ->
                    unifiedMemory?.updateShortTerm(
                        activeSessionId = activeSessionIdFlow.value,
                        activeProject = cs.activeProject,
                        currentGoal = cs.goal,
                        activeTaskStatus = cs.statusLine
                    )
                }
            }
        }
        shizukuBridge?.let { bridge ->
            viewModelScope.launch {
                bridge.statusFlow.collect { st ->
                    localState.update { it.copy(shizukuReady = st.running && st.permissionGranted) }
                }
            }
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
                            isError = !event.allOk,
                            modelUsed = "LYRA Agent"
                        )
                    }
                }
            }
        }
    }

    fun toggleAgentTools() {
        localState.update { it.copy(agentToolsEnabled = !it.agentToolsEnabled) }
    }

    fun toggleDevPanel() {
        localState.update { it.copy(devPanelExpanded = !it.devPanelExpanded) }
    }

    fun setDevMode(mode: DevMode) {
        codingAssistant?.setDevMode(mode)
    }

    fun pauseDevJob() {
        codingAssistant?.pause()
    }

    fun resumeDevJob() {
        codingAssistant?.resume()
    }

    fun cancelDevJob() {
        codingAssistant?.stop()
    }

    fun refreshBridgeHealth() {
        val termuxOk = termuxBridge?.let { it.isTermuxInstalled() && it.hasRunCommandPermission() } == true
        val shizukuOk = shizukuBridge?.getStatus()?.let { it.running && it.permissionGranted } == true
        localState.update { it.copy(termuxReady = termuxOk, shizukuReady = shizukuOk) }
    }

    fun runTermuxQuickCheck() {
        val bridge = termuxBridge ?: return
        viewModelScope.launch {
            localState.update { it.copy(devPanelExpanded = true, lastBridgeCheck = "Termux RUN_COMMAND check chal raha hai...") }
            val diag = bridge.getTermuxDiagnostics()
            val res = bridge.run("echo LYRA_TEST", timeoutMs = 15_000L)
            val msg = if (res.ok && res.stdout.contains("LYRA_TEST")) {
                "Termux OK (${diag.versionName.ifBlank { "installed" }}, ${res.durationMs}ms): ${res.stdout.trim()}"
            } else {
                "${diag.compatibilityNote} | ${res.message.ifBlank { res.stderr }}"
            }
            localState.update {
                it.copy(
                    termuxReady = res.ok,
                    lastBridgeCheck = msg
                )
            }
        }
    }

    fun runTermuxToolDiscovery() {
        val bridge = termuxBridge ?: return
        viewModelScope.launch {
            localState.update { it.copy(devPanelExpanded = true, lastBridgeCheck = "Termux tools scan ho rahe hain...") }
            val report = bridge.discoverTools()
            val msg = report.rawError ?: report.summaryLine()
            localState.update { it.copy(lastBridgeCheck = msg) }
        }
    }

    fun runShizukuCheck() {
        val bridge = shizukuBridge ?: return
        viewModelScope.launch {
            localState.update { it.copy(devPanelExpanded = true, lastBridgeCheck = "Shizuku/Rish check chal raha hai...") }
            val diag = bridge.diagnoseRishAndBridge()
            localState.update {
                it.copy(
                    shizukuReady = diag.shizukuRunning && diag.shizukuAuthorized,
                    lastBridgeCheck = diag.message
                )
            }
        }
    }

    fun updateInput(text: String) {
        localState.update { it.copy(input = text, errorBanner = null, canRetry = false) }
    }

    fun dismissError() {
        localState.update { it.copy(errorBanner = null, canRetry = false) }
    }

    fun clearActionToast() {
        localState.update { it.copy(actionToast = null) }
    }

    fun saveMediaToGallery(context: Context, uriString: String, displayName: String, mimeType: String) {
        viewModelScope.launch {
            MediaStorageHelper.saveToGallery(context, uriString, displayName, mimeType).fold(
                onSuccess = { msg -> localState.update { it.copy(actionToast = msg) } },
                onFailure = { err -> localState.update { it.copy(errorBanner = err.message ?: "Gallery save fail hua.") } }
            )
        }
    }

    fun retryLastPrompt(context: Context? = null) {
        val retryText = lastFailedPrompt ?: return
        val retryAttachment = lastFailedAttachment
        lastFailedPrompt = null
        lastFailedAttachment = null
        localState.update { it.copy(errorBanner = null, canRetry = false) }
        if (retryAttachment != null && localState.value.pendingAttachment == null) {
            localState.update { it.copy(pendingAttachment = retryAttachment) }
        }
        sendPrompt(overrideText = retryText, context = context)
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

    fun sendPrompt(overrideText: String? = null, context: Context? = null) {
        val text = (overrideText ?: localState.value.input).trim()
        val attachment = localState.value.pendingAttachment
        if ((text.isEmpty() && attachment == null) || localState.value.isStreaming) return

        // Auto-detect natural Image/Video requests directly inside Chat (no separate mode tabs!)
        val hasImageRef = attachment?.mimeType?.startsWith("image/") == true
        val detectedMediaIntent = ChatMediaIntentDetector.detect(text, hasImageAttachment = hasImageRef)
        if (detectedMediaIntent != MediaIntent.NONE) {
            if (context == null) {
                localState.update { it.copy(errorBanner = "Media save karne ke liye app context unavailable hai.") }
                return
            }
            sendMediaPrompt(
                context = context,
                prompt = text,
                attachment = attachment,
                intent = detectedMediaIntent,
                clearInput = overrideText == null
            )
            return
        }

        viewModelScope.launch {
            val prefs = prefsRepo.getSnapshot()
            val apiKey = llmRouter.resolveExecutionKey(prefs, apiKeyStore)
            val isDirectExternalAiHandoff = attachment == null &&
                taskDispatcher != null &&
                Regex("""\b(chatgpt|chat\s*gpt|gemini\s+app|flow\s+ai)\b""").containsMatchIn(text.lowercase()) &&
                TaskDispatcher.looksLikeActionRequest(text)

            if (apiKey.isBlank() && !isDirectExternalAiHandoff) {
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

            // Unified Chat hook for in-app updates (shares the exact same AppUpdateManager state)
            if (attachment == null && appUpdateManager != null && looksLikeUpdateQuery(text)) {
                localState.update {
                    it.copy(
                        input = if (overrideText == null) "" else it.input,
                        pendingAttachment = null,
                        errorBanner = null
                    )
                }
                val current = appUpdateManager.state.value
                val needsWait = current is UpdateUiState.Idle ||
                    current is UpdateUiState.UpToDate ||
                    current is UpdateUiState.Error ||
                    current is UpdateUiState.Checking
                if (needsWait) {
                    appUpdateManager.checkForUpdate(manual = true)
                    withTimeoutOrNull(18_000L) {
                        appUpdateManager.state.first { st ->
                            st !is UpdateUiState.Idle && st !is UpdateUiState.Checking
                        }
                    }
                }
                val summary = appUpdateManager.formatChatSummary()
                chatRepo.addMessage(
                    sessionId = sessionId,
                    role = "model",
                    content = summary,
                    modelUsed = "LYRA Updater"
                )
                LyraLiveService.syncBackgroundMessage("model", summary)
                return@launch
            }

            // Route obvious executable phone/Termux/web actions without killing active dev jobs.
            val devRunning = codingAssistant?.state?.value?.running == true
            val shouldDispatchAction = localState.value.agentToolsEnabled &&
                attachment == null &&
                taskDispatcher != null &&
                TaskDispatcher.looksLikeActionRequest(text)

            if (shouldDispatchAction) {
                localState.update {
                    it.copy(
                        input = if (overrideText == null) "" else it.input,
                        pendingAttachment = null,
                        errorBanner = null,
                        devPanelExpanded = true
                    )
                }
                val note = if (devRunning) {
                    "Current dev job background me chal raha hai — naya action queue/parallel start kar rahi hoon: \"$text\"."
                } else {
                    "Action task shuru kar rahi hoon: \"$text\". Live progress upar panel aur result yahin update hoga."
                }
                chatRepo.addMessage(
                    sessionId = sessionId,
                    role = "model",
                    content = note,
                    modelUsed = "LYRA Agent"
                )
                // Never kill an active coding/dev job when dispatching a follow-up action!
                taskDispatcher.dispatch(text, cancelExisting = !devRunning)
                if (prefs.autoRememberAfterChat) {
                    extractAndSaveFactsAsync(text, "", prefs, apiKey)
                }
                return@launch
            }

            // Always use fast direct text streaming for Chat messages (even while Live Voice is connected).
            // Completed user + assistant turns are silently synced into the active Live session & shared memory.
            latestAttachmentInSession = attachment
            localState.update {
                it.copy(
                    input = if (overrideText == null) "" else it.input,
                    pendingAttachment = null,
                    isStreaming = true,
                    streamingBuffer = "",
                    streamStatusNote = null,
                    errorBanner = null,
                    canRetry = false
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

            val systemPrompt = unifiedBrain?.buildSystemPrompt(
                prefs = prefs,
                query = text,
                sessionId = sessionId,
                forVoice = false
            ) ?: buildString {
                val memoryBlock = memoryStore.buildRelevantMemoryContext(text)
                val liveDevContext = codingAssistant?.buildLiveContextForChat().orEmpty()
                val unifiedBlock = unifiedMemory?.buildUnifiedContext(
                    query = text,
                    activeProject = codingAssistant?.state?.value?.activeProject.orEmpty(),
                    activeSessionId = sessionId
                ).orEmpty()
                appendLine(prefs.persona)
                appendLine(prefs.language.instruction)
                appendLine(prefs.voicePreset.stylePrompt)
                if (prefs.userName.isNotBlank()) appendLine("The user's name is ${prefs.userName}.")
                if (liveDevContext.isNotBlank()) {
                    appendLine()
                    appendLine(liveDevContext)
                    appendLine("Use the live dev engine context above to answer questions about active builds, files, progress, errors, or APKs accurately. Never invent file names, progress, or fake command output.")
                }
                if (unifiedBlock.isNotBlank()) {
                    appendLine()
                    appendLine(unifiedBlock)
                } else if (memoryBlock.isNotBlank()) {
                    appendLine()
                    appendLine(memoryBlock)
                }
            }.trim()

            val initialModelLabel = if (prefs.activeProvider == LlmProviderType.GEMINI) {
                prefs.modelFor(prefs.activeProvider)
            } else {
                "${prefs.activeProvider.label} · ${prefs.modelFor(prefs.activeProvider)}"
            }
            activeReplyModelLabel = initialModelLabel
            val replyBuffer = StringBuilder()
            localState.update { it.copy(streamingModelLabel = initialModelLabel) }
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
                        is StreamEvent.ModelSelected -> {
                            activeReplyModelLabel = event.modelId
                            localState.update { it.copy(streamingModelLabel = event.modelId) }
                        }
                        is StreamEvent.Delta -> {
                            replyBuffer.append(event.text)
                            localState.update {
                                it.copy(streamingBuffer = replyBuffer.toString(), streamStatusNote = null)
                            }
                        }
                        is StreamEvent.Status -> {
                            localState.update { it.copy(streamStatusNote = event.message) }
                        }
                        is StreamEvent.Error -> {
                            lastFailedPrompt = text
                            chatRepo.addMessage(
                                sessionId = sessionId,
                                role = "model",
                                content = event.message,
                                modelUsed = activeReplyModelLabel,
                                isError = true
                            )
                            localState.update {
                                it.copy(
                                    isStreaming = false,
                                    streamingBuffer = "",
                                    streamingModelLabel = null,
                                    streamStatusNote = null,
                                    errorBanner = event.message,
                                    canRetry = text.isNotBlank()
                                )
                            }
                        }
                        StreamEvent.Done -> {
                            lastFailedPrompt = null
                            val finalText = replyBuffer.toString().ifBlank { "Mujhe koi jawab nahi mila. Dobara poochho." }
                            chatRepo.addMessage(
                                sessionId = sessionId,
                                role = "model",
                                content = finalText,
                                modelUsed = activeReplyModelLabel
                            )
                            // Keep any active Live session context silently synchronized with this REST chat turn
                            LyraLiveService.syncBackgroundMessage("user", text)
                            LyraLiveService.syncBackgroundMessage("model", finalText)
                            localState.update {
                                it.copy(
                                    isStreaming = false,
                                    streamingBuffer = "",
                                    streamingModelLabel = null,
                                    streamStatusNote = null,
                                    canRetry = false
                                )
                            }
                            if (prefs.autoRememberAfterChat && text.length >= 12) {
                                extractAndSaveFactsAsync(text, finalText, prefs, apiKey)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun sendMediaPrompt(
        context: Context,
        prompt: String,
        attachment: SelectedAttachment?,
        intent: MediaIntent,
        clearInput: Boolean
    ) {
        streamingJob?.cancel()
        streamingJob = viewModelScope.launch {
            val geminiKey = apiKeyStore.getGeminiKey().orEmpty()
            val hasLocal = intent == MediaIntent.IMAGE && mediaRouter.hasLocalImageProvider()
            if (geminiKey.isBlank() && !hasLocal) {
                localState.update {
                    it.copy(
                        errorBanner = "Image/Video ke liye Voice engine me Google Gemini API key save karo (ya baad me Local Image Model add karo)."
                    )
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
            val refImage = attachment?.takeIf { it.mimeType.startsWith("image/") && !it.llmAttachment.base64Data.isNullOrBlank() }

            chatRepo.addMessage(
                sessionId = sessionId,
                role = "user",
                content = prompt,
                attachmentName = refImage?.name,
                attachmentMime = refImage?.mimeType,
                attachmentUri = refImage?.uri
            )
            if (isFirstUserMsg) {
                chatRepo.updateSessionTitleIfFirst(sessionId, prompt)
            }

            val providerLabel = if (intent == MediaIntent.IMAGE) {
                mediaRouter.activeImageProviderLabel()
            } else {
                mediaRouter.activeVideoProviderLabel()
            }

            localState.update {
                it.copy(
                    input = if (clearInput) "" else it.input,
                    pendingAttachment = null,
                    activeMediaTask = intent,
                    isStreaming = true,
                    streamingBuffer = "",
                    streamingModelLabel = providerLabel,
                    streamStatusNote = if (intent == MediaIntent.IMAGE) {
                        "Image request samajh li — generate kar rahi hoon..."
                    } else {
                        "Video request samajh li — generate kar rahi hoon..."
                    },
                    errorBanner = null,
                    canRetry = false
                )
            }
            prefsRepo.incrementUsage()

            if (intent == MediaIntent.IMAGE) {
                val res = mediaRouter.generateImage(
                    apiKey = geminiKey,
                    prompt = prompt,
                    referenceImageBase64 = refImage?.llmAttachment?.base64Data,
                    referenceImageMime = refImage?.llmAttachment?.mimeType,
                    onStatus = { status ->
                        localState.update { it.copy(streamStatusNote = status) }
                    }
                )
                res.fold(
                    onSuccess = { img ->
                        lastFailedPrompt = null
                        lastFailedAttachment = null
                        val (file, fileName) = MediaStorageHelper.saveGeneratedToCache(
                            context = context.applicationContext,
                            bytes = img.bytes,
                            mimeType = img.mimeType,
                            isVideo = false
                        )
                        val body = img.caption.ifBlank { "Image taiyaar hai! Tap karke fullscreen dekho ya save/share karo." }
                        chatRepo.addMessage(
                            sessionId = sessionId,
                            role = "model",
                            content = body,
                            attachmentName = fileName,
                            attachmentMime = img.mimeType,
                            attachmentUri = Uri.fromFile(file).toString(),
                            modelUsed = img.modelUsed
                        )
                        localState.update {
                            it.copy(
                                activeMediaTask = MediaIntent.NONE,
                                isStreaming = false,
                                streamingBuffer = "",
                                streamingModelLabel = null,
                                streamStatusNote = null
                            )
                        }
                    },
                    onFailure = { err ->
                        lastFailedPrompt = prompt
                        lastFailedAttachment = refImage
                        val msg = err.message ?: "Image generate nahi ho paayi."
                        chatRepo.addMessage(
                            sessionId = sessionId,
                            role = "model",
                            content = msg,
                            modelUsed = providerLabel,
                            isError = true
                        )
                        localState.update {
                            it.copy(
                                activeMediaTask = MediaIntent.NONE,
                                isStreaming = false,
                                streamingBuffer = "",
                                streamingModelLabel = null,
                                streamStatusNote = null,
                                errorBanner = msg,
                                canRetry = true
                            )
                        }
                    }
                )
            } else {
                val res = mediaRouter.generateVideo(
                    apiKey = geminiKey,
                    prompt = prompt,
                    referenceImageBase64 = refImage?.llmAttachment?.base64Data,
                    referenceImageMime = refImage?.llmAttachment?.mimeType,
                    onStatus = { status ->
                        localState.update { it.copy(streamStatusNote = status) }
                    }
                )
                res.fold(
                    onSuccess = { vid ->
                        lastFailedPrompt = null
                        lastFailedAttachment = null
                        val (file, fileName) = MediaStorageHelper.saveGeneratedToCache(
                            context = context.applicationContext,
                            bytes = vid.bytes,
                            mimeType = vid.mimeType,
                            isVideo = true
                        )
                        chatRepo.addMessage(
                            sessionId = sessionId,
                            role = "model",
                            content = "Video taiyaar hai! Play dabao, ya Gallery me save/share karo.",
                            attachmentName = fileName,
                            attachmentMime = vid.mimeType,
                            attachmentUri = Uri.fromFile(file).toString(),
                            modelUsed = vid.modelUsed
                        )
                        localState.update {
                            it.copy(
                                activeMediaTask = MediaIntent.NONE,
                                isStreaming = false,
                                streamingBuffer = "",
                                streamingModelLabel = null,
                                streamStatusNote = null
                            )
                        }
                    },
                    onFailure = { err ->
                        lastFailedPrompt = prompt
                        lastFailedAttachment = refImage
                        val msg = err.message ?: "Video generate nahi ho paaya."
                        chatRepo.addMessage(
                            sessionId = sessionId,
                            role = "model",
                            content = msg,
                            modelUsed = providerLabel,
                            isError = true
                        )
                        localState.update {
                            it.copy(
                                activeMediaTask = MediaIntent.NONE,
                                isStreaming = false,
                                streamingBuffer = "",
                                streamingModelLabel = null,
                                streamStatusNote = null,
                                errorBanner = msg,
                                canRetry = true
                            )
                        }
                    }
                )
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
        val modelUsed = activeReplyModelLabel
        val sessionId = activeSessionIdFlow.value
        localState.update {
            it.copy(
                activeMediaTask = MediaIntent.NONE,
                isStreaming = false,
                streamingBuffer = "",
                streamingModelLabel = null,
                streamStatusNote = null
            )
        }
        if (partial.isNotEmpty() && sessionId > 0L) {
            viewModelScope.launch {
                chatRepo.addMessage(sessionId = sessionId, role = "model", content = partial, modelUsed = modelUsed)
            }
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
        viewModelScope.launch {
            val sid = chatRepo.createNewSession("Nayi baat")
            activeSessionIdFlow.value = sid
            chatRepo.setActiveSession(sid)
            unifiedMemory?.updateShortTerm(activeSessionId = sid, currentGoal = "", activeTaskStatus = "New session")
        }
    }

    fun selectSession(sessionId: Long) {
        stopStreaming()
        activeSessionIdFlow.value = sessionId
        chatRepo.setActiveSession(sessionId)
        unifiedMemory?.updateShortTerm(activeSessionId = sessionId)
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch {
            chatRepo.deleteSession(sessionId)
            if (activeSessionIdFlow.value == sessionId) {
                activeSessionIdFlow.value = chatRepo.getOrCreateActiveSession()
            }
        }
    }

    fun renameSession(sessionId: Long, newTitle: String) {
        viewModelScope.launch {
            chatRepo.renameSession(sessionId, newTitle)
            localState.update { it.copy(actionToast = "Session rename ho gaya.") }
        }
    }

    fun branchFromMessage(messageId: Long) {
        val sourceId = activeSessionIdFlow.value
        if (sourceId <= 0L) return
        stopStreaming()
        viewModelScope.launch {
            val newId = chatRepo.branchFromMessage(sourceId, messageId)
            activeSessionIdFlow.value = newId
            chatRepo.setActiveSession(newId)
            unifiedMemory?.updateShortTerm(activeSessionId = newId, currentGoal = "", activeTaskStatus = "Branched chat")
            localState.update { it.copy(actionToast = "Nayi branch ban gayi! Yahan se continue karo.") }
        }
    }

    fun branchSession(sessionId: Long) {
        if (sessionId <= 0L) return
        stopStreaming()
        viewModelScope.launch {
            val newId = chatRepo.branchFromMessage(sessionId, null)
            activeSessionIdFlow.value = newId
            chatRepo.setActiveSession(newId)
            unifiedMemory?.updateShortTerm(activeSessionId = newId, currentGoal = "", activeTaskStatus = "Branched chat")
            localState.update { it.copy(actionToast = "Session branch ready hai!") }
        }
    }

    private fun looksLikeUpdateQuery(text: String): Boolean {
        val lower = text.lowercase()
        val hasUpdateWord = lower.contains("update") || lower.contains("version")
        val hasAppIntent = lower.contains("check") ||
            lower.contains("naya") ||
            lower.contains("latest") ||
            lower.contains("new ") ||
            lower.contains("aaya") ||
            lower.contains("available") ||
            lower.contains("app ") ||
            lower.contains("lyra")
        return hasUpdateWord && hasAppIntent && text.length <= 80
    }
}
