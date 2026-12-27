package com.lyra.ai.core.tools.impl

import android.content.Context
import com.lyra.ai.core.coding.CommandDecision
import com.lyra.ai.core.coding.TermuxCommandGuard
import com.lyra.ai.core.termux.TermuxBridge
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.SafetyGate
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolResult

class RunTermuxCommandTool(
    private val termuxBridge: TermuxBridge,
    private val safetyGate: SafetyGate? = null
) : LyraTool {
    override val name = "run_termux_command"
    override val description = "Run a real shell command inside Termux (always asks user approval; blocked commands refused). Set live_in_termux=true for servers or live terminal output."
    override val category = ToolCategory.TERMUX
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SENSITIVE
    override val parameters = listOf(
        ToolParameter("command", "Bash command to run in Termux"),
        ToolParameter("live_in_termux", "Optional true/false to open a visible Termux session", required = false)
    )

    override fun previewAction(args: Map<String, String>): String =
        "Termux command:\n$ ${args["command"].orEmpty()}"

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val cmd = args["command"]?.trim().orEmpty()
        if (cmd.isEmpty()) return ToolResult(false, "Command khaali hai.")
        val guard = TermuxCommandGuard.evaluate(cmd, trustWorkspaceCommands = false, inWorkspace = false)
        if (guard is CommandDecision.Blocked) {
            safetyGate?.logAction(this, "BLOCKED", "$cmd | ${guard.reason}")
            return ToolResult(false, "Blocked: ${guard.reason}")
        }
        val live = args["live_in_termux"]?.trim()?.equals("true", ignoreCase = true) == true
        val res = if (live) termuxBridge.runInTerminal(cmd) else termuxBridge.run(cmd)
        val out = buildString {
            if (res.stdout.isNotBlank()) appendLine(res.stdout.trim())
            if (res.stderr.isNotBlank()) appendLine("stderr: ${res.stderr.trim()}")
            if (isBlank()) append(res.message)
        }.trim()
        return ToolResult(res.ok, "exit=${res.exitCode} · ${res.message}", out)
    }
}
