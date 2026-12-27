package com.lyra.ai.core.tools

import com.lyra.ai.core.data.db.ActionLogEntity
import com.lyra.ai.core.data.db.LyraDao
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

data class SafetyApprovalRequest(
    val id: String,
    val toolName: String,
    val mode: ExecutionMode,
    val preview: String,
    val reason: String
)

/**
 * Action gate that pauses every SENSITIVE tool until the user taps Approve or Cancel,
 * and logs every tool decision and result to Room's persistent action_logs table.
 */
class SafetyGate(
    private val dao: LyraDao
) {
    private val queueMutex = Mutex()
    private val _pendingRequest = MutableStateFlow<SafetyApprovalRequest?>(null)
    val pendingRequest: StateFlow<SafetyApprovalRequest?> = _pendingRequest.asStateFlow()

    private var activeDeferred: CompletableDeferred<Boolean>? = null

    val actionLogsFlow: Flow<List<ActionLogEntity>> = dao.observeActionLogs()

    suspend fun requestApproval(
        tool: LyraTool,
        preview: String,
        reason: String,
        timeoutMs: Long = DEFAULT_APPROVAL_TIMEOUT_MS
    ): Boolean = queueMutex.withLock {
        val deferred = CompletableDeferred<Boolean>()
        activeDeferred = deferred
        _pendingRequest.value = SafetyApprovalRequest(
            id = UUID.randomUUID().toString(),
            toolName = tool.name,
            mode = tool.mode,
            preview = preview,
            reason = reason
        )
        try {
            kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
        } finally {
            activeDeferred = null
            _pendingRequest.value = null
        }
    }

    fun approveCurrent() {
        activeDeferred?.complete(true)
    }

    fun cancelCurrent() {
        activeDeferred?.complete(false)
    }

    companion object {
        const val DEFAULT_APPROVAL_TIMEOUT_MS = 120_000L
    }

    suspend fun logAction(
        tool: LyraTool,
        decision: String,
        summary: String
    ) = withContext(Dispatchers.IO) {
        runCatching {
            dao.insertActionLog(
                ActionLogEntity(
                    toolName = tool.name,
                    executionMode = tool.mode.name,
                    riskLevel = tool.risk.name,
                    decision = decision,
                    summary = summary.take(500)
                )
            )
        }
    }

    suspend fun clearLogs() = withContext(Dispatchers.IO) {
        dao.clearActionLogs()
    }
}

/**
 * Pure-JVM policy evaluator mirroring ToolRegistry & SafetyGate rules.
 */
object SafetyPolicy {
    fun requiresUserApproval(risk: RiskLevel): Boolean = risk == RiskLevel.SENSITIVE

    fun isCategoryAllowed(category: ToolCategory, enabledCategories: Set<String>): Boolean =
        category == ToolCategory.CORE || enabledCategories.contains(category.name)

    fun evaluateDecision(
        risk: RiskLevel,
        category: ToolCategory,
        enabledCategories: Set<String>
    ): String = when {
        !isCategoryAllowed(category, enabledCategories) -> "DISABLED"
        requiresUserApproval(risk) -> "NEEDS_APPROVAL"
        else -> "AUTO"
    }
}
