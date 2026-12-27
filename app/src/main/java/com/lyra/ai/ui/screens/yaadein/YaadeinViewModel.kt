package com.lyra.ai.ui.screens.yaadein

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.ai.core.data.ChatRepository
import com.lyra.ai.core.data.MemoryCategory
import com.lyra.ai.core.data.MemoryItem
import com.lyra.ai.core.data.MemoryLayer
import com.lyra.ai.core.data.MemoryStore
import com.lyra.ai.core.data.MemoryUsageStats
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.ProjectMemoryEntry
import com.lyra.ai.core.data.RoutineStore
import com.lyra.ai.core.data.SavedRoutineItem
import com.lyra.ai.core.data.ShortTermSnapshot
import com.lyra.ai.core.data.UnifiedMemoryEngine
import com.lyra.ai.core.data.db.ChatSessionEntity
import com.lyra.ai.core.data.db.TermuxLogEntity
import com.lyra.ai.core.tools.TaskDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class YaadeinUiState(
    val profileItems: List<MemoryItem> = emptyList(),
    val memoryItems: List<MemoryItem> = emptyList(),
    val routines: List<SavedRoutineItem> = emptyList(),
    val autoRememberAfterChat: Boolean = true,
    val decryptionFailedCount: Int = 0,
    val selectedLayer: MemoryLayer? = null, // null = All
    val searchQuery: String = "",
    val shortTerm: ShortTermSnapshot = ShortTermSnapshot(),
    val sessions: List<ChatSessionEntity> = emptyList(),
    val projectEntries: List<ProjectMemoryEntry> = emptyList(),
    val executionLogs: List<TermuxLogEntity> = emptyList(),
    val usageStats: MemoryUsageStats? = null,
    val statusBanner: String? = null
)

class YaadeinViewModel(
    private val memoryStore: MemoryStore,
    private val routineStore: RoutineStore,
    private val prefsRepo: PreferencesRepository,
    private val taskDispatcher: TaskDispatcher,
    private val unifiedMemory: UnifiedMemoryEngine? = null,
    private val chatRepo: ChatRepository? = null
) : ViewModel() {

    private val localFilter = MutableStateFlow(Pair<MemoryLayer?, String>(null, ""))
    private val statusBanner = MutableStateFlow<String?>(null)

    private val baseFlow = combine(
        memoryStore.memoriesFlow,
        routineStore.routinesFlow,
        prefsRepo.prefsFlow,
        memoryStore.decryptionFailedCount
    ) { all, routines, prefs, failedCount ->
        Quad(all, routines, prefs.autoRememberAfterChat, failedCount)
    }

    private val extendedFlow = combine(
        unifiedMemory?.shortTerm ?: flowOf(ShortTermSnapshot()),
        chatRepo?.sessionsFlow ?: flowOf(emptyList()),
        unifiedMemory?.projectEntries ?: flowOf(emptyList()),
        unifiedMemory?.executionLogsFlow ?: flowOf(emptyList())
    ) { st, sessions, projects, logs ->
        ExtQuad(st, sessions, projects, logs)
    }

    val uiState: StateFlow<YaadeinUiState> = combine(
        baseFlow,
        extendedFlow,
        localFilter,
        statusBanner
    ) { base, ext, filter, banner ->
        val (layer, rawQuery) = filter
        val q = rawQuery.trim().lowercase()
        val match: (String) -> Boolean = { text -> q.isEmpty() || q in text.lowercase() }

        val stats = MemoryUsageStats(
            shortTermActive = ext.shortTerm.currentGoal.isNotBlank() || ext.shortTerm.activeProject.isNotBlank(),
            sessionCount = ext.sessions.size,
            longTermCount = base.all.size,
            projectEntryCount = ext.projects.size,
            projectCount = ext.projects.map { it.project }.distinct().size,
            executionLogCount = ext.logs.size,
            devJobCount = 0
        )

        YaadeinUiState(
            profileItems = base.all.filter { it.category == MemoryCategory.PROFILE && match(it.content) },
            memoryItems = base.all.filter { it.category != MemoryCategory.PROFILE && match(it.content) },
            routines = base.routines.filter { match(it.title) || it.steps.any(match) },
            autoRememberAfterChat = base.autoRemember,
            decryptionFailedCount = base.failedCount,
            selectedLayer = layer,
            searchQuery = rawQuery,
            shortTerm = ext.shortTerm,
            sessions = ext.sessions.filter { match(it.title) },
            projectEntries = ext.projects.filter { match("${it.project} ${it.kind} ${it.content}") },
            executionLogs = ext.logs.filter { match("${it.command} ${it.stdout} ${it.stderr}") },
            usageStats = stats,
            statusBanner = banner
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = YaadeinUiState()
    )

    private data class Quad(
        val all: List<MemoryItem>,
        val routines: List<SavedRoutineItem>,
        val autoRemember: Boolean,
        val failedCount: Int
    )

    private data class ExtQuad(
        val shortTerm: ShortTermSnapshot,
        val sessions: List<ChatSessionEntity>,
        val projects: List<ProjectMemoryEntry>,
        val logs: List<TermuxLogEntity>
    )

    fun selectLayer(layer: MemoryLayer?) {
        localFilter.update { it.copy(first = layer) }
    }

    fun updateSearch(query: String) {
        localFilter.update { it.copy(second = query) }
    }

    fun dismissBanner() {
        statusBanner.value = null
    }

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
            taskDispatcher.dispatch(routine.steps.joinToString("; "), cancelExisting = false)
        }
    }

    fun deleteRoutine(id: Long) {
        viewModelScope.launch { routineStore.deleteRoutine(id) }
    }

    fun addMemory(category: MemoryCategory, text: String) {
        viewModelScope.launch {
            val id = memoryStore.addMemory(category, text)
            if (id < 0L) {
                statusBanner.value = "Security guard: API key / password / secret ordinary memory me save nahi hota."
            }
        }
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

    fun addProjectMemory(project: String, kind: String, content: String) {
        val saved = unifiedMemory?.addProjectMemory(project = project, content = content, kind = kind)
        statusBanner.value = if (saved != null) {
            "Project memory saved (${saved.project} · ${saved.kind})."
        } else {
            "Save nahi hui — project name/text check karo (secrets allowed nahi hain)."
        }
    }

    fun deleteProjectMemory(id: String) {
        unifiedMemory?.deleteProjectMemory(id)
    }

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch { chatRepo?.deleteSession(sessionId) }
    }

    fun clearExecutionLogs() {
        viewModelScope.launch {
            unifiedMemory?.clearExecutionLogs()
            statusBanner.value = "Execution history cleared."
        }
    }

    suspend fun buildExportBackupJson(): String? {
        return runCatching {
            unifiedMemory?.exportFullBackupJson() ?: chatRepo?.exportBackupJson()
        }.getOrElse {
            statusBanner.value = "Export failed: ${it.message}"
            null
        }
    }

    fun importBackupJson(jsonText: String) {
        viewModelScope.launch {
            runCatching {
                val res = unifiedMemory?.importFullBackupJson(jsonText)
                if (res != null) {
                    statusBanner.value = "Restored: ${res.first} messages, ${res.second} memories, ${res.third} project notes."
                } else {
                    val pair = chatRepo?.importBackupJson(jsonText)
                    statusBanner.value = pair?.let { "Restored: ${it.first} messages, ${it.second} memories." }
                }
            }.onFailure { err ->
                statusBanner.value = "Import failed: ${err.message}"
            }
        }
    }
}
