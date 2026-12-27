package com.lyra.ai.ui.screens.terminal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.ai.core.coding.CommandDecision
import com.lyra.ai.core.coding.TermuxCommandGuard
import com.lyra.ai.core.data.db.LyraDao
import com.lyra.ai.core.data.db.TermuxLogEntity
import com.lyra.ai.core.termux.TermuxBridge
import com.lyra.ai.core.termux.TermuxFailureReason
import com.lyra.ai.core.termux.TermuxResult
import com.lyra.ai.core.termux.TermuxStatusCheck
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.SafetyGate
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TerminalUiState(
    val status: TermuxStatusCheck = TermuxStatusCheck(false, false, false),
    val logs: List<TermuxLogEntity> = emptyList(),
    val isTesting: Boolean = false,
    val lastTest: TermuxResult? = null,
    val isFullscreen: Boolean = false,
    val commandInput: String = "",
    val showHistory: Boolean = true
)

class TerminalViewModel(
    private val termuxBridge: TermuxBridge,
    private val dao: LyraDao,
    private val safetyGate: SafetyGate? = null
) : ViewModel() {

    private val local = MutableStateFlow(TerminalUiState(status = termuxBridge.getStatusCheck()))

    val uiState: StateFlow<TerminalUiState> = combine(
        local,
        dao.observeTermuxLogs()
    ) { state, logs ->
        state.copy(
            logs = logs,
            status = termuxBridge.getStatusCheck(state.lastTest)
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = TerminalUiState(status = termuxBridge.getStatusCheck())
    )

    fun refreshStatus() {
        local.update { it.copy(status = termuxBridge.getStatusCheck(it.lastTest)) }
    }

    fun updateCommandInput(cmd: String) {
        local.update { it.copy(commandInput = cmd) }
    }

    fun toggleFullscreen() {
        local.update { it.copy(isFullscreen = !it.isFullscreen) }
    }

    fun toggleHistory() {
        local.update { it.copy(showHistory = !it.showHistory) }
    }

    fun runSelfTest() {
        viewModelScope.launch {
            local.update { it.copy(isTesting = true) }
            val result = termuxBridge.selfTest()
            local.update {
                it.copy(
                    isTesting = false,
                    lastTest = result,
                    status = termuxBridge.getStatusCheck(result)
                )
            }
        }
    }

    fun runManualCommand(liveInTermux: Boolean = false) {
        val cmd = local.value.commandInput.trim()
        if (cmd.isEmpty()) return
        val guard = TermuxCommandGuard.evaluate(cmd, trustWorkspaceCommands = false, inWorkspace = false)
        viewModelScope.launch {
            if (guard is CommandDecision.Blocked) {
                safetyGate?.logAction(terminalManualTool, "BLOCKED", "$ $cmd | ${guard.reason}")
                val blocked = TermuxResult(
                    ok = false,
                    exitCode = 126,
                    failureReason = TermuxFailureReason.COMMAND_FAILED,
                    message = "Blocked: ${guard.reason}"
                )
                local.update { it.copy(commandInput = "", lastTest = blocked) }
                return@launch
            }
            local.update { it.copy(isTesting = true, commandInput = "") }
            val res = if (liveInTermux) {
                termuxBridge.runInTerminal(cmd)
            } else {
                termuxBridge.run(cmd)
            }
            safetyGate?.logAction(
                terminalManualTool,
                if (res.ok) (if (liveInTermux) "LIVE_TERMUX" else "APPROVED") else "FAILED",
                "$ $cmd | exit=${res.exitCode}"
            )
            local.update {
                it.copy(
                    isTesting = false,
                    lastTest = res,
                    status = termuxBridge.getStatusCheck(res)
                )
            }
        }
    }

    fun checkEnvironment() {
        viewModelScope.launch {
            local.update { it.copy(isTesting = true) }
            val report = termuxBridge.diagnoseEnvironment()
            val installed = report.tools.filterValues { it }.keys.sorted()
            val missing = report.tools.filterValues { !it }.keys.sorted()
            val res = TermuxResult(
                ok = report.tools.isNotEmpty(),
                stdout = buildString {
                    if (installed.isNotEmpty()) appendLine("Ready: ${installed.joinToString(", ")}")
                    if (missing.isNotEmpty()) appendLine("Missing: ${missing.joinToString(", ")}")
                }.trim(),
                exitCode = if (report.tools.isNotEmpty()) 0 else -1,
                message = report.rawSummary
            )
            local.update {
                it.copy(
                    isTesting = false,
                    lastTest = res,
                    status = termuxBridge.getStatusCheck(res)
                )
            }
        }
    }

    private val terminalManualTool = object : LyraTool {
        override val name = "terminal_manual"
        override val description = "Manual command run from Terminal screen"
        override val category = ToolCategory.TERMUX
        override val mode = ExecutionMode.BACKGROUND
        override val risk = RiskLevel.SENSITIVE
        override val parameters: List<ToolParameter> = emptyList()
        override suspend fun execute(context: android.content.Context, args: Map<String, String>): ToolResult =
            ToolResult(false, "Managed by TerminalViewModel")
    }

    fun openTermux() {
        termuxBridge.openTermuxApp()
    }

    fun clearLogs() {
        viewModelScope.launch { dao.clearTermuxLogs() }
    }
}
