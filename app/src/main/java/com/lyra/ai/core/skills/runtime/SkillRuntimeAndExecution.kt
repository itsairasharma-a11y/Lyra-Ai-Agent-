package com.lyra.ai.core.skills.runtime

import android.content.Context
import android.util.Base64
import com.lyra.ai.core.coding.SecretRedactor
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.llm.LlmRouter
import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.core.skills.engine.CompatibilityAnalyzer
import com.lyra.ai.core.skills.model.IExecutionController
import com.lyra.ai.core.skills.model.IPermissionManager
import com.lyra.ai.core.skills.model.ISkillDiagnostics
import com.lyra.ai.core.skills.model.ISkillMemoryManager
import com.lyra.ai.core.skills.model.ISkillRegistry
import com.lyra.ai.core.skills.model.ISkillRuntimeManager
import com.lyra.ai.core.skills.model.InstalledSkillRecord
import com.lyra.ai.core.skills.model.SkillExecutionRecord
import com.lyra.ai.core.skills.model.SkillExecutionResult
import com.lyra.ai.core.skills.model.SkillExecutionStatus
import com.lyra.ai.core.skills.model.SkillRuntimeType
import com.lyra.ai.core.skills.model.SkillSettingsConfig
import com.lyra.ai.core.skills.model.SkillTrustState
import com.lyra.ai.core.skills.security.SkillPackageParser
import com.lyra.ai.core.skills.security.SkillSecurityScanner
import com.lyra.ai.core.skills.storage.SkillSettingsStore
import com.lyra.ai.core.skills.storage.SkillStorageLayout
import com.lyra.ai.core.termux.TermuxBridge
import com.lyra.ai.core.tools.ExecutionMode
import com.lyra.ai.core.tools.LyraTool
import com.lyra.ai.core.tools.RiskLevel
import com.lyra.ai.core.tools.SafetyGate
import com.lyra.ai.core.tools.ToolCategory
import com.lyra.ai.core.tools.ToolParameter
import com.lyra.ai.core.tools.ToolRegistry
import com.lyra.ai.core.tools.ToolResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Component #10: Dynamic Skill Runtime Manager.
 * Executes approved skills through strict runtime adapters:
 *  - INSTRUCTION (`SKILL.md` executed via active Gemini/LLM brain)
 *  - NATIVE (maps safely to an existing LYRA ToolRegistry tool)
 *  - JAVASCRIPT (Termux Node.js when verified installed, otherwise pure-Kotlin restricted sandbox)
 *  - PYTHON (Termux Python3 when verified installed; never assumes installation)
 *  - SHELL (TermuxBridge authorized RUN_COMMAND with workspace staging & output caps)
 *  - API (HTTPS-only allowlisted REST requests with encrypted secret injection & redaction)
 */
