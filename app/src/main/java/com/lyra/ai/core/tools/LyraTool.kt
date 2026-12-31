package com.lyra.ai.core.tools

import android.content.Context

enum class ToolCategory(val label: String, val canDisable: Boolean = true) {
    CORE("Core", canDisable = false),
    SYSTEM("System"),
    COMMUNICATION("Communication"),
    MEMORY("Memory"),
    TERMUX("Termux"),
    EXTERNAL_AI("External AI Apps (ChatGPT, Gemini, Flow AI)"),
    PRODUCTIVITY("Productivity (Calendar, Todos, Expenses, Habits)"),
    DEVICE_CONTROLS("Device Controls (Torch, Volume, Panels, Maps)")
}

enum class ExecutionMode(val badge: String) {
    BACKGROUND("BG"),
    FOREGROUND_UI("UI")
}

enum class RiskLevel {
    SAFE,
    SENSITIVE
}

data class ToolParameter(
    val name: String,
    val description: String,
    val required: Boolean = true
)

data class ToolResult(
    val ok: Boolean,
    val summary: String,
    val output: String = summary
)

interface LyraTool {
    val name: String
    val description: String
    val category: ToolCategory
    val mode: ExecutionMode
    val risk: RiskLevel
    val parameters: List<ToolParameter>

    /** Human-readable preview shown on SafetyGate Approve/Cancel banner for SENSITIVE tools. */
    fun previewAction(args: Map<String, String>): String =
        "$name(${args.entries.joinToString(", ") { "${it.key}=${it.value}" }})"

    suspend fun execute(context: Context, args: Map<String, String>): ToolResult
}
