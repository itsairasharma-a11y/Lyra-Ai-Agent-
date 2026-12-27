package com.lyra.ai.core.tools.impl

import android.content.Context
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.shizuku.ShizukuBridge
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.SafetyGate
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolResult

class ShizukuShellTool(
    private val shizukuBridge: ShizukuBridge,
    private val prefsRepo: PreferencesRepository,
    private val safetyGate: SafetyGate
) : LyraTool {
    override val name = "run_shizuku_shell"
    override val description = "Run a privileged shell command through Shizuku (off by default in Settings → Advanced; always asks approval and blocks destructive commands)."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SENSITIVE
    override val parameters = listOf(
        ToolParameter("command", "Exact shell command to execute via Shizuku")
    )

    override fun previewAction(args: Map<String, String>): String =
        "Shizuku shell command:\n$ ${args["command"].orEmpty()}"

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val cmd = args["command"]?.trim().orEmpty()
        if (!prefsRepo.getSnapshot().shizukuFreeFormShell) {
            return ToolResult(false, "Free-form Shizuku shell off hai. Settings → Advanced me toggle ON karo.")
        }
        val blocked = shizukuBridge.checkFreeFormBlockedReason(cmd)
        if (blocked != null) {
            safetyGate.logAction(this, "BLOCKED", "$ $cmd | $blocked")
            return ToolResult(false, "Blocked: $blocked")
        }
        val (ok, output) = shizukuBridge.runFreeFormShell(cmd)
        safetyGate.logAction(this, if (ok) "APPROVED" else "FAILED", "$ $cmd | ${output.take(180)}")
        return ToolResult(ok, if (ok) "Shizuku command done" else output, output)
    }
}
