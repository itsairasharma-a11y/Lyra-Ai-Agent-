package com.lyra.ai.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.ai.core.data.MemoryStore
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.UserPrefs
import com.lyra.ai.core.llm.GeminiClient
import com.lyra.ai.core.llm.LlmProviderType
import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.core.tools.TaskDispatcher
import com.lyra.ai.core.tools.TaskItemUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

data class HomeUiState(
    val userName: String = "",
    val greeting: String = "Good afternoon,",
    val hasActiveKey: Boolean = false,
    val activeProvider: LlmProviderType = LlmProviderType.GEMINI,
    val moodLabel: String = "Shaant",
    val moodNote: String = "Baat karne ke liye taiyaar",
    val selectedModelId: String = GeminiClient.DEFAULT_MODEL,
    val memoryCount: Int = 0,
    val usageToday: Int = 0,
    val messageInput: String = "",
    val tasks: List<TaskItemUiState> = emptyList(),
    val isTaskRunning: Boolean = false,
    val lastTaskGoal: String = ""
)

class HomeViewModel(
    private val prefsRepo: PreferencesRepository,
    private val memoryStore: MemoryStore,
    private val apiKeyStore: ApiKeyStore,
    private val taskDispatcher: TaskDispatcher
) : ViewModel() {

    private val messageInput = MutableStateFlow("")

    val uiState: StateFlow<HomeUiState> = combine(
        prefsRepo.prefsFlow,
        memoryStore.memoriesFlow,
        messageInput,
        combine(taskDispatcher.tasks, taskDispatcher.isRunning) { t, r -> t to r },
        apiKeyStore.keyVersion
    ) { prefs: UserPrefs, memories, draft, taskPair, _ ->
        val (tasks, running) = taskPair
        HomeUiState(
            userName = prefs.userName,
            greeting = timeGreeting(),
            hasActiveKey = apiKeyStore.hasProviderKey(prefs.activeProvider.name),
            activeProvider = prefs.activeProvider,
            moodLabel = prefs.moodLabel,
            moodNote = prefs.moodNote,
            selectedModelId = prefs.modelFor(prefs.activeProvider),
            memoryCount = memories.size,
            usageToday = prefs.usageToday,
            messageInput = draft,
            tasks = tasks,
            isTaskRunning = running,
            lastTaskGoal = taskDispatcher.lastGoal.value
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = HomeUiState(
            greeting = timeGreeting(),
            hasActiveKey = apiKeyStore.hasGeminiKey()
        )
    )

    fun updateDraft(text: String) {
        messageInput.value = text
    }

    fun consumeDraft(): String {
        val text = messageInput.value.trim()
        messageInput.value = ""
        return text
    }

    fun runAsTask() {
        val prompt = consumeDraft()
        if (prompt.isNotBlank()) {
            taskDispatcher.dispatch(prompt)
        }
    }

    fun stopAllTasks() {
        taskDispatcher.stopAll()
    }

    fun clearCompletedTasks() {
        taskDispatcher.clearCompletedTasks()
    }

    fun updateMood(label: String, note: String) {
        viewModelScope.launch {
            prefsRepo.setMood(label, note)
        }
    }

    private fun timeGreeting(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 4..11 -> "Good morning,"
            in 12..16 -> "Good afternoon,"
            in 17..21 -> "Good evening,"
            else -> "Shubh raatri,"
        }
    }
}
