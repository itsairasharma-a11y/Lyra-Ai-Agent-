package com.lyra.ai.core.tools

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class SubTaskStatus {
    QUEUED,
    RUNNING,
    DONE,
    FAILED,
    CANCELLED
}

data class TaskItemUiState(
    val id: String,
    val title: String,
    val mode: ExecutionMode,
    val status: SubTaskStatus = SubTaskStatus.QUEUED,
    val activeTool: String? = null,
    val summary: String = "Waiting..."
)

/**
 * Multi-task execution engine:
 * - Runs independent BACKGROUND tasks in parallel
 * - Serializes FOREGROUND_UI tasks with a single Mutex
 * - Honors dependsOn through TaskContext
 * - Isolates failures and supports instant stopAll()
 */
class TaskDispatcher(
    private val taskPlanner: TaskPlanner,
    private val orchestrator: AgentOrchestrator,
    private val safetyGate: SafetyGate,
    private val onStopHook: () -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val uiMutex = Mutex()

    private val _tasks = MutableStateFlow<List<TaskItemUiState>>(emptyList())
    val tasks: StateFlow<List<TaskItemUiState>> = _tasks.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _lastGoal = MutableStateFlow("")
    val lastGoal: StateFlow<String> = _lastGoal.asStateFlow()

    private var activeBatchJob: Job? = null

    fun dispatch(userRequest: String) {
        val clean = userRequest.trim()
        if (clean.isEmpty()) return

        stopAll()
        _lastGoal.value = clean
        _isRunning.value = true
        _tasks.value = listOf(
            TaskItemUiState(
                id = "planning",
                title = "Planning sub-tasks...",
                mode = ExecutionMode.BACKGROUND,
                status = SubTaskStatus.RUNNING,
                summary = clean.take(60)
            )
        )

        activeBatchJob = scope.launch {
            try {
                val planned = taskPlanner.plan(clean)
                _tasks.value = planned.map {
                    TaskItemUiState(
                        id = it.id,
                        title = it.title,
                        mode = it.mode,
                        status = SubTaskStatus.QUEUED,
                        summary = if (it.dependsOn.isNotEmpty()) "Waiting for ${it.dependsOn.joinToString()}" else "Ready"
                    )
                }

                val context = TaskContext()
                val deferreds = mutableMapOf<String, Deferred<ToolResult>>()

                planned.forEach { task ->
                    val jobDeferred = async {
                        // Wait for dependencies
                        task.dependsOn.forEach { depId ->
                            deferreds[depId]?.await()
                        }
                        val depContext = context.snapshotForDependencies(task.dependsOn)
                        runSingleTask(task, depContext, context)
                    }
                    deferreds[task.id] = jobDeferred
                }

                deferreds.values.forEach { it.await() }
            } catch (_: CancellationException) {
                _tasks.update { list ->
                    list.map {
                        if (it.status == SubTaskStatus.QUEUED || it.status == SubTaskStatus.RUNNING) {
                            it.copy(status = SubTaskStatus.CANCELLED, activeTool = null, summary = "Stopped by user")
                        } else it
                    }
                }
            } finally {
                _isRunning.value = false
            }
        }
    }

    private suspend fun runSingleTask(
        task: PlannedSubTask,
        depContext: String,
        taskContext: TaskContext
    ): ToolResult {
        updateTask(task.id) { it.copy(status = SubTaskStatus.RUNNING, summary = "Starting...") }

        val execBlock: suspend () -> ToolResult = {
            orchestrator.executeSubTask(
                subTask = task,
                dependencyContext = depContext
            ) { activeTool, summary ->
                updateTask(task.id) { it.copy(activeTool = activeTool, summary = summary) }
            }
        }

        val result = try {
            if (task.mode == ExecutionMode.FOREGROUND_UI) {
                uiMutex.withLock { execBlock() }
            } else {
                execBlock()
            }
        } catch (ce: CancellationException) {
            updateTask(task.id) {
                it.copy(status = SubTaskStatus.CANCELLED, activeTool = null, summary = "Stopped")
            }
            throw ce
        } catch (e: Exception) {
            ToolResult(false, e.message ?: "Unexpected failure")
        }

        taskContext.putOutput(task.id, result.output)
        updateTask(task.id) {
            it.copy(
                status = if (result.ok) SubTaskStatus.DONE else SubTaskStatus.FAILED,
                activeTool = null,
                summary = result.summary
            )
        }
        return result
    }

    private fun updateTask(id: String, transform: (TaskItemUiState) -> TaskItemUiState) {
        _tasks.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    fun getLiveStatusSummary(): String {
        val current = _tasks.value
        if (current.isEmpty()) return "Koi active task nahi hai."
        val done = current.count { it.status == SubTaskStatus.DONE }
        val running = current.count { it.status == SubTaskStatus.RUNNING }
        val failed = current.count { it.status == SubTaskStatus.FAILED }
        return "$done done, $running running, $failed failed (total ${current.size})"
    }

    fun stopAll() {
        onStopHook()
        safetyGate.cancelCurrent()
        activeBatchJob?.cancel()
        activeBatchJob = null
        _isRunning.value = false
        _tasks.update { list ->
            list.map {
                if (it.status == SubTaskStatus.QUEUED || it.status == SubTaskStatus.RUNNING) {
                    it.copy(status = SubTaskStatus.CANCELLED, activeTool = null, summary = "Stopped")
                } else it
            }
        }
    }

    fun clearCompletedTasks() {
        if (!_isRunning.value) {
            _tasks.value = emptyList()
            _lastGoal.value = ""
        }
    }
}
