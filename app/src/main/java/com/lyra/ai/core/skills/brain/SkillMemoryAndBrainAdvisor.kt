package com.lyra.ai.core.skills.brain

import android.content.Context
import com.lyra.ai.core.coding.SecretRedactor
import com.lyra.ai.core.data.MemoryCategory
import com.lyra.ai.core.data.MemoryStore
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.UnifiedMemoryEngine
import com.lyra.ai.core.llm.LlmRouter
import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.core.skills.model.GitHubRepoSummary
import com.lyra.ai.core.skills.model.IExecutionController
import com.lyra.ai.core.skills.model.ISkillDiagnostics
import com.lyra.ai.core.skills.model.ISkillDiscoveryEngine
import com.lyra.ai.core.skills.model.ISkillMemoryManager
import com.lyra.ai.core.skills.model.ISkillRegistry
import com.lyra.ai.core.skills.model.InstalledSkillRecord
import com.lyra.ai.core.skills.model.SkillExecutionRecord
import com.lyra.ai.core.skills.model.SkillExecutionStatus
import com.lyra.ai.core.skills.model.SkillRecommendation
import com.lyra.ai.core.skills.storage.SkillSettingsStore
import com.lyra.ai.core.tools.AgentOrchestrator
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolResult
import org.json.JSONArray
import org.json.JSONObject

/**
 * Component #15: Skill Memory Manager.
 * Bridges the Skill Engine with LYRA's existing UnifiedMemoryEngine and MemoryStore.
 * Strictly blocks raw secrets, tokens, and sensitive command outputs before persisting.
 */
class SkillMemoryManager(
    private val unifiedMemory: UnifiedMemoryEngine?,
    private val memoryStore: MemoryStore?,
    private val settingsStore: SkillSettingsStore,
    private val diagnostics: ISkillDiagnostics
) : ISkillMemoryManager {

    override fun updateShortTermSkillContext(skillName: String, taskInput: String, status: String) {
        val safeGoal = sanitizeForMemory(taskInput).take(160)
        unifiedMemory?.updateShortTerm(
            activeProject = SKILL_MEMORY_PROJECT,
            currentGoal = "Skill [$skillName]: $safeGoal",
            activeTaskStatus = sanitizeForMemory(status).take(120)
        )
    }

    override suspend fun recordExecutionMemory(record: SkillExecutionRecord, skill: InstalledSkillRecord) {
        if (!settingsStore.get().syncSkillHistoryToMemory) return

        val ok = record.status == SkillExecutionStatus.COMPLETED
        val summary = buildString {
            append("${skill.manifest.name} (${skill.manifest.runtimeType.badge}) ")
            append(if (ok) "succeeded" else "failed")
            append(" in ${record.durationMs}ms")
            if (!ok && !record.errorMessage.isNullOrBlank()) {
                append(": ${sanitizeForMemory(record.errorMessage).take(140)}")
            }
        }
        val clean = sanitizeForMemory(summary)
        if (clean.isBlank() || UnifiedMemoryEngine.containsRawSecret(summary)) return

        unifiedMemory?.addProjectMemory(
            project = SKILL_MEMORY_PROJECT,
            content = clean,
            kind = if (ok) "milestone" else "bug",
            importance = if (ok) 3 else 4
        )

        if (!ok) {
            runCatching {
                memoryStore?.addMemory(
                    MemoryCategory.LESSON,
                    "Skill '${skill.manifest.id}' (${skill.manifest.runtimeType.badge}) failed: ${sanitizeForMemory(record.errorMessage.orEmpty()).take(140)}"
                )
            }
        }
        diagnostics.log("MEMORY", skill.manifest.id, "Synced execution to LYRA Memory", clean)
    }

    override suspend fun recordCompatibilityLesson(skillId: String, message: String) {
        val clean = sanitizeForMemory(message)
        if (clean.isBlank()) return
        unifiedMemory?.addProjectMemory(
            project = SKILL_MEMORY_PROJECT,
            content = "$skillId: $clean",
            kind = "dependency",
            importance = 4
        )
        runCatching {
            memoryStore?.addMemory(MemoryCategory.LESSON, "Skill $skillId compatibility: $clean")
        }
    }

    override suspend fun getSkillMemoryContext(query: String): String {
        val projectNotes = unifiedMemory?.getProjectMemories(SKILL_MEMORY_PROJECT).orEmpty().take(8)
        val longTerm = memoryStore?.buildRelevantMemoryContext(query, maxFacts = 4, maxLessons = 6).orEmpty()
        return buildString {
            if (projectNotes.isNotEmpty()) {
                appendLine("=== SKILL ENGINE MEMORY ===")
                projectNotes.forEach { appendLine("- [${it.kind}] ${it.content}") }
            }
            if (longTerm.isNotBlank()) {
                appendLine(longTerm)
            }
        }.trim()
    }

    private fun sanitizeForMemory(raw: String): String {
        val redacted = SecretRedactor.redact(raw)
            .replace(Regex("""Authorization:\s*Bearer\s+\S+""", RegexOption.IGNORE_CASE), "Authorization: Bearer [REDACTED]")
            .replace(Regex("""token\s*=\s*\S+""", RegexOption.IGNORE_CASE), "token=[REDACTED]")
        return MemoryStore.sanitizeLesson(redacted)
    }

    companion object {
        const val SKILL_MEMORY_PROJECT = "lyra-skill-engine"
    }
}

