package com.lyra.ai.core.tools

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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

data class TaskBatchEvent(
    val goal: String,
    val summary: String,
    val allOk: Boolean
)

/**
 * Multi-task execution engine:
 * - Runs independent BACKGROUND tasks in parallel
 * - Serializes FOREGROUND_UI tasks with a single Mutex
 * - Honors dependsOn through TaskContext AND skips dependents when a dependency fails
 * - Emits batchCompletionEvents for Live Voice & Chat feedback loops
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

    private val _batchCompletionEvents = MutableSharedFlow<TaskBatchEvent>(extraBufferCapacity = 8)
    val batchCompletionEvents: SharedFlow<TaskBatchEvent> = _batchCompletionEvents.asSharedFlow()

    private var activeBatchJob: Job? = null

    fun dispatch(userRequest: String, cancelExisting: Boolean = true) {
        val clean = userRequest.trim()
        if (clean.isEmpty()) return

        if (cancelExisting) {
            stopAll()
        }
        _lastGoal.value = clean
        _isRunning.value = true
        val initialItem = TaskItemUiState(
            id = if (cancelExisting) "planning" else "planning_${System.currentTimeMillis() % 10000}",
            title = "Planning sub-tasks...",
            mode = ExecutionMode.BACKGROUND,
            status = SubTaskStatus.RUNNING,
            summary = clean.take(60)
        )
        _tasks.value = if (cancelExisting) listOf(initialItem) else (_tasks.value + initialItem)

        val prevJob = if (cancelExisting) null else activeBatchJob
        activeBatchJob = scope.launch {
            var completedResults: List<ToolResult> = emptyList()
            try {
                prevJob?.join()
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
                        // Wait for dependencies and fail-fast if any dependency failed
                        val failedDep = task.dependsOn.firstNotNullOfOrNull { depId ->
                            val depRes = deferreds[depId]?.await()
                            if (depRes != null && !depRes.ok) depId to depRes.summary else null
                        }
                        if (failedDep != null) {
                            val skipMsg = "Skipped: dependency '${failedDep.first}' fail hua (${failedDep.second.take(80)})"
                            updateTask(task.id) {
                                it.copy(status = SubTaskStatus.FAILED, activeTool = null, summary = skipMsg)
                            }
                            return@async ToolResult(false, skipMsg)
                        }
                        val depContext = context.snapshotForDependencies(task.dependsOn)
                        runSingleTask(task, depContext, context)
                    }
                    deferreds[task.id] = jobDeferred
                }

                completedResults = deferreds.values.map { it.await() }
                val allOk = completedResults.isNotEmpty() && completedResults.all { it.ok }
                val summary = _tasks.value.joinToString(" | ") { "${it.title}: ${it.summary.take(90)}" }
                _batchCompletionEvents.tryEmit(TaskBatchEvent(goal = clean, summary = summary, allOk = allOk))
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

    companion object {
        /**
         * Pure-JVM helper determining whether a natural chat prompt asks for an executable phone/Termux/web action.
         */
        fun looksLikeActionRequest(text: String): Boolean {
            val lower = text.trim().lowercase()
            if (lower.length < 4) return false

            // Never hijack natural image/video generation prompts (e.g. "ek photo banao app ka logo ki")
            if (com.lyra.ai.core.llm.ChatMediaIntentDetector.detect(text) != com.lyra.ai.core.llm.MediaIntent.NONE) {
                return false
            }

            val strongImperatives = listOf(
                Regex("""\b(set (an? )?(alarm|timer)|alarm laga|timer laga)\b"""),
                Regex("""\b(call|dial)\s+[a-z0-9+]"""),
                Regex("""\b(send (an? )?(sms|email|mail)|sms bhej|mail bhej|email bhej)\b"""),
                Regex("""\b(open|kholo|launch)\s+[a-z0-9]"""),
                Regex("""\b(turn (on|off)|enable|disable)\s+(torch|flashlight|wifi|bluetooth|touch guard)\b"""),
                Regex("""\b(play music|gaana bajao|play song|next song|pause music)\b"""),
                Regex("""\b(remember that|yaad rakh|yaad rakho|save to journal|diary me likh)\b"""),
                Regex("""\b(run command|execute|pkg install|pip install|npm install|search web|google search)\b"""),
                Regex("""\b(create|build)\s+(an?\s+)?([a-z0-9_-]+\s+){0,2}(app|apk|project|website|script|api)\b"""),
                Regex("""\b(app banao|website banao|apk banao|bana do)\b"""),
                Regex("""\b(ask|pu[cs]ho|send to|bhejo|use|via|in|on)\s+(chatgpt|chat\s*gpt|gemini(\s+app)?|flow(\s+ai)?)\b"""),
                Regex("""\b(chatgpt|chat\s*gpt|gemini\s+app|flow\s+ai)\s+(pe|par|me|mein|se|ko|prompt|in|on)\b"""),
                Regex("""\b(add (a )?(todo|task|event|meeting)|(show|my|mera|check|get)\s+(todo|task)s?(\s+list)?|todo (add|complete|done)|expense (log|add|summary)|kharch[ae]? (likh|add|batao|summary)|habit (check ?in|streak|list))\b"""),
                Regex("""\b(good night|focus mode|study mode|morning briefing)\b"""),
                Regex("""\b(navigate to|directions to|maps me|rasta dikhao)\b"""),
                Regex("""\b(weather (in|of|at|for)|mausam|aaj ka mausam)\b"""),
                Regex("""\b(translate|anuvad|rewrite|summarize notes|quiz banao|flashcards? banao)\b""")
            )
            if (strongImperatives.any { it.containsMatchIn(lower) }) return true

            val informationalPrefixes = listOf(
                "what is ", "what are ", "what's ", "whats ", "who is ", "where is ", "when is ",
                "which file", "which files", "which tool", "which agent", "what file", "what files",
                "what happened", "what error", "why is ", "why does ", "why did ", "how does ",
                "how do ", "how to ", "explain ", "define ", "difference between ", "tell me about ",
                "status", "progress", "update", "kya hai", "kaunsi file", "kaun si file", "kya chal raha",
                "kaise ", "kyu ", "kyun ", "batao kya", "samjhao "
            )
            if (informationalPrefixes.any { lower.startsWith(it) }) return false
            if (lower.endsWith("?")) {
                val explicitActionWithQ = Regex("""\b(can you|please|zara)\s+(set|open|call|send|play|run|search|remember|ask|check|add|log|translate|summarize)\b""")
                if (!explicitActionWithQ.containsMatchIn(lower)) return false
            }

            val patterns = listOf(
                Regex("""\b(alarm|timer|torch|flashlight|vibrate|volume|battery status|my location|clipboard)\b"""),
                Regex("""\b(open|kholo|launch|chala|chalao|run|execute|install|build|banao|fix bug)\b"""),
                Regex("""\b(termux|shizuku|search web|google search|play music|gaana bajao|pause|next song)\b"""),
                Regex("""\b(remember|yaad rakh|yaad rakho|touch guard)\b"""),
                Regex("""\b(chatgpt|gemini app|flow ai|todo|expense|kharch|habit|streak|calendar|weather|mausam|maps|directions|translate|rewrite|summarize|quiz|flashcards?)\b"""),
                Regex("""\b(good night|focus mode|study mode|morning briefing)\b""")
            )
            return patterns.any { it.containsMatchIn(lower) }
        }
    }
}