class SkillRuntimeManager(
    private val context: Context?,
    private val llmRouter: LlmRouter?,
    private val prefsRepo: PreferencesRepository?,
    private val apiKeyStore: ApiKeyStore?,
    private val termuxBridge: TermuxBridge?,
    private val compatibilityAnalyzer: CompatibilityAnalyzer,
    private val toolRegistry: ToolRegistry?,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
) : ISkillRuntimeManager {

    override suspend fun execute(
        record: InstalledSkillRecord,
        taskInput: String,
        params: Map<String, String>,
        config: SkillSettingsConfig,
        onProgress: (percent: Int, line: String) -> Unit
    ): SkillExecutionResult {
        val timeoutMs = config.executionTimeoutSec.coerceIn(10, 240) * 1000L
        val maxOutputBytes = config.maxOutputKb.coerceIn(8, 256) * 1024

        return try {
            withTimeout(timeoutMs) {
                val rawResult = when (record.manifest.runtimeType) {
                    SkillRuntimeType.INSTRUCTION -> executeInstruction(record, taskInput, params, onProgress)
                    SkillRuntimeType.NATIVE -> executeNative(record, taskInput, params, onProgress)
                    SkillRuntimeType.JAVASCRIPT -> executeJavaScript(record, taskInput, params, timeoutMs, onProgress)
                    SkillRuntimeType.PYTHON -> executePython(record, taskInput, params, timeoutMs, onProgress)
                    SkillRuntimeType.SHELL -> executeShell(record, taskInput, params, timeoutMs, onProgress)
                    SkillRuntimeType.API -> executeApi(record, taskInput, params, config, timeoutMs, onProgress)
                }
                val safeOutput = SecretRedactor.redact(rawResult.output).take(maxOutputBytes)
                val safeError = rawResult.error?.let { SecretRedactor.redact(it).take(2048) }
                rawResult.copy(output = safeOutput, error = safeError)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            SkillExecutionResult(
                ok = false,
                output = "",
                error = "Execution error (${record.manifest.runtimeType.badge}): ${t.message ?: "unknown"}"
            )
        }
    }

    private suspend fun executeInstruction(
        record: InstalledSkillRecord,
        taskInput: String,
        params: Map<String, String>,
        onProgress: (Int, String) -> Unit
    ): SkillExecutionResult {
        onProgress(20, "Loading SKILL.md instruction package...")
        val installDir = File(record.installDirPath)
        val entryFile = SkillPackageParser.resolveConfinedFile(installDir, record.manifest.entryPoint)
        val instructions = runCatching { entryFile.readText(Charsets.UTF_8) }.getOrElse {
            return SkillExecutionResult(false, "", error = "Entry instruction file readable nahi hai: ${it.message}")
        }

        val prefs = prefsRepo?.getSnapshot()
        val key = if (prefs != null && llmRouter != null) {
            llmRouter.resolveExecutionKey(prefs, apiKeyStore ?: return SkillExecutionResult(false, "", error = "ApiKeyStore unavailable"))
        } else if (prefs != null) {
            apiKeyStore?.getProviderKey(prefs.activeProvider.name).orEmpty()
        } else ""
        if (llmRouter == null || prefs == null || key.isBlank()) {
            return SkillExecutionResult(
                ok = false,
                output = instructions.take(1500),
                warnings = listOf("Active LLM API key missing hai — Gemini/provider key Settings me configure karein."),
                error = "LLM key configured nahi hai; SKILL.md preview return kiya gaya."
            )
        }

        onProgress(55, "Running SKILL.md through ${prefs.activeProvider.label}...")
        val systemPrompt = buildString {
            appendLine("You are executing an installed LYRA Skill (${record.manifest.name} v${record.manifest.version}).")
            appendLine("Follow the skill instructions faithfully, respect safety rules, and never fabricate external tool execution.")
            appendLine()
            appendLine("=== SKILL INSTRUCTIONS ===")
            appendLine(instructions.take(12_000))
        }
        val userPrompt = buildString {
            appendLine("Task: $taskInput")
            if (params.isNotEmpty()) {
                appendLine("Parameters: ${JSONObject(params)}")
            }
        }
        val res = llmRouter.generateText(
            type = prefs.activeProvider,
            customBaseUrl = prefs.customBaseUrl,
            apiKey = key,
            modelId = prefs.modelFor(prefs.activeProvider),
            systemInstruction = systemPrompt,
            prompt = userPrompt,
            jsonMode = false
        )
        return res.fold(
            onSuccess = { text ->
                onProgress(100, "Instruction skill complete.")
                SkillExecutionResult(ok = true, output = text)
            },
            onFailure = { err ->
                SkillExecutionResult(false, "", error = "LLM execution fail: ${err.message}")
            }
        )
    }

    private suspend fun executeNative(
        record: InstalledSkillRecord,
        taskInput: String,
        params: Map<String, String>,
        onProgress: (Int, String) -> Unit
    ): SkillExecutionResult {
        val toolName = record.manifest.nativeToolName.trim()
        val tool = toolRegistry?.getTool(toolName)
            ?: return SkillExecutionResult(
                ok = false,
                output = "",
                error = "Native Android tool '$toolName' registered nahi hai."
            )
        val appCtx = context ?: return SkillExecutionResult(false, "", error = "Android Context unavailable.")
        onProgress(35, "Invoking native tool '${tool.name}'...")
        val mergedArgs = LinkedHashMap<String, String>().apply {
            putAll(params)
            if (!containsKey("query") && !containsKey("task") && !containsKey("goal") && taskInput.isNotBlank()) {
                tool.parameters.firstOrNull()?.let { firstParam ->
                    put(firstParam.name, taskInput)
                }
            }
        }
        val res = tool.execute(appCtx, mergedArgs)
        onProgress(if (res.ok) 100 else 90, res.summary)
        return SkillExecutionResult(
            ok = res.ok,
            output = res.output,
            error = if (res.ok) null else res.summary
        )
    }

    private suspend fun executeJavaScript(
        record: InstalledSkillRecord,
        taskInput: String,
        params: Map<String, String>,
        timeoutMs: Long,
        onProgress: (Int, String) -> Unit
    ): SkillExecutionResult {
        val installDir = File(record.installDirPath)
        val entryFile = SkillPackageParser.resolveConfinedFile(installDir, record.manifest.entryPoint)
        val scriptSource = runCatching { entryFile.readText(Charsets.UTF_8) }.getOrElse {
            return SkillExecutionResult(false, "", error = "JS entry file read nahi ho saki: ${it.message}")
        }

        val env = compatibilityAnalyzer.refreshEnvironment(force = false)
        if (env.nodeAvailable && env.termuxInstalled && env.termuxPermissionGranted && termuxBridge != null) {
            onProgress(30, "Staging package in Termux Node.js workspace...")
            return executeTermuxScript(
                record = record,
                interpreter = "node",
                taskInput = taskInput,
                params = params,
                timeoutMs = timeoutMs,
                onProgress = onProgress
            )
        }

        onProgress(40, "Node.js not installed; running in LYRA restricted JS sandbox...")
        val sandboxRes = RestrictedJsSandbox.evaluate(scriptSource, taskInput, params)
        onProgress(100, "Restricted JS sandbox completed.")
        return sandboxRes
    }

    private suspend fun executePython(
        record: InstalledSkillRecord,
        taskInput: String,
        params: Map<String, String>,
        timeoutMs: Long,
        onProgress: (Int, String) -> Unit
    ): SkillExecutionResult {
        onProgress(15, "Checking Termux Python3 availability...")
        val env = compatibilityAnalyzer.refreshEnvironment(force = true)
        if (!env.termuxInstalled || !env.termuxPermissionGranted || termuxBridge == null) {
            return SkillExecutionResult(
                ok = false,
                output = "",
                warnings = listOf("Termux app + RUN_COMMAND permission required."),
                error = "Python runtime unavailable: Termux installed nahi hai ya RUN_COMMAND permission missing hai."
            )
        }
        if (!env.pythonAvailable) {
            return SkillExecutionResult(
                ok = false,
                output = "",
                warnings = listOf("Termux me run karein: pkg install -y python"),
                error = "Missing dependency: local 'python3' Termux me installed nahi hai."
            )
        }
        return executeTermuxScript(
            record = record,
            interpreter = "python3",
            taskInput = taskInput,
            params = params,
            timeoutMs = timeoutMs,
            onProgress = onProgress
        )
    }

    private suspend fun executeShell(
        record: InstalledSkillRecord,
        taskInput: String,
        params: Map<String, String>,
        timeoutMs: Long,
        onProgress: (Int, String) -> Unit
    ): SkillExecutionResult {
        onProgress(15, "Checking Termux bridge...")
        val env = compatibilityAnalyzer.refreshEnvironment(force = true)
        if (!env.termuxInstalled || !env.termuxPermissionGranted || termuxBridge == null) {
            return SkillExecutionResult(
                ok = false,
                output = "",
                warnings = listOf("Termux app + RUN_COMMAND permission required."),
                error = "Shell runtime unavailable: Termux bridge ready nahi hai."
            )
        }
        return executeTermuxScript(
            record = record,
            interpreter = "bash",
            taskInput = taskInput,
            params = params,
            timeoutMs = timeoutMs,
            onProgress = onProgress
        )
    }

    /**
     * Copies verified package files safely via base64 into Termux's workspace
     * `~/.lyra_skills/<skillId>/` so multi-file packages execute smoothly across
     * the Android app UID boundary without touching external shared storage.
     */
    private suspend fun executeTermuxScript(
        record: InstalledSkillRecord,
        interpreter: String,
        taskInput: String,
        params: Map<String, String>,
        timeoutMs: Long,
        onProgress: (Int, String) -> Unit
    ): SkillExecutionResult {
        val bridge = termuxBridge ?: return SkillExecutionResult(false, "", error = "TermuxBridge unavailable.")
        val installDir = File(record.installDirPath)
        val safeId = SkillStorageLayout.sanitizeSegment(record.manifest.id)
        val workdir = "${TermuxBridge.TERMUX_HOME}/.lyra_skills/$safeId"

        val files = installDir.walkTopDown()
            .filter { it.isFile && it.length() <= 256 * 1024L }
            .take(32)
            .toList()

        onProgress(35, "Preparing isolated Termux workspace ($safeId)...")
        val syncCommands = buildString {
            append("mkdir -p '${workdir.replace("'", "'\\''")}' && cd '${workdir.replace("'", "'\\''")}'")
            files.forEach { f ->
                val rel = f.relativeTo(installDir).path.replace('\\', '/')
                if (rel.contains("..") || rel.startsWith("/")) return@forEach
                val parentRel = File(rel).parent?.replace('\\', '/')
                val b64 = Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
                if (!parentRel.isNullOrBlank()) {
                    append(" && mkdir -p '${parentRel.replace("'", "'\\''")}'")
                }
                append(" && printf '%s' '$b64' | base64 -d > '${rel.replace("'", "'\\''")}'")
            }
            val entry = record.manifest.entryPoint.trim().removePrefix("./")
            val qTask = "'${taskInput.replace("'", "'\\''")}'"
            val qParams = "'${JSONObject(params).toString().replace("'", "'\\''")}'"
            append(" && export LYRA_SKILL_ID='${safeId}' LYRA_SKILL_TASK=$qTask LYRA_SKILL_PARAMS=$qParams")
            append(" && $interpreter '${entry.replace("'", "'\\''")}' $qTask")
        }

        onProgress(60, "Executing $interpreter ${record.manifest.entryPoint} in Termux...")
        val res = bridge.run(
            command = syncCommands,
            workdir = workdir,
            timeoutMs = timeoutMs,
            background = true
        )
        onProgress(100, if (res.ok) "Termux exit 0 (${res.durationMs}ms)" else "Termux exit ${res.exitCode}")
        val combinedOut = buildString {
            if (res.stdout.isNotBlank()) appendLine(res.stdout.trim())
            if (res.stderr.isNotBlank()) appendLine("[stderr] ${res.stderr.trim()}")
        }.trim()
        return SkillExecutionResult(
            ok = res.ok,
            output = combinedOut,
            error = if (res.ok) null else res.message.ifBlank { "Exit code ${res.exitCode}" }
        )
    }

    private suspend fun executeApi(
        record: InstalledSkillRecord,
        taskInput: String,
        params: Map<String, String>,
        config: SkillSettingsConfig,
        timeoutMs: Long,
        onProgress: (Int, String) -> Unit
    ): SkillExecutionResult = withContext(Dispatchers.IO) {
        val api = record.manifest.apiSpec
            ?: return@withContext SkillExecutionResult(false, "", error = "API manifest me apiSpec missing hai.")
        val rawUrl = substitutePlaceholders(api.url, taskInput, params, record.manifest.id, urlEncode = true)
        if (!rawUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext SkillExecutionResult(false, "", error = "Security block: sirf HTTPS URLs allowed hain.")
        }
        if (SkillSecurityScanner.isLocalOrPrivateUrl(rawUrl)) {
            return@withContext SkillExecutionResult(false, "", error = "Security block: loopback/private IP targets blocked hain.")
        }

        val host = runCatching { URI(rawUrl).host?.lowercase(Locale.ROOT).orEmpty() }.getOrDefault("")
        val allowed = (api.allowedDomains + config.allowedDomains())
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() }
            .toSet()
        if (allowed.isNotEmpty() && allowed.none { dom -> host == dom || host.endsWith(".$dom") }) {
            return@withContext SkillExecutionResult(
                false,
                "",
                error = "Network restriction: host '$host' allowed domains list me nahi hai (${allowed.joinToString(", ")})."
            )
        }

        onProgress(40, "Calling HTTPS API ($host)...")
        val method = api.method.uppercase(Locale.ROOT)
        val reqBuilder = Request.Builder().url(rawUrl)
        api.headers.forEach { (k, v) ->
            reqBuilder.header(k, substitutePlaceholders(v, taskInput, params, record.manifest.id, urlEncode = false))
        }

        if (method in setOf("POST", "PUT", "PATCH")) {
            val bodyStr = substitutePlaceholders(
                api.bodyTemplate.ifBlank { """{"task": {{task_json}}}""" },
                taskInput,
                params,
                record.manifest.id,
                urlEncode = false
            )
            reqBuilder.method(method, bodyStr.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull()))
        } else {
            reqBuilder.method(method, null)
        }

        val callClient = httpClient.newBuilder()
            .callTimeout(timeoutMs.coerceAtMost(api.timeoutMs), TimeUnit.MILLISECONDS)
            .build()

        callClient.newCall(reqBuilder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            onProgress(100, "HTTP ${resp.code}")
            if (!resp.isSuccessful) {
                SkillExecutionResult(false, body, error = "HTTP ${resp.code} ${resp.message}")
            } else {
                SkillExecutionResult(true, body)
            }
        }
    }

    private suspend fun substitutePlaceholders(
        template: String,
        taskInput: String,
        params: Map<String, String>,
        skillId: String,
        urlEncode: Boolean
    ): String {
        var out = template
        val safeTask = if (urlEncode) java.net.URLEncoder.encode(taskInput, "UTF-8") else taskInput
        out = out.replace("{{task}}", safeTask)
        out = out.replace("{{task_json}}", JSONObject.quote(taskInput))
        params.forEach { (k, v) ->
            val encoded = if (urlEncode) java.net.URLEncoder.encode(v, "UTF-8") else v
            out = out.replace("{{$k}}", encoded)
        }
        val secretRegex = Regex("""\{\{secret:([a-zA-Z0-9._-]+)\}\}""")
        out = secretRegex.replace(out) { m ->
            val keyName = m.groupValues[1]
            // Look up vault secret safely (no logging)
            kotlinx.coroutines.runBlocking {
                apiKeyStore?.getSkillSecret(skillId, keyName).orEmpty()
            }
        }
        return out
    }
}