/**
 * Section 7: Gemini AI Intelligence Advisor for Skills.
 * Uses LYRA's existing Gemini/LLM backend to analyze goals, identify required capabilities,
 * match installed skills, discover missing GitHub skills, diagnose failures, and chain workflows.
 */
class SkillBrainAdvisor(
    private val llmRouter: LlmRouter?,
    private val prefsRepo: PreferencesRepository?,
    private val apiKeyStore: ApiKeyStore?,
    private val registry: ISkillRegistry,
    private val discoveryEngine: ISkillDiscoveryEngine,
    private val executionController: IExecutionController,
    private val memoryManager: ISkillMemoryManager
) {

    suspend fun analyzeAndRecommendSkills(userGoal: String): SkillRecommendation {
        val installed = registry.getAll()
        val memoryCtx = memoryManager.getSkillMemoryContext(userGoal)

        val prefs = prefsRepo?.getSnapshot()
        val apiKey = if (prefs != null && llmRouter != null && apiKeyStore != null) {
            llmRouter.resolveExecutionKey(prefs, apiKeyStore)
        } else if (prefs != null) {
            apiKeyStore?.getProviderKey(prefs.activeProvider.name).orEmpty()
        } else ""

        var requiredCaps = inferCapabilitiesHeuristic(userGoal)
        var missingQuery = userGoal
        var aiSummary = ""

        if (llmRouter != null && prefs != null && apiKey.isNotBlank()) {
            val installedSummary = if (installed.isEmpty()) "None installed" else installed.joinToString("\n") {
                "- ${it.manifest.id} (${it.manifest.name}, ${it.manifest.runtimeType.badge}, approved=${it.approved}, enabled=${it.enabled}): ${it.manifest.description.take(90)}"
            }
            val sysPrompt = """
                You are LYRA's Skill Brain Advisor. Analyze the user's goal, match installed skills,
                and identify missing capabilities to search on GitHub.
                Return ONLY valid JSON:
                {"requiredCapabilities":["..."],"missingCapabilities":["..."],"githubSearchQuery":"concise keywords","summary":"1-2 crisp sentences"}
            """.trimIndent()
            val prompt = buildString {
                appendLine("User Goal: $userGoal")
                appendLine("Installed Skills:\n$installedSummary")
                if (memoryCtx.isNotBlank()) appendLine("Skill Memory:\n$memoryCtx")
            }
            val llmRes = llmRouter.generateText(
                type = prefs.activeProvider,
                customBaseUrl = prefs.customBaseUrl,
                apiKey = apiKey,
                modelId = prefs.modelFor(prefs.activeProvider),
                systemInstruction = sysPrompt,
                prompt = prompt,
                jsonMode = true
            ).getOrNull()

            if (!llmRes.isNullOrBlank()) {
                val slice = AgentOrchestrator.extractJsonSlice(llmRes) ?: llmRes
                runCatching {
                    val obj = JSONObject(slice)
                    val reqList = jsonArrayToList(obj.optJSONArray("requiredCapabilities"))
                    if (reqList.isNotEmpty()) requiredCaps = reqList
                    val q = obj.optString("githubSearchQuery", "").trim()
                    if (q.isNotBlank()) missingQuery = q
                    aiSummary = obj.optString("summary", "").trim()
                }
            }
        }

        val tokens = userGoal.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }
        val matchingInstalled = installed.filter { rec ->
            val hay = "${rec.manifest.id} ${rec.manifest.name} ${rec.manifest.description} ${rec.manifest.tags.joinToString(" ")}".lowercase()
            tokens.any { it in hay } || requiredCaps.any { cap -> cap.lowercase().split(' ').any { w -> w.length >= 3 && w in hay } }
        }

        val missingCaps = requiredCaps.filter { cap ->
            val capWords = cap.lowercase().split(' ').filter { it.length >= 3 }
            matchingInstalled.none { rec ->
                val hay = "${rec.manifest.name} ${rec.manifest.description}".lowercase()
                capWords.any { it in hay }
            }
        }

        val suggestedRepos: List<GitHubRepoSummary> = if (missingCaps.isNotEmpty() || matchingInstalled.isEmpty()) {
            discoveryEngine.discoverSkills(missingQuery, sort = "stars", page = 1).getOrDefault(emptyList()).take(6)
        } else emptyList()

        val finalSummary = aiSummary.ifBlank {
            when {
                matchingInstalled.isNotEmpty() && missingCaps.isEmpty() ->
                    "Installed skill(s) ready hain: ${matchingInstalled.joinToString { it.manifest.name }}."
                matchingInstalled.isNotEmpty() ->
                    "${matchingInstalled.size} matching skill mili; missing capabilities (${missingCaps.joinToString(", ")}) ke liye GitHub suggestions search kiye gaye."
                else ->
                    "Koi installed skill exact match nahi hui — ${suggestedRepos.size} GitHub skill packages recommend kiye gaye hain."
            }
        }

        return SkillRecommendation(
            userGoal = userGoal,
            requiredCapabilities = requiredCaps,
            matchingInstalled = matchingInstalled,
            missingCapabilities = missingCaps,
            suggestedMarketplaceRepos = suggestedRepos,
            summary = finalSummary
        )
    }

    suspend fun diagnoseFailure(failedRecord: SkillExecutionRecord): String {
        val memoryCtx = memoryManager.getSkillMemoryContext(failedRecord.skillId)
        val installed = registry.getById(failedRecord.skillId)
        val prefs = prefsRepo?.getSnapshot()
        val apiKey = if (prefs != null && llmRouter != null && apiKeyStore != null) {
            llmRouter.resolveExecutionKey(prefs, apiKeyStore)
        } else if (prefs != null) {
            apiKeyStore?.getProviderKey(prefs.activeProvider.name).orEmpty()
        } else ""

        if (llmRouter != null && prefs != null && apiKey.isNotBlank()) {
            val prompt = """
                Diagnose this LYRA skill failure concisely (root cause + concrete fix + alternative if needed):
                Skill: ${failedRecord.skillName} (${failedRecord.runtimeType.label})
                Task: ${failedRecord.taskInput}
                Error: ${failedRecord.errorMessage}
                Warnings: ${failedRecord.warnings.joinToString("; ")}
                Compatibility issues: ${installed?.compatibilityReport?.issues?.joinToString("; ").orEmpty()}
                Memory: $memoryCtx
            """.trimIndent()
            val res = llmRouter.generateText(
                type = prefs.activeProvider,
                customBaseUrl = prefs.customBaseUrl,
                apiKey = apiKey,
                modelId = prefs.modelFor(prefs.activeProvider),
                systemInstruction = "Be concise, practical, and honest about missing Android/Termux dependencies.",
                prompt = prompt,
                jsonMode = false
            )
            res.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
        }

        return buildString {
            append("Failure reason: ${failedRecord.errorMessage ?: "Unknown error"}")
            val hints = installed?.compatibilityReport?.recommendations.orEmpty()
            if (hints.isNotEmpty()) append("\nRecommended fix: ${hints.joinToString("; ")}")
        }
    }

    suspend fun chainSkills(
        skillIds: List<String>,
        initialGoal: String,
        interactiveApproval: Boolean = true
    ): List<SkillExecutionRecord> {
        val results = mutableListOf<SkillExecutionRecord>()
        var currentInput = initialGoal
        for (sid in skillIds) {
            val rec = executionController.runSkill(
                skillId = sid,
                taskInput = currentInput,
                params = mapOf("previous_step_output" to currentInput.take(2000)),
                interactiveApproval = interactiveApproval
            )
            results += rec
            if (rec.status != SkillExecutionStatus.COMPLETED) break
            val out = rec.outputLines.joinToString("\n").trim()
            if (out.isNotBlank()) currentInput = out
        }
        return results
    }

    private fun inferCapabilitiesHeuristic(goal: String): List<String> {
        val lower = goal.lowercase()
        return buildList {
            if (lower.contains("apk") || lower.contains("android") || lower.contains("gradle")) {
                add("Android Gradle Build / Termux Shell")
            }
            if (lower.contains("python") || lower.contains(".py") || lower.contains("scrape") || lower.contains("data")) {
                add("Python3 Runtime")
            }
            if (lower.contains("api") || lower.contains("weather") || lower.contains("fetch") || lower.contains("webhook")) {
                add("HTTPS API Integration")
            }
            if (lower.contains("js") || lower.contains("node") || lower.contains("json")) {
                add("JavaScript / JSON Transform")
            }
            if (isEmpty()) add("Instruction / Workflow Skill")
        }
    }

    private fun jsonArrayToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "").trim()
                if (s.isNotEmpty()) add(s)
            }
        }
    }
}

