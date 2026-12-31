package com.lyra.ai.core.brain

import com.lyra.ai.core.coding.CodingAssistant
import com.lyra.ai.core.data.ChatRepository
import com.lyra.ai.core.data.MemoryCategory
import com.lyra.ai.core.data.MemoryStore
import com.lyra.ai.core.data.UnifiedMemoryEngine
import com.lyra.ai.core.data.UserPrefs
import com.lyra.ai.core.tools.TaskDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class BrainChannel(val label: String) {
    IDLE("Ready"),
    TEXT("Text Chat"),
    LIVE_VOICE("Live Voice"),
    SYNCED_DUAL("Unified (Text + Live)")
}

data class UnifiedBrainState(
    val activeSessionId: Long = -1L,
    val channel: BrainChannel = BrainChannel.IDLE,
    val liveConnected: Boolean = false,
    val activeModelId: String = "",
    val lastConnectRttMs: Long = 0L,
    val liveUserPartial: String = "",
    val liveModelPartial: String = "",
    val lastSyncEvent: String = ""
)

/**
 * Single central brain shared identically by BOTH Gemini Chat and Gemini Live Voice.
 * - One system prompt builder (persona, language, 5-layer memory, live dev context, tool rules)
 * - One shared active chat session ID + live streaming transcript state for instant UI sync
 * - One shared action/memory execution surface (TaskDispatcher + MemoryStore)
 */