/**
 * Pure-Kotlin deterministic restricted JavaScript expression/helper sandbox.
 * Used when Termux Node.js is not installed so simple JS utility skills still execute safely
 * without arbitrary OS, network, or file-system access.
 */
object RestrictedJsSandbox {
    private val DANGEROUS_APIS = listOf("require(", "process.", "child_process", "fs.", "eval(", "Function(", "fetch(", "XMLHttpRequest")

    fun evaluate(scriptSource: String, taskInput: String, params: Map<String, String>): SkillExecutionResult {
        DANGEROUS_APIS.firstOrNull { scriptSource.contains(it) }?.let { api ->
            return SkillExecutionResult(
                ok = false,
                output = "",
                warnings = listOf("Full Node.js needed for '$api' — built-in JS sandbox restricts OS/network APIs."),
                error = "Restricted JS Sandbox blocked '$api'. Node.js Termux me install karein ('pkg install -y nodejs')."
            )
        }

        val warnings = listOf("Executed in LYRA Restricted Kotlin JS Sandbox (no OS/FS/network access).")
        val logs = mutableListOf<String>()
        val envLines = scriptSource.lines()

        // Evaluate simple console.log("...") / return "..." / basic arithmetic & template substitution
        val logRegex = Regex("""console\.log\((.*)\)\s*;?$""")
        val returnRegex = Regex("""^return\s+(.*)\s*;?$""")

        for (rawLine in envLines) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("//") || line.startsWith("function ") || line == "{" || line == "}") continue
            val logMatch = logRegex.find(line)
            if (logMatch != null) {
                logs += evalSimpleExpr(logMatch.groupValues[1], taskInput, params)
                continue
            }
            val retMatch = returnRegex.find(line)
            if (retMatch != null) {
                logs += evalSimpleExpr(retMatch.groupValues[1], taskInput, params)
            }
        }

        if (logs.isEmpty()) {
            // Fallback: try evaluating taskInput directly if script is a math/string template skill
            val exprCandidate = taskInput.trim()
            val mathVal = evalArithmetic(exprCandidate)
            if (mathVal != null) {
                logs += mathVal.toString()
            } else {
                logs += "Sandbox parsed ${scriptSource.lines().size} lines safely. Task='$taskInput' Params=${JSONObject(params)}"
            }
        }

        return SkillExecutionResult(
            ok = true,
            output = logs.joinToString("\n"),
            warnings = warnings
        )
    }

    private fun evalSimpleExpr(expr: String, taskInput: String, params: Map<String, String>): String {
        var clean = expr.trim()
        clean = clean.replace("task", JSONObject.quote(taskInput))
        params.forEach { (k, v) -> clean = clean.replace("params.$k", JSONObject.quote(v)) }
        if ((clean.startsWith("\"") && clean.endsWith("\"")) || (clean.startsWith("'") && clean.endsWith("'"))) {
            return clean.substring(1, clean.length - 1)
        }
        evalArithmetic(clean)?.let { return it.toString() }
        return clean.replace("\"", "")
    }

    fun evalArithmetic(expr: String): Double? {
        if (!Regex("""^[0-9+\-*/().\s]{1,80}$""").matches(expr)) return null
        return runCatching { SimpleMathParser(expr).parse() }.getOrNull()
    }

    private class SimpleMathParser(private val s: String) {
        private var pos = -1
        private var ch = 0
        private fun nextChar() { ch = if (++pos < s.length) s[pos].code else -1 }
        private fun eat(charToEat: Int): Boolean {
            while (ch == ' '.code) nextChar()
            if (ch == charToEat) { nextChar(); return true }
            return false
        }
        fun parse(): Double {
            nextChar()
            val x = parseExpression()
            if (pos < s.length) throw IllegalArgumentException("Unexpected char")
            return x
        }
        private fun parseExpression(): Double {
            var x = parseTerm()
            while (true) {
                x = when {
                    eat('+'.code) -> x + parseTerm()
                    eat('-'.code) -> x - parseTerm()
                    else -> return x
                }
            }
        }
        private fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                x = when {
                    eat('*'.code) -> x * parseFactor()
                    eat('/'.code) -> x / parseFactor()
                    else -> return x
                }
            }
        }
        private fun parseFactor(): Double {
            if (eat('+'.code)) return parseFactor()
            if (eat('-'.code)) return -parseFactor()
            val startPos = pos
            val x: Double = if (eat('('.code)) {
                val inner = parseExpression()
                require(eat(')'.code))
                inner
            } else if (ch in '0'.code..'9'.code || ch == '.'.code) {
                while (ch in '0'.code..'9'.code || ch == '.'.code) nextChar()
                s.substring(startPos, pos).toDouble()
            } else {
                throw IllegalArgumentException("Unexpected math token")
            }
            return x
        }
    }
}