/**
 * Exposes Skill Engine discovery to Gemini Chat & Voice via ToolRegistry.
 */
class DiscoverOrRecommendSkillTool(
    private val advisor: SkillBrainAdvisor
) : LyraTool {
    override val name = "discover_or_recommend_skills"
    override val description = "Analyze a user goal, check installed approved skills, and discover matching GitHub skill packages without auto-installing."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SAFE
    override val parameters = listOf(
        ToolParameter("goal", "Goal or capability needed by the user", required = true)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val goal = args["goal"].orEmpty().ifBlank { args["query"].orEmpty() }
        if (goal.isBlank()) return ToolResult(false, "Missing goal parameter.")
        val rec = advisor.analyzeAndRecommendSkills(goal)
        val out = buildString {
            appendLine(rec.summary)
            if (rec.matchingInstalled.isNotEmpty()) {
                appendLine("Installed matches:")
                rec.matchingInstalled.forEach {
                    appendLine("- ${it.manifest.id} (${it.manifest.name}, approved=${it.approved}, enabled=${it.enabled})")
                }
            }
            if (rec.suggestedMarketplaceRepos.isNotEmpty()) {
                appendLine("Suggested GitHub skills (open Skill Center to review & install):")
                rec.suggestedMarketplaceRepos.take(4).forEach {
                    appendLine("- ${it.fullName} (★${it.stars}): ${it.description.take(80)}")
                }
            }
        }.trim()
        return ToolResult(true, rec.summary, out)
    }
}

