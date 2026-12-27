package com.lyra.ai.core.tools.impl

import android.content.Context
import com.lyra.ai.core.browser.BrowserController
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.llm.GeminiClient
import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolResult

class OpenUrlTool : LyraTool {
    override val name = "open_url"
    override val description = "Load a URL or search query inside LYRA's in-app browser."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.FOREGROUND_UI
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("url", "Website URL or search phrase")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val raw = args["url"]?.trim().orEmpty()
        if (raw.isEmpty()) return ToolResult(false, "URL missing hai.")
        val normalized = BrowserController.requestOpenUrl(raw)
        return ToolResult(true, "Browser me khola: $normalized")
    }
}

class SearchWebTool(
    private val geminiClient: GeminiClient,
    private val apiKeyStore: ApiKeyStore,
    private val prefsRepo: PreferencesRepository
) : LyraTool {
    override val name = "search_web"
    override val description = "Search the live web using Gemini with Google Search grounding."
    override val category = ToolCategory.CORE
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("query", "Search query")
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val query = args["query"]?.trim().orEmpty()
        if (query.isEmpty()) return ToolResult(false, "Search query khaali hai.")
        val key = apiKeyStore.getGeminiKey().orEmpty()
        if (key.isBlank()) return ToolResult(false, "Gemini API key missing hai.")
        val model = prefsRepo.getSnapshot().modelFor(com.lyra.ai.core.llm.LlmProviderType.GEMINI)
        return geminiClient.searchWithGrounding(key, model, query).fold(
            onSuccess = { text -> ToolResult(true, text.take(180), text) },
            onFailure = { err -> ToolResult(false, err.message ?: "Web search fail hua.") }
        )
    }
}

class ReadPageTool : LyraTool {
    override val name = "read_page"
    override val description = "Read visible extracted text from the current page in LYRA's in-app browser."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters: List<ToolParameter> = emptyList()

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val st = BrowserController.state.value
        if (st.pageText.isBlank()) {
            return ToolResult(false, "Browser me koi page text abhi load nahi hua hai.")
        }
        return ToolResult(
            ok = true,
            summary = "Read ${st.pageText.length} chars from ${st.pageTitle.ifBlank { st.currentUrl }}",
            output = st.pageText.take(6000)
        )
    }
}
