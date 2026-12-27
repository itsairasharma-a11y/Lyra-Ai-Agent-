package com.lyra.ai.core.termux

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.lyra.ai.core.coding.SecretRedactor
import com.lyra.ai.core.data.db.LyraDao
import com.lyra.ai.core.data.db.TermuxLogEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class TermuxFailureReason {
    NONE,
    TERMUX_NOT_INSTALLED,
    API_NOT_INSTALLED,
    PERMISSION_NOT_GRANTED,
    ALLOW_EXTERNAL_APPS_DISABLED,
    TERMUX_NEVER_OPENED,
    TIMEOUT,
    COMMAND_FAILED
}

data class TermuxResult(
    val ok: Boolean,
    val stdout: String = "",
    val stderr: String = "",
    val exitCode: Int = -1,
    val durationMs: Long = 0L,
    val failureReason: TermuxFailureReason = TermuxFailureReason.NONE,
    val message: String = ""
)

data class TermuxStatusCheck(
    val termuxInstalled: Boolean,
    val termuxApiInstalled: Boolean,
    val hasRunCommandPermission: Boolean,
    val lastSelfTest: TermuxResult? = null
)

data class TermuxDiagnostics(
    val installed: Boolean,
    val versionName: String = "",
    val versionCode: Long = -1L,
    val runCommandServiceResolved: Boolean = false,
    val hasRunCommandPermission: Boolean = false,
    val termuxApiInstalled: Boolean = false,
    val compatibilityNote: String = ""
)

data class TermuxEnvReport(
    val tools: Map<String, Boolean> = emptyMap(),
    val rawSummary: String = "",
    val checkedAtMs: Long = System.currentTimeMillis()
) {
    fun formatForPrompt(): String {
        if (tools.isEmpty()) return rawSummary.ifBlank { "Environment not checked yet." }
        val installed = tools.filterValues { it }.keys.sorted()
        val missing = tools.filterValues { !it }.keys.sorted()
        return buildString {
            append("Installed tools: ")
            append(if (installed.isEmpty()) "none detected" else installed.joinToString(", "))
            if (missing.isNotEmpty()) {
                append("\nNot installed (can install with pkg install -y <pkg>): ")
                append(missing.joinToString(", "))
            }
        }
    }
}

/**
 * Official Termux RUN_COMMAND bridge sending intents to com.termux.app.RunCommandService.
 * Caps output to ~20 KB, selects smart timeouts per command type, supports visible live
 * terminal execution, bootstraps a clean Termux env, and logs every execution to Room.
 */