/**
 * Allows Gemini to invoke an ALREADY-INSTALLED & USER-APPROVED skill, gated by SafetyGate.
 * AI can never execute unapproved or quarantined skills.
 */
class InvokeDynamicSkillTool(
    private val executionController: IExecutionController,
    private val registry: ISkillRegistry
) : LyraTool {
    override val name = "invoke_dynamic_skill"
    override val description = "Execute an installed, user-approved LYRA Skill from the Skill Engine registry."
    override val category = ToolCategory.SYSTEM
    override val mode = ExecutionMode.BACKGROUND
    override val risk = RiskLevel.SENSITIVE
    override val parameters = listOf(
        ToolParameter("skill_id", "ID of installed approved skill", required = true),
        ToolParameter("task", "Task input to pass to the skill", required = true)
    )

    override suspend fun execute(context: Context, args: Map<String, String>): ToolResult {
        val skillId = args["skill_id"].orEmpty().ifBlank { args["id"].orEmpty() }.trim()
        val task = args["task"].orEmpty().ifBlank { args["input"].orEmpty() }.trim()
        if (skillId.isBlank()) return ToolResult(false, "skill_id required.")
        if (registry.getById(skillId) == null) {
            return ToolResult(false, "Skill '$skillId' installed nahi hai. Pehle Skill Center me install/approve karein.")
        }
        val exec = executionController.runSkill(skillId, task, interactiveApproval = false)
        val ok = exec.status == SkillExecutionStatus.COMPLETED
        return ToolResult(
            ok = ok,
            summary = exec.statusNote,
            output = if (ok) exec.outputLines.joinToString("\n").ifBlank { exec.statusNote }
            else (exec.errorMessage ?: exec.statusNote)
        )
    }
}
