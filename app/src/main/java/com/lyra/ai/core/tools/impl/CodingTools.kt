package com.lyra.ai.core.tools.impl

import android.content.Context
import com.lyra.ai.core.coding.CodingAssistant
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolResult

class CodingAssistantTool(
    private val codingAssistant: CodingAssistant
) : LyraTool {
    override val name = "run_coding_task"
    override val description = "Autonomous AI developer that builds, tests, installs dependencies, and fixes ANY app or project (Web, Python, Node, C/C++, Go, Rust, Java, Bash, APIs, CLI) in real time inside Termux ~/lyra-workspace/<project>/."
    override val category = ToolCategory.TERMUX
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SENSITIVE
    override val parameters = listOf(
        ToolParameter("goal", "What app, project, feature, or bug fix to build/execute in Termux"),
        ToolParameter("project", "Optional short folder slug inside ~/lyra-workspace/", required = false),
        ToolParameter("live_in_termux", "Optional true/false to show commands live in Termux foreground", required = false)
    )

    override fun previewAction(args: Map<String, String>): String {
        val proj = args["project"].orEmpty().ifBlank { "auto" }
        return "Autonomous Termux task (project: $proj):\n${args["goal"].orEmpty()}"
    }

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val goal = args["goal"]?.trim().orEmpty()
        if (goal.isEmpty()) return ToolResult(false, "Coding goal missing hai.")
        val project = args["project"]?.trim()?.takeIf { it.isNotEmpty() }
        val live = args["live_in_termux"]?.trim()?.equals("true", ignoreCase = true) == true
        codingAssistant.startTask(goal, project, liveInTermux = live)
        return ToolResult(true, "Autonomous dev agent Termux me '$goal' par kaam shuru kar chuka hai. Website / Coding aur Terminal screen par real-time output dekho.")
    }
}