class TermuxBridge(
    private val context: Context,
    private val dao: LyraDao
) {
    fun isTermuxInstalled(): Boolean = isPackageInstalled(TERMUX_PACKAGE)

    fun isTermuxApiInstalled(): Boolean = isPackageInstalled(TERMUX_API_PACKAGE)

    fun hasRunCommandPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, RUN_COMMAND_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED

    fun getStatusCheck(lastTest: TermuxResult? = null): TermuxStatusCheck = TermuxStatusCheck(
        termuxInstalled = isTermuxInstalled(),
        termuxApiInstalled = isTermuxApiInstalled(),
        hasRunCommandPermission = hasRunCommandPermission(),
        lastSelfTest = lastTest
    )

    fun openTermuxApp(): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(TERMUX_PACKAGE) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(launch) }.isSuccess
    }

    /**
     * Checks installed Termux version, RunCommandService resolution, permission, and API compatibility.
     */
    @Suppress("DEPRECATION")
    fun getTermuxDiagnostics(): TermuxDiagnostics {
        val pkgInfo = runCatching { context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0) }.getOrNull()
        if (pkgInfo == null) {
            return TermuxDiagnostics(
                installed = false,
                compatibilityNote = "Termux installed nahi hai (F-Droid/GitHub release 0.118+ recommended)."
            )
        }
        val versionName = pkgInfo.versionName.orEmpty()
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            pkgInfo.versionCode.toLong()
        }
        val probeIntent = Intent(ACTION_RUN_COMMAND).apply {
            component = ComponentName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
        }
        val resolved = runCatching {
            context.packageManager.resolveService(probeIntent, 0) != null
        }.getOrDefault(false)
        val hasPerm = hasRunCommandPermission()
        val apiInstalled = isTermuxApiInstalled()
        val note = when {
            !resolved -> "Termux v$versionName mila, par RunCommandService resolve nahi hui. F-Droid/GitHub latest Termux build check karo."
            !hasPerm -> "Termux v$versionName ready, par RUN_COMMAND permission missing hai."
            else -> "Termux v$versionName (code $versionCode) RUN_COMMAND compatible."
        }
        return TermuxDiagnostics(
            installed = true,
            versionName = versionName,
            versionCode = versionCode,
            runCommandServiceResolved = resolved,
            hasRunCommandPermission = hasPerm,
            termuxApiInstalled = apiInstalled,
            compatibilityNote = note
        )
    }

    /**
     * Runs the full Termux Tool Discovery probe and returns real executable paths & versions.
     * Never assumes a previously cached tool is still installed.
     */
    suspend fun discoverTools(): ToolDiscoveryReport {
        if (!isTermuxInstalled() || !hasRunCommandPermission()) {
            return ToolDiscoveryReport(rawError = "Termux unavailable or RUN_COMMAND permission missing.")
        }
        val res = run(TermuxToolDiscovery.buildProbeCommand(), timeoutMs = 20_000L)
        if (!res.ok) {
            return ToolDiscoveryReport(rawError = res.message.ifBlank { res.stderr })
        }
        return TermuxToolDiscovery.parseOutput(res.stdout)
    }

    suspend fun selfTest(): TermuxResult {
        if (!isTermuxInstalled()) {
            return TermuxResult(
                ok = false,
                failureReason = TermuxFailureReason.TERMUX_NOT_INSTALLED,
                message = "Termux installed nahi hai. F-Droid ya GitHub releases se Termux install karo."
            )
        }
        if (!hasRunCommandPermission()) {
            return TermuxResult(
                ok = false,
                failureReason = TermuxFailureReason.PERMISSION_NOT_GRANTED,
                message = "RUN_COMMAND permission granted nahi hai. App Info → Permissions me allow karo ya Shizuku se grant karo."
            )
        }
        val res = run("echo lyra-check && pwd && uname -m", timeoutMs = 15_000L)
        if (!res.ok || res.exitCode != 0 || !res.stdout.contains("lyra-check")) {
            return res
        }
        // Optional Termux:API probe — never mark core Termux bridge broken if Termux:API is absent.
        if (!isTermuxApiInstalled()) {
            return TermuxResult(
                ok = true,
                stdout = res.stdout,
                exitCode = 0,
                durationMs = res.durationMs,
                failureReason = TermuxFailureReason.NONE,
                message = "Termux bridge WORKING! (${res.durationMs}ms) · Note: Termux:API optional hai (device tools ke liye)."
            )
        }
        val apiRes = run("command -v termux-battery-status >/dev/null && termux-battery-status || echo API_PKG_MISSING", timeoutMs = 8_000L)
        val apiOk = apiRes.ok && apiRes.exitCode == 0 && apiRes.stdout.contains("percentage")
        val apiNote = when {
            apiOk -> "Termux:API OK"
            apiRes.stdout.contains("API_PKG_MISSING") -> "termux-api pkg optional/missing"
            else -> "Termux:API timeout/unavailable"
        }
        return TermuxResult(
            ok = true,
            stdout = buildString {
                appendLine(res.stdout.trim())
                if (apiOk) append(apiRes.stdout.trim())
            }.trim(),
            exitCode = 0,
            durationMs = res.durationMs + apiRes.durationMs,
            failureReason = TermuxFailureReason.NONE,
            message = "Termux bridge WORKING! (${res.durationMs}ms) · $apiNote"
        )
    }

    suspend fun diagnoseEnvironment(): TermuxEnvReport {
        if (!isTermuxInstalled() || !hasRunCommandPermission()) {
            return TermuxEnvReport(rawSummary = "Termux unavailable or RUN_COMMAND permission missing.")
        }
        val probe = "for t in bash python3 node npm git java javac clang gcc go cargo curl wget php ruby sqlite3 make cmake; do command -v \$t >/dev/null 2>&1 && echo \"\$t=1\" || echo \"\$t=0\"; done"
        val res = run(probe, timeoutMs = 15_000L)
        if (!res.ok) {
            return TermuxEnvReport(rawSummary = "Env probe failed: ${res.message}")
        }
        val tools = parseEnvProbe(res.stdout)
        val installedCount = tools.count { it.value }
        return TermuxEnvReport(
            tools = tools,
            rawSummary = "$installedCount/${tools.size} dev tools ready in Termux"
        )
    }

    /**
     * Launches a command directly inside a visible Termux terminal session so the user can watch
     * real-time streaming output, builds, interactive CLIs, or live dev servers directly in Termux.
     * Long-running servers won't exit immediately; timeout after launchWaitMs is treated as launched.
     */
    suspend fun runInTerminal(
        command: String,
        workdir: String = TERMUX_HOME,
        launchWaitMs: Long = 3_500L
    ): TermuxResult {
        val res = run(
            command = command,
            workdir = workdir,
            timeoutMs = launchWaitMs,
            background = false,
            sessionAction = SESSION_ACTION_SWITCH_NEW,
            treatTimeoutAsLaunched = true
        )
        return res
    }

    suspend fun run(
        command: String,
        workdir: String = TERMUX_HOME,
        timeoutMs: Long = recommendedTimeoutMs(command),
        background: Boolean = true,
        sessionAction: String = SESSION_ACTION_SWITCH_NEW,
        treatTimeoutAsLaunched: Boolean = false
    ): TermuxResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        if (!isTermuxInstalled()) {
            return@withContext TermuxResult(
                ok = false,
                failureReason = TermuxFailureReason.TERMUX_NOT_INSTALLED,
                message = "Termux install nahi hai. F-Droid ya GitHub se Termux install karo."
            )
        }
        if (!hasRunCommandPermission()) {
            return@withContext TermuxResult(
                ok = false,
                failureReason = TermuxFailureReason.PERMISSION_NOT_GRANTED,
                message = "RUN_COMMAND permission allow nahi hai. App Info → Permissions me enable karo."
            )
        }

        val wrappedCommand = buildEnvWrappedCommand(command, workdir)
        val firstRes = dispatchRunCommand(
            commandPath = "$TERMUX_PREFIX/bin/bash",
            arguments = arrayOf("-c", wrappedCommand),
            rawCommandForLog = command,
            workdir = TERMUX_HOME,
            timeoutMs = timeoutMs,
            background = background,
            sessionAction = sessionAction,
            treatTimeoutAsLaunched = treatTimeoutAsLaunched,
            startMs = start
        )

        // Fallback to POSIX /bin/sh if bash is missing or failed to launch before command ran.
        val shouldFallbackToSh = !firstRes.ok &&
            firstRes.exitCode == 127 &&
            firstRes.stderr.contains("bash", ignoreCase = true) &&
            firstRes.stderr.contains("No such file", ignoreCase = true)

        val finalResult = if (shouldFallbackToSh) {
            dispatchRunCommand(
                commandPath = "$TERMUX_PREFIX/bin/sh",
                arguments = arrayOf("-c", wrappedCommand),
                rawCommandForLog = command,
                workdir = TERMUX_HOME,
                timeoutMs = timeoutMs,
                background = background,
                sessionAction = sessionAction,
                treatTimeoutAsLaunched = treatTimeoutAsLaunched,
                startMs = start
            )
        } else {
            firstRes
        }

        logToDb(command, finalResult)
        finalResult
    }

    private suspend fun dispatchRunCommand(
        commandPath: String,
        arguments: Array<String>,
        rawCommandForLog: String,
        workdir: String,
        timeoutMs: Long,
        background: Boolean,
        sessionAction: String,
        treatTimeoutAsLaunched: Boolean,
        startMs: Long
    ): TermuxResult {
        val correlationId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<TermuxResult>()
        pendingResults[correlationId] = deferred

        val callbackIntent = Intent(context, TermuxResultReceiver::class.java).apply {
            action = "com.lyra.ai.TERMUX_RESULT_$correlationId"
            putExtra(EXTRA_CORRELATION_ID, correlationId)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCodeSeq.incrementAndGet(),
            callbackIntent,
            flags
        )

        val runIntent = Intent(ACTION_RUN_COMMAND).apply {
            component = ComponentName(TERMUX_PACKAGE, RUN_COMMAND_SERVICE)
            putExtra(EXTRA_COMMAND_PATH, commandPath)
            putExtra(EXTRA_ARGUMENTS, arguments)
            putExtra(EXTRA_WORKDIR, workdir)
            putExtra(EXTRA_BACKGROUND, background)
            putExtra(EXTRA_SESSION_ACTION, sessionAction)
            putExtra(EXTRA_PENDING_INTENT, pendingIntent)
        }

        val startError = startTermuxServiceSafely(runIntent, background)
        if (startError != null) {
            pendingResults.remove(correlationId)
            return startError.copy(durationMs = System.currentTimeMillis() - startMs)
        }

        val result = try {
            withTimeoutOrNull(timeoutMs) { deferred.await() }
        } catch (ce: CancellationException) {
            pendingResults.remove(correlationId)
            throw ce
        }
        pendingResults.remove(correlationId)
        val elapsed = System.currentTimeMillis() - startMs

        if (result == null && treatTimeoutAsLaunched) {
            return TermuxResult(
                ok = true,
                stdout = "Live session opened in Termux: $rawCommandForLog",
                exitCode = 0,
                durationMs = elapsed,
                failureReason = TermuxFailureReason.NONE,
                message = "Termux me live terminal session khul gaya! Output wahan real time dikh raha hai."
            )
        }

        return (result ?: TermuxResult(
            ok = false,
            durationMs = elapsed,
            failureReason = TermuxFailureReason.TIMEOUT,
            message = "Timeout (${timeoutMs / 1000}s). Agar Termux pehli baar use kar rahe ho, to Termux open karke 'allow-external-apps=true' aur battery Unrestricted set karo."
        )).copy(durationMs = elapsed)
    }

    private fun startTermuxServiceSafely(runIntent: Intent, background: Boolean): TermuxResult? {
        return try {
            if (!background || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                // Interactive session launches or pre-Oreo work best via startService; fall back if needed.
                try {
                    context.startService(runIntent)
                } catch (_: IllegalStateException) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(runIntent)
                    } else throw IllegalStateException("Service start failed")
                }
            } else {
                // Background execution on API 26+: try startForegroundService first, fall back to startService
                // on Android 12+ background restrictions / OEM quirks.
                try {
                    context.startForegroundService(runIntent)
                } catch (_: IllegalStateException) {
                    context.startService(runIntent)
                }
            }
            null
        } catch (e: SecurityException) {
            TermuxResult(
                ok = false,
                stderr = e.message.orEmpty(),
                failureReason = TermuxFailureReason.PERMISSION_NOT_GRANTED,
                message = "Permission denied: ${e.message}. App Info → Permissions me Termux RUN_COMMAND allow karo."
            )
        } catch (e: Exception) {
            TermuxResult(
                ok = false,
                stderr = e.message.orEmpty(),
                failureReason = TermuxFailureReason.TERMUX_NEVER_OPENED,
                message = "Termux service start nahi ho saka: ${e.message}. Ek baar Termux open karo aur setup command chalao."
            )
        }
    }

    private suspend fun logToDb(command: String, result: TermuxResult) {
        runCatching {
            val safeCmd = SecretRedactor.redact(command)
            val safeOut = SecretRedactor.redact(result.stdout).take(MAX_OUTPUT_BYTES)
            val safeErr = SecretRedactor.redact(
                if (result.ok) result.stderr else result.stderr.ifBlank { result.message }
            ).take(MAX_OUTPUT_BYTES)
            dao.insertTermuxLog(
                TermuxLogEntity(
                    command = safeCmd,
                    stdout = safeOut,
                    stderr = safeErr,
                    exitCode = result.exitCode,
                    durationMs = result.durationMs
                )
            )
        }
    }

    private fun isPackageInstalled(pkg: String): Boolean =
        runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess

    companion object {
        const val TERMUX_PACKAGE = "com.termux"
        const val TERMUX_API_PACKAGE = "com.termux.api"
        const val RUN_COMMAND_PERMISSION = "com.termux.permission.RUN_COMMAND"
        const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
        const val RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
        const val TERMUX_PREFIX = "/data/data/com.termux/files/usr"
        const val TERMUX_HOME = "/data/data/com.termux/files/home"

        const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
        const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
        const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
        const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
        const val EXTRA_SESSION_ACTION = "com.termux.RUN_COMMAND_SESSION_ACTION"
        const val EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"
        const val EXTRA_CORRELATION_ID = "lyra_correlation_id"

        const val SESSION_ACTION_SWITCH_NEW = "0"
        const val SESSION_ACTION_KEEP_BACKGROUND = "1"

        const val MAX_OUTPUT_BYTES = 20 * 1024
        const val DEFAULT_TIMEOUT_MS = 45_000L
        const val MEDIUM_TIMEOUT_MS = 90_000L
        const val BUILD_TIMEOUT_MS = 240_000L

        const val SETUP_COMMAND =
            "mkdir -p ~/.termux && (grep -q '^allow-external-apps *= *true' ~/.termux/termux.properties 2>/dev/null || echo 'allow-external-apps=true' >> ~/.termux/termux.properties) && termux-reload-settings && echo 'LYRA Termux bridge ready!'"

        private val requestCodeSeq = AtomicInteger(2000)
        private val pendingResults = ConcurrentHashMap<String, CompletableDeferred<TermuxResult>>()

        /**
         * Pure-JVM command timeout heuristic so installs/builds don't prematurely time out at 30s.
         */
        fun recommendedTimeoutMs(command: String): Long {
            val lower = command.lowercase()
            val heavyKeywords = listOf(
                "pkg install", "pkg upgrade", "pkg update",
                "apt install", "apt upgrade", "apt update", "apt-get ",
                "npm install", "npm i ", "npm ci", "npm run build",
                "pnpm install", "yarn install", "npx ",
                "pip install", "pip3 install",
                "gradle", "./gradlew", "cargo build", "cargo install",
                "go build", "go get", "flutter ", "javac ",
                "gcc ", "g++ ", "clang ", "cmake ", "make ",
                "git clone"
            )
            if (heavyKeywords.any { lower.contains(it) }) return BUILD_TIMEOUT_MS

            val mediumKeywords = listOf(
                "pytest", "npm test", "npm run ", "python3 ", "python ",
                "node ", "curl ", "wget ", "tar ", "unzip ", "zip ",
                "go test", "go run", "cargo test", "cargo run"
            )
            if (mediumKeywords.any { lower.contains(it) }) return MEDIUM_TIMEOUT_MS

            return DEFAULT_TIMEOUT_MS
        }

        /**
         * Pure-JVM environment bootstrap wrapper avoiding flaky login profile scripts (-lc).
         */
        fun buildEnvWrappedCommand(command: String, workdir: String): String {
            val qHome = "'${TERMUX_HOME.replace("'", "'\\''")}'"
            val qPrefix = "'${TERMUX_PREFIX.replace("'", "'\\''")}'"
            val qWork = "'${workdir.replace("'", "'\\''")}'"
            return "export HOME=$qHome PREFIX=$qPrefix TMPDIR=$qPrefix/tmp PATH=\"$TERMUX_PREFIX/bin:$TERMUX_PREFIX/bin/applets:\$PATH\" TERM=xterm-256color; " +
                "mkdir -p \"\$TMPDIR\" 2>/dev/null || true; " +
                "if [ -d $qWork ]; then cd $qWork; else mkdir -p $qWork 2>/dev/null && cd $qWork; fi; " +
                command
        }

        /**
         * Pure-JVM parser for the environment tool probe output.
         */
        fun parseEnvProbe(stdout: String): Map<String, Boolean> {
            val map = linkedMapOf<String, Boolean>()
            stdout.lines().forEach { line ->
                val parts = line.trim().split('=', limit = 2)
                if (parts.size == 2 && parts[0].isNotBlank() && (parts[1] == "0" || parts[1] == "1")) {
                    map[parts[0]] = parts[1] == "1"
                }
            }
            return map
        }

        /**
         * Pure-JVM result classifier for Termux RUN_COMMAND callbacks.
         */
        fun classifyResult(
            stdout: String,
            stderr: String,
            exitCode: Int,
            err: Int,
            errmsg: String
        ): TermuxResult {
            val combinedErr = listOf(errmsg, stderr).filter { it.isNotBlank() }.joinToString("\n")
            val noRunnerError = err <= 0 && errmsg.isBlank()
            val reason = when {
                noRunnerError && exitCode == 0 -> TermuxFailureReason.NONE
                combinedErr.contains("allow-external-apps", ignoreCase = true) ->
                    TermuxFailureReason.ALLOW_EXTERNAL_APPS_DISABLED
                combinedErr.contains("not found", ignoreCase = true) ||
                    combinedErr.contains("No such file", ignoreCase = true) ->
                    TermuxFailureReason.TERMUX_NEVER_OPENED
                else -> TermuxFailureReason.COMMAND_FAILED
            }
            val msg = when (reason) {
                TermuxFailureReason.NONE -> "OK (exit 0)"
                TermuxFailureReason.ALLOW_EXTERNAL_APPS_DISABLED ->
                    "allow-external-apps=true enable nahi hai. Setup command Termux me paste karo."
                TermuxFailureReason.TERMUX_NEVER_OPENED ->
                    "Termux environment ready nahi hai. Termux ko ek baar open karke bootstrap finish hone do."
                else -> combinedErr.ifBlank { "Command exit code $exitCode" }
            }
            return TermuxResult(
                ok = reason == TermuxFailureReason.NONE,
                stdout = stdout.take(MAX_OUTPUT_BYTES),
                stderr = combinedErr.take(MAX_OUTPUT_BYTES),
                exitCode = exitCode,
                failureReason = reason,
                message = msg
            )
        }

        fun deliverResult(
            correlationId: String,
            stdout: String,
            stderr: String,
            exitCode: Int,
            err: Int,
            errmsg: String
        ) {
            val deferred = pendingResults.remove(correlationId) ?: return
            deferred.complete(classifyResult(stdout, stderr, exitCode, err, errmsg))
        }

        fun cancelPending(correlationId: String): Boolean {
            val deferred = pendingResults.remove(correlationId) ?: return false
            deferred.cancel()
            return true
        }

        fun pendingCount(): Int = pendingResults.size
    }
}