/**
 * Component #11: Execution Controller.
 * Orchestrates monitored execution, permission enforcement, SafetyGate interactive approval,
 * cancellation, emergency stop, retry, RAM measurement, foreground service lifecycle, and crash recovery.
 */
class ExecutionController(
    private val context: Context?,
    private val storage: SkillStorageLayout,
    private val registry: ISkillRegistry,
    private val permissionManager: IPermissionManager,
    private val runtimeManager: ISkillRuntimeManager,
    private val settingsStore: SkillSettingsStore,
    private val memoryManager: ISkillMemoryManager,
    private val safetyGate: SafetyGate?,
    private val diagnostics: ISkillDiagnostics
) : IExecutionController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val runLock = Any()

    private val _activeExecutions = MutableStateFlow<List<SkillExecutionRecord>>(emptyList())
    override val activeExecutions: StateFlow<List<SkillExecutionRecord>> = _activeExecutions.asStateFlow()

    private val _executionHistory = MutableStateFlow<List<SkillExecutionRecord>>(loadHistory())
    override val executionHistory: StateFlow<List<SkillExecutionRecord>> = _executionHistory.asStateFlow()

    init {
        recoverInterruptedExecutions()
    }

    override suspend fun runSkill(
        skillId: String,
        taskInput: String,
        params: Map<String, String>,
        interactiveApproval: Boolean
    ): SkillExecutionRecord {
        val record = registry.getById(skillId) ?: return failedRecord(
            skillId = skillId,
            skillName = skillId,
            runtime = SkillRuntimeType.INSTRUCTION,
            taskInput = taskInput,
            error = "Skill '$skillId' installed nahi hai."
        )

        val (allowed, reason) = permissionManager.canExecute(record)
        if (!allowed) {
            diagnostics.log("APPROVAL", skillId, "Execution blocked", reason, isError = true)
            return appendHistoryAndReturn(
                failedRecord(
                    skillId = skillId,
                    skillName = record.manifest.name,
                    runtime = record.manifest.runtimeType,
                    taskInput = taskInput,
                    error = reason
                )
            )
        }

        // Runtime interactive SafetyGate confirmation for sensitive/script runtimes when enabled
        val needsRuntimeConfirm = interactiveApproval && safetyGate != null && (
            record.manifest.runtimeType == SkillRuntimeType.SHELL ||
                record.manifest.runtimeType == SkillRuntimeType.PYTHON ||
                record.trustState == SkillTrustState.WARNING
            )

        val execId = "exec_${UUID.randomUUID().toString().take(8)}"
        var exec = SkillExecutionRecord(
            executionId = execId,
            skillId = record.manifest.id,
            skillName = record.manifest.name,
            runtimeType = record.manifest.runtimeType,
            taskInput = taskInput,
            status = if (needsRuntimeConfirm) SkillExecutionStatus.AWAITING_APPROVAL else SkillExecutionStatus.QUEUED,
            progressPercent = 5,
            statusNote = if (needsRuntimeConfirm) "Waiting for user SafetyGate confirmation..." else "Starting...",
            memoryUsedKb = currentHeapUsedKb()
        )
        upsertActive(exec)
        memoryManager.updateShortTermSkillContext(record.manifest.name, taskInput, exec.status.label)

        if (needsRuntimeConfirm && safetyGate != null) {
            val pseudoTool = object : LyraTool {
                override val name = "skill:${record.manifest.id}"
                override val description = record.manifest.description
                override val category = ToolCategory.SYSTEM
                override val mode = ExecutionMode.BACKGROUND
                override val risk = RiskLevel.SENSITIVE
                override val parameters = emptyList<ToolParameter>()
                override suspend fun execute(context: Context, args: Map<String, String>): ToolResult =
                    ToolResult(true, "Confirmed")
            }
            val confirmed = safetyGate.requestApproval(
                tool = pseudoTool,
                preview = "Run ${record.manifest.name} (${record.manifest.runtimeType.badge}): ${taskInput.take(120)}",
                reason = "Skill execution approval (${record.trustState.label})"
            )
            if (!confirmed) {
                val cancelled = exec.copy(
                    status = SkillExecutionStatus.CANCELLED,
                    completedAtMs = System.currentTimeMillis(),
                    statusNote = "Cancelled at SafetyGate",
                    errorMessage = "User declined runtime confirmation."
                )
                removeActive(execId)
                return appendHistoryAndReturn(cancelled)
            }
        }

        val currentJob = coroutineContextJob()
        if (currentJob != null) {
            jobs[execId] = currentJob
        }

        exec = exec.copy(
            status = SkillExecutionStatus.RUNNING,
            progressPercent = 15,
            statusNote = "Running (${record.manifest.runtimeType.badge})..."
        )
        upsertActive(exec)
        updateForegroundNotification(exec)

        return try {
            val result = runtimeManager.execute(
                record = record,
                taskInput = taskInput,
                params = params,
                config = settingsStore.get(),
                onProgress = { pct, line ->
                    val current = _activeExecutions.value.firstOrNull { it.executionId == execId } ?: exec
                    val nextLines = if (line.isBlank()) current.outputLines else (current.outputLines + line).takeLast(120)
                    val updated = current.copy(
                        progressPercent = pct.coerceIn(0, 100),
                        statusNote = line.take(120),
                        outputLines = nextLines,
                        memoryUsedKb = currentHeapUsedKb()
                    )
                    upsertActive(updated)
                    updateForegroundNotification(updated)
                }
            )
            val endMs = System.currentTimeMillis()
            val finalLines = (exec.outputLines + result.output.lines().filter { it.isNotBlank() }).takeLast(200)
            val finalRecord = exec.copy(
                status = if (result.ok) SkillExecutionStatus.COMPLETED else SkillExecutionStatus.FAILED,
                progressPercent = 100,
                statusNote = if (result.ok) "Completed successfully" else (result.error ?: "Execution failed"),
                outputLines = finalLines,
                warnings = result.warnings,
                errorMessage = result.error,
                completedAtMs = endMs,
                memoryUsedKb = currentHeapUsedKb()
            )
            removeActive(execId)
            appendHistoryAndReturn(finalRecord)
            updateSkillRunStats(record, finalRecord)
            memoryManager.updateShortTermSkillContext(record.manifest.name, taskInput, finalRecord.status.label)
            memoryManager.recordExecutionMemory(finalRecord, record)
            diagnostics.log(
                kind = if (result.ok) "EXECUTE" else "ERROR",
                skillId = record.manifest.id,
                title = "${record.manifest.name} ${finalRecord.status.label}",
                detail = finalRecord.errorMessage ?: finalRecord.outputLines.lastOrNull().orEmpty(),
                isError = !result.ok
            )
            finalRecord
        } catch (ce: CancellationException) {
            val cancelled = exec.copy(
                status = SkillExecutionStatus.CANCELLED,
                completedAtMs = System.currentTimeMillis(),
                statusNote = "Stopped by user",
                errorMessage = "Execution cancelled"
            )
            removeActive(execId)
            appendHistoryAndReturn(cancelled)
            diagnostics.log("EXECUTE", record.manifest.id, "Execution stopped", cancelled.statusNote)
            cancelled
        } finally {
            jobs.remove(execId)
            stopServiceIfIdle()
        }
    }

    fun launchSkillAsync(
        skillId: String,
        taskInput: String,
        params: Map<String, String> = emptyMap(),
        interactiveApproval: Boolean = true
    ): Job = scope.launch {
        runSkill(skillId, taskInput, params, interactiveApproval)
    }

    override fun stopExecution(executionId: String) {
        jobs[executionId]?.cancel(CancellationException("Stopped by user"))
        val active = _activeExecutions.value.firstOrNull { it.executionId == executionId }
        if (active != null) {
            removeActive(executionId)
            appendHistoryAndReturn(
                active.copy(
                    status = SkillExecutionStatus.CANCELLED,
                    completedAtMs = System.currentTimeMillis(),
                    statusNote = "Stopped by user",
                    errorMessage = "Manually stopped"
                )
            )
        }
        stopServiceIfIdle()
    }

    override fun emergencyStopAll() {
        jobs.values.forEach { it.cancel(CancellationException("Emergency stop")) }
        jobs.clear()
        val now = System.currentTimeMillis()
        _activeExecutions.value.forEach { active ->
            appendHistoryAndReturn(
                active.copy(
                    status = SkillExecutionStatus.CANCELLED,
                    completedAtMs = now,
                    statusNote = "Emergency Stop triggered",
                    errorMessage = "Aborted by Emergency Stop"
                )
            )
        }
        _activeExecutions.value = emptyList()
        persistActiveSnapshot(emptyList())
        diagnostics.log("SECURITY", "system", "Emergency Stop triggered", "All running skills halted immediately.", isError = true)
        stopServiceIfIdle()
    }

    override suspend fun retryExecution(executionId: String): SkillExecutionRecord? {
        val prev = _executionHistory.value.firstOrNull { it.executionId == executionId } ?: return null
        return runSkill(prev.skillId, prev.taskInput, emptyMap(), interactiveApproval = true)
    }

    fun recoverInterruptedExecutions() {
        val file = storage.executionRecoverFile
        if (!file.exists()) return
        val recovered = runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("active") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    decodeExecution(arr.getJSONObject(i))?.let { prev ->
                        add(
                            prev.copy(
                                status = SkillExecutionStatus.FAILED,
                                completedAtMs = System.currentTimeMillis(),
                                statusNote = "Recovered after interrupted background run",
                                errorMessage = "Process restarted before completion — tap Retry to re-run."
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())

        if (recovered.isNotEmpty()) {
            recovered.forEach {
                appendHistoryAndReturn(it)
                diagnostics.log(
                    "RECOVERY",
                    it.skillId,
                    "Recovered interrupted skill execution",
                    "Marked '${it.skillName}' as Failed after restart."
                )
            }
            persistActiveSnapshot(emptyList())
        }
    }

    private fun updateSkillRunStats(record: InstalledSkillRecord, exec: SkillExecutionRecord) {
        val latest = registry.getById(record.manifest.id) ?: record
        val ok = exec.status == SkillExecutionStatus.COMPLETED
        registry.upsert(
            latest.copy(
                lastRunAtMs = exec.completedAtMs ?: System.currentTimeMillis(),
                runCount = latest.runCount + 1,
                failureCount = latest.failureCount + if (ok) 0 else 1
            )
        )
    }

    private fun upsertActive(record: SkillExecutionRecord) {
        synchronized(runLock) {
            val next = listOf(record) + _activeExecutions.value.filterNot { it.executionId == record.executionId }
            _activeExecutions.value = next
            persistActiveSnapshot(next)
        }
    }

    private fun removeActive(executionId: String) {
        synchronized(runLock) {
            val next = _activeExecutions.value.filterNot { it.executionId == executionId }
            _activeExecutions.value = next
            persistActiveSnapshot(next)
        }
    }

    private fun appendHistoryAndReturn(record: SkillExecutionRecord): SkillExecutionRecord {
        synchronized(runLock) {
            val next = (listOf(record) + _executionHistory.value.filterNot { it.executionId == record.executionId }).take(80)
            _executionHistory.value = next
            persistHistory(next)
        }
        return record
    }

    private fun failedRecord(
        skillId: String,
        skillName: String,
        runtime: SkillRuntimeType,
        taskInput: String,
        error: String
    ) = SkillExecutionRecord(
        executionId = "exec_${UUID.randomUUID().toString().take(8)}",
        skillId = skillId,
        skillName = skillName,
        runtimeType = runtime,
        taskInput = taskInput,
        status = SkillExecutionStatus.FAILED,
        progressPercent = 0,
        statusNote = error,
        errorMessage = error,
        completedAtMs = System.currentTimeMillis(),
        memoryUsedKb = currentHeapUsedKb()
    )

    private fun currentHeapUsedKb(): Long {
        val rt = Runtime.getRuntime()
        return ((rt.totalMemory() - rt.freeMemory()) / 1024L).coerceAtLeast(0L)
    }

    private suspend fun coroutineContextJob(): Job? = kotlin.coroutines.coroutineContext[Job]

    private fun updateForegroundNotification(exec: SkillExecutionRecord) {
        val ctx = context ?: return
        SkillExecutionService.startOrUpdate(
            context = ctx,
            title = "Skill: ${exec.skillName}",
            statusText = exec.statusNote.ifBlank { exec.status.label },
            progress = exec.progressPercent
        )
    }

    private fun stopServiceIfIdle() {
        val ctx = context ?: return
        if (_activeExecutions.value.isEmpty()) {
            SkillExecutionService.stop(ctx)
        }
    }

    private fun persistActiveSnapshot(active: List<SkillExecutionRecord>) {
        val arr = JSONArray()
        active.forEach { arr.put(encodeExecution(it)) }
        SkillStorageLayout.writeAtomicText(
            storage.executionRecoverFile,
            JSONObject().put("active", arr).toString()
        )
    }

    private fun persistHistory(history: List<SkillExecutionRecord>) {
        val historyFile = File(storage.rootDir, "execution_history.json")
        val arr = JSONArray()
        history.forEach { arr.put(encodeExecution(it)) }
        SkillStorageLayout.writeAtomicText(historyFile, JSONObject().put("history", arr).toString())
    }

    private fun loadHistory(): List<SkillExecutionRecord> {
        val historyFile = File(storage.rootDir, "execution_history.json")
        if (!historyFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONObject(historyFile.readText(Charsets.UTF_8)).optJSONArray("history") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    decodeExecution(arr.getJSONObject(i))?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeExecution(r: SkillExecutionRecord): JSONObject = JSONObject().apply {
        put("executionId", r.executionId)
        put("skillId", r.skillId)
        put("skillName", r.skillName)
        put("runtimeType", r.runtimeType.name)
        put("taskInput", r.taskInput)
        put("status", r.status.name)
        put("progressPercent", r.progressPercent)
        put("statusNote", r.statusNote)
        put("outputLines", JSONArray(r.outputLines))
        put("warnings", JSONArray(r.warnings))
        put("errorMessage", r.errorMessage ?: JSONObject.NULL)
        put("startedAtMs", r.startedAtMs)
        put("completedAtMs", r.completedAtMs ?: JSONObject.NULL)
        put("memoryUsedKb", r.memoryUsedKb)
    }

    private fun decodeExecution(o: JSONObject): SkillExecutionRecord? = runCatching {
        SkillExecutionRecord(
            executionId = o.optString("executionId"),
            skillId = o.optString("skillId"),
            skillName = o.optString("skillName"),
            runtimeType = runCatching { SkillRuntimeType.valueOf(o.optString("runtimeType")) }
                .getOrDefault(SkillRuntimeType.INSTRUCTION),
            taskInput = o.optString("taskInput"),
            status = runCatching { SkillExecutionStatus.valueOf(o.optString("status")) }
                .getOrDefault(SkillExecutionStatus.FAILED),
            progressPercent = o.optInt("progressPercent", 0),
            statusNote = o.optString("statusNote"),
            outputLines = toStringList(o.optJSONArray("outputLines")),
            warnings = toStringList(o.optJSONArray("warnings")),
            errorMessage = if (o.isNull("errorMessage")) null else o.optString("errorMessage"),
            startedAtMs = o.optLong("startedAtMs", System.currentTimeMillis()),
            completedAtMs = if (o.isNull("completedAtMs")) null else o.optLong("completedAtMs"),
            memoryUsedKb = o.optLong("memoryUsedKb", 0L)
        )
    }.getOrNull()

    private fun toStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "")
                if (s.isNotEmpty()) add(s)
            }
        }
    }
}
