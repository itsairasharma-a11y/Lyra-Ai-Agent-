package com.lyra.ai.core.tools

import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.llm.LlmRouter
import com.lyra.ai.core.security.ApiKeyStore
import org.json.JSONArray
import org.json.JSONObject

data class PlannedSubTask(
    val id: String,
    val title: String,
    val goal: String,
    val mode: ExecutionMode,
    val dependsOn: List<String> = emptyList()
)

/**
 * Splits a user request into 1 to 8 JSON sub-tasks with mode (BACKGROUND/FOREGROUND_UI) and dependsOn.
 */
class TaskPlanner(
    private val toolRegistry: ToolRegistry,
    private val llmRouter: LlmRouter,
    private val prefsRepo: PreferencesRepository,
    private val apiKeyStore: ApiKeyStore
) {
    suspend fun plan(userRequest: String): List<PlannedSubTask> {
        val lower = userRequest.trim().lowercase()
        val isDirectExternalAi = Regex(
            """\b(chatgpt|chat\s*gpt|gemini\s+app|flow\s+ai)\b"""
        ).containsMatchIn(lower)
        if (isDirectExternalAi) {
            return listOf(
                PlannedSubTask(
                    id = "t1",
                    title = userRequest.take(42),
                    goal = userRequest,
                    mode = ExecutionMode.FOREGROUND_UI
                )
            )
        }

        val prefs = prefsRepo.getSnapshot()
        val apiKey = llmRouter.resolveExecutionKey(prefs, apiKeyStore)
        if (apiKey.isBlank()) {
            return listOf(
                PlannedSubTask(
                    id = "t1",
                    title = userRequest.take(42),
                    goal = userRequest,
                    mode = ExecutionMode.BACKGROUND
                )
            )
        }

        val toolList = toolRegistry.describeEnabledToolsForPrompt()
        val systemPrompt = """
            You are LYRA's TaskPlanner. Split the user's request into 1 to 8 minimal, concrete sub-tasks.
            Return ONLY valid JSON with shape:
            {"tasks":[{"id":"t1","title":"Short label","goal":"Concrete goal","mode":"BACKGROUND","dependsOn":[]}]}
            Rules:
            - mode is "BACKGROUND" for parallel non-UI work (alarm, contacts, device status, memory, termux, coding, web search) or "FOREGROUND_UI" for launching/opening apps, browser navigation, SMS draft, or calling.
            - Put independent BACKGROUND tasks with empty dependsOn so they run in parallel.
            - Use dependsOn only when a task genuinely needs output of a prior task (e.g. draft SMS needs phone number from search contacts).
            - Prefer run_coding_task for building/fixing full software projects in Termux.
            - Max 8 tasks.
            Available tools:
            $toolList
        """.trimIndent()

        val result = llmRouter.generateText(
            type = prefs.activeProvider,
            customBaseUrl = prefs.customBaseUrl,
            apiKey = apiKey,
            modelId = prefs.modelFor(prefs.activeProvider),
            systemInstruction = systemPrompt,
            prompt = "User request: $userRequest",
            jsonMode = true
        )

        val raw = result.getOrNull().orEmpty()
        return parsePlanJson(raw, userRequest)
    }

    private fun parsePlanJson(raw: String, fallbackGoal: String): List<PlannedSubTask> {
        val clean = AgentOrchestrator.extractJsonSlice(raw) ?: raw.trim()
        val parsed = runCatching {
            val obj = JSONObject(clean)
            val arr = obj.optJSONArray("tasks") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length().coerceAtMost(MAX_PLANNED_TASKS)) {
                    val t = arr.getJSONObject(i)
                    val id = t.optString("id", "t${i + 1}").ifBlank { "t${i + 1}" }
                    val title = t.optString("title", "Task ${i + 1}").ifBlank { "Task ${i + 1}" }
                    val goal = t.optString("goal", fallbackGoal).ifBlank { fallbackGoal }
                    val modeStr = t.optString("mode", "BACKGROUND")
                    val mode = if (modeStr.equals("FOREGROUND_UI", ignoreCase = true)) {
                        ExecutionMode.FOREGROUND_UI
                    } else {
                        ExecutionMode.BACKGROUND
                    }
                    val depsArr = t.optJSONArray("dependsOn") ?: JSONArray()
                    val deps = buildList {
                        for (j in 0 until depsArr.length()) {
                            val d = depsArr.optString(j)
                            if (d.isNotBlank() && d != id) add(d)
                        }
                    }
                    add(PlannedSubTask(id = id, title = title, goal = goal, mode = mode, dependsOn = deps))
                }
            }
        }.getOrDefault(emptyList())

        return if (parsed.isNotEmpty()) {
            parsed
        } else {
            listOf(
                PlannedSubTask(
                    id = "t1",
                    title = fallbackGoal.take(40),
                    goal = fallbackGoal,
                    mode = ExecutionMode.BACKGROUND
                )
            )
        }
    }

    companion object {
        const val MAX_PLANNED_TASKS = 8
    }
}
