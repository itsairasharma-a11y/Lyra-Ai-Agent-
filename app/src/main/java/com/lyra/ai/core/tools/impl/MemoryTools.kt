package com.lyra.ai.core.tools.impl

import android.content.Context
import com.lyra.ai.core.data.MemoryCategory
import com.lyra.ai.core.data.MemoryStore
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolResult

class RememberFactTool(private val memoryStore: MemoryStore) : LyraTool {
    override val name = "remember_fact"
    override val description = "Save a useful fact about the user into encrypted Yaadein memory vault."
    override val category = ToolCategory.MEMORY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("fact", "The fact or preference to remember")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val fact = args["fact"]?.trim().orEmpty()
        if (fact.isEmpty()) return ToolResult(false, "Fact khaali hai.")
        val id = memoryStore.addMemory(MemoryCategory.FACT, fact)
        return ToolResult(id > 0, if (id > 0) "Yaad rakh liya: $fact" else "Save nahi ho saka.")
    }
}

class ForgetFactTool(private val memoryStore: MemoryStore) : LyraTool {
    override val name = "forget_fact"
    override val description = "Delete a saved memory matching the provided keyword or exact id."
    override val category = ToolCategory.MEMORY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("query", "Keyword or ID of memory to remove")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val query = args["query"]?.trim().orEmpty()
        if (query.isEmpty()) return ToolResult(false, "Query khaali hai.")
        val all = memoryStore.getAllDecrypted()
        val idNum = query.toLongOrNull()
        val target = if (idNum != null) {
            all.firstOrNull { it.id == idNum }
        } else {
            all.firstOrNull { it.content.contains(query, ignoreCase = true) }
        } ?: return ToolResult(false, "'$query' se match hoti hui memory nahi mili.")

        memoryStore.deleteMemory(target.id)
        return ToolResult(true, "Bhool gayi: ${target.content}")
    }
}

class ListMemoriesTool(private val memoryStore: MemoryStore) : LyraTool {
    override val name = "list_memories"
    override val description = "List saved encrypted memories from Yaadein."
    override val category = ToolCategory.MEMORY
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = emptyList<ToolParameter>()

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val all = memoryStore.getAllDecrypted()
        if (all.isEmpty()) return ToolResult(true, "Abhi koi saved yaad nahi hai.")
        val output = all.take(25).joinToString("\n") { "[#${it.id}] ${it.category.label}: ${it.content}" }
        return ToolResult(true, "${all.size} yaadein mili.", output)
    }
}
