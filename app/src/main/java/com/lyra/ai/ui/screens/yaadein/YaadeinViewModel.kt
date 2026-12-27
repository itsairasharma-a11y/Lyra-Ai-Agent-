package com.lyra.ai.ui.screens.yaadein

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.ai.core.data.MemoryCategory
import com.lyra.ai.core.data.MemoryItem
import com.lyra.ai.core.data.MemoryStore
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.RoutineStore
import com.lyra.ai.core.data.SavedRoutineItem
import com.lyra.ai.core.tools.TaskDispatcher
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class YaadeinUiState(
    val profileItems: List<MemoryItem> = emptyList(),
    val memoryItems: List<MemoryItem> = emptyList(),
    val routines: List<SavedRoutineItem> = emptyList(),
    val autoRememberAfterChat: Boolean = true,
    val decryptionFailedCount: Int = 0
)

class YaadeinViewModel(
    private val memoryStore: MemoryStore,
    private val routineStore: RoutineStore,
    private val prefsRepo: PreferencesRepository,
    private val taskDispatcher: TaskDispatcher
) : ViewModel() {

    val uiState: StateFlow<YaadeinUiState> = combine(
        memoryStore.memoriesFlow,
        routineStore.routinesFlow,
        prefsRepo.prefsFlow,
        memoryStore.decryptionFailedCount
    ) { all, routines, prefs, failedCount ->
        YaadeinUiState(
            profileItems = all.filter { it.category == MemoryCategory.PROFILE },
            memoryItems = all.filter { it.category != MemoryCategory.PROFILE },
            routines = routines,
            autoRememberAfterChat = prefs.autoRememberAfterChat,
            decryptionFailedCount = failedCount
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = YaadeinUiState()
    )

    fun setAutoRemember(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoRememberAfterChat(enabled) }
    }

    fun addRoutine(title: String, rawSteps: String) {
        val steps = rawSteps.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (title.isBlank() || steps.isEmpty()) return
        viewModelScope.launch { routineStore.saveRoutine(title, steps) }
    }

    fun runRoutine(routine: SavedRoutineItem) {
        viewModelScope.launch {
            routineStore.markRun(routine.id)
            taskDispatcher.dispatch(routine.steps.joinToString("; "))
        }
    }

    fun deleteRoutine(id: Long) {
        viewModelScope.launch { routineStore.deleteRoutine(id) }
    }

    fun addMemory(category: MemoryCategory, text: String) {
        viewModelScope.launch { memoryStore.addMemory(category, text) }
    }

    fun updateMemory(item: MemoryItem, newText: String, newCategory: MemoryCategory) {
        viewModelScope.launch {
            memoryStore.updateMemory(
                id = item.id,
                category = newCategory,
                text = newText,
                createdAt = item.createdAt
            )
        }
    }

    fun deleteMemory(id: Long) {
        viewModelScope.launch { memoryStore.deleteMemory(id) }
    }
}