class LyraUnifiedBrain(
    private val chatRepo: ChatRepository,
    private val memoryStore: MemoryStore,
    private val unifiedMemory: UnifiedMemoryEngine,
    private val codingAssistant: CodingAssistant,
    private val taskDispatcher: TaskDispatcher
) {
    private val _state = MutableStateFlow(UnifiedBrainState())
    val state: StateFlow<UnifiedBrainState> = _state.asStateFlow()

    suspend fun ensureActiveSessionId(): Long {
        val sid = chatRepo.getOrCreateActiveSession()
        _state.update { it.copy(activeSessionId = sid) }
        return sid
    }

    fun onSessionChanged(sessionId: Long) {
        if (sessionId <= 0L) return
        chatRepo.setActiveSession(sessionId)
        unifiedMemory.updateShortTerm(activeSessionId = sessionId)
        _state.update { it.copy(activeSessionId = sessionId) }
    }

    fun onLiveConnected(modelId: String, rttMs: Long) {
        _state.update {
            it.copy(
                liveConnected = true,
                activeModelId = modelId,
                lastConnectRttMs = rttMs,
                channel = BrainChannel.SYNCED_DUAL,
                lastSyncEvent = "Live synced ($modelId · ${rttMs}ms)"
            )
        }
    }

    fun onLiveDisconnected() {
        _state.update {
            it.copy(
                liveConnected = false,
                liveUserPartial = "",
                liveModelPartial = "",
                channel = if (it.activeSessionId > 0L) BrainChannel.TEXT else BrainChannel.IDLE
            )
        }
    }

    fun updateLiveUserPartial(text: String) {
        _state.update { it.copy(liveUserPartial = text.takeLast(240)) }
    }

    fun updateLiveModelPartial(text: String) {
        _state.update { it.copy(liveModelPartial = text.takeLast(320)) }
    }

    fun clearLivePartials() {
        _state.update { it.copy(liveUserPartial = "", liveModelPartial = "") }
    }

    /**
     * Single source of truth for system instructions used by BOTH Gemini Text Chat and Gemini Live.
     * `forVoice = true` adds concise spoken pacing rules without splitting context or memory.
     */
    suspend fun buildSystemPrompt(
        prefs: UserPrefs,
        query: String,
        sessionId: Long,
        forVoice: Boolean
    ): String {
        val activeProject = codingAssistant.state.value.activeProject
        val unifiedBlock = unifiedMemory.buildUnifiedContext(
            query = query,
            activeProject = activeProject,
            activeSessionId = sessionId
        )
        val liveDevContext = codingAssistant.buildLiveContextForChat()
        val speedNote = if (forVoice) {
            when {
                prefs.speakingSpeed <= 0.85f -> "Speak at a slightly slower, relaxed pace."
                prefs.speakingSpeed >= 1.2f -> "Speak briskly and energetically at a slightly faster pace."
                else -> ""
            }
        } else ""

        return composeSystemPrompt(
            persona = prefs.persona,
            languageInstruction = prefs.language.instruction,
            presetPrompt = prefs.voicePreset.stylePrompt,
            voiceStylePrompt = if (forVoice) prefs.voiceStyle.prompt else "",
            speedNote = speedNote,
            userName = prefs.userName,
            liveDevContext = liveDevContext,
            unifiedMemoryContext = unifiedBlock,
            forVoice = forVoice
        )
    }

    suspend fun rememberFactFromAnyChannel(rawFact: String): String {
        val clean = rawFact.trim()
        if (clean.length < 3) return "Fact too short."
        val savedId = memoryStore.addMemory(MemoryCategory.FACT, clean)
        _state.update { it.copy(lastSyncEvent = "Saved to unified memory") }
        return if (savedId > 0L) "Remembered: $clean" else "Skipped duplicate or sensitive value."
    }

    fun dispatchGoalFromAnyChannel(goal: String): String {
        val clean = goal.trim()
        if (clean.isEmpty()) return "Empty goal."
        val devRunning = codingAssistant.state.value.running
        taskDispatcher.dispatch(clean, cancelExisting = !devRunning)
        _state.update { it.copy(lastSyncEvent = "Dispatched: ${clean.take(40)}") }
        return if (devRunning) {
            "Dev job is running in background; started parallel task for: $clean"
        } else {
            "Tasks started for: $clean"
        }
    }

    fun getLiveTaskStatus(): String = taskDispatcher.getLiveStatusSummary()

    fun stopAllTasksFromAnyChannel(): String {
        taskDispatcher.stopAll()
        return "All running tasks stopped."
    }

    suspend fun persistVoiceTurn(userSpoken: String, modelSpoken: String, modelId: String? = null) {
        val sid = ensureActiveSessionId()
        if (userSpoken.isNotBlank()) {
            chatRepo.addVoiceTurnIfNew(sid, "user", userSpoken)
        }
        if (modelSpoken.isNotBlank()) {
            val tag = modelId?.trim()?.takeIf { it.isNotBlank() }?.let { "Live · $it" }
            chatRepo.addVoiceTurnIfNew(sid, "model", modelSpoken, modelUsed = tag)
        }
        clearLivePartials()
    }

    companion object {
        /**
         * Pure-JVM prompt composer so unit tests can verify Chat and Live share identical context.
         */
        fun composeSystemPrompt(
            persona: String,
            languageInstruction: String,
            presetPrompt: String,
            voiceStylePrompt: String = "",
            speedNote: String = "",
            userName: String = "",
            liveDevContext: String = "",
            unifiedMemoryContext: String = "",
            forVoice: Boolean
        ): String = buildString {
            appendLine(persona)
            appendLine(languageInstruction)
            appendLine(presetPrompt)
            if (voiceStylePrompt.isNotBlank()) appendLine(voiceStylePrompt)
            if (speedNote.isNotBlank()) appendLine(speedNote)
            if (userName.isNotBlank()) appendLine("The user's name is $userName.")
            appendLine(
                "UNIFIED BRAIN: Text Chat and Gemini Live share this exact conversation, memory, and tool state. Never ask the user to repeat context already listed below."
            )
            if (forVoice) {
                appendLine(
                    "FAST VOICE MODE: Reply immediately and naturally in 1–3 crisp sentences unless the user asks for full detail. Use dispatch_tasks for phone/Termux actions, remember_fact to save durable facts, get_task_status for progress, stop_all_tasks to cancel, and go_to_sleep when user says bye/sleep."
                )
            }
            if (liveDevContext.isNotBlank()) {
                appendLine()
                appendLine(liveDevContext)
                appendLine("Use the live dev engine context above to answer questions about active builds, files, progress, errors, or APKs accurately. Never invent file names, progress, or fake command output.")
            }
            if (unifiedMemoryContext.isNotBlank()) {
                appendLine()
                appendLine(unifiedMemoryContext)
            }
        }.trim()
    }
}
