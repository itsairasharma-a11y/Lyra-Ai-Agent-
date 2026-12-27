package com.lyra.ai.core.tools

import com.lyra.ai.core.data.PreferencesRepository

class ToolRegistry(
    private val prefsRepo: PreferencesRepository
) {
    private val tools = linkedMapOf<String, LyraTool>()

    fun register(tool: LyraTool) {
        tools[tool.name] = tool
    }

    fun allTools(): List<LyraTool> = tools.values.toList()

    fun getTool(name: String): LyraTool? = tools[name]

    suspend fun enabledTools(): List<LyraTool> {
        val enabledCats = prefsRepo.getSnapshot().enabledToolCategories
        return tools.values.filter { tool ->
            tool.category == ToolCategory.CORE || enabledCats.contains(tool.category.name)
        }
    }

    suspend fun isToolEnabled(tool: LyraTool): Boolean {
        if (tool.category == ToolCategory.CORE) return true
        return prefsRepo.getSnapshot().enabledToolCategories.contains(tool.category.name)
    }

    suspend fun describeEnabledToolsForPrompt(): String {
        val list = enabledTools()
        if (list.isEmpty()) return "No tools available."
        return list.joinToString("\n") { tool ->
            val params = tool.parameters.joinToString(", ") {
                "${it.name}${if (it.required) "*" else ""}: ${it.description}"
            }
            "- ${tool.name} [${tool.mode.badge}, ${tool.risk.name}]: ${tool.description} | args: ($params)"
        }
    }
}
