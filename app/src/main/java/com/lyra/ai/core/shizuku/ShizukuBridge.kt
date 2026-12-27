package com.lyra.ai.core.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

data class ShizukuStatus(
    val installed: Boolean,
    val running: Boolean,
    val permissionGranted: Boolean
)

data class GrantStepResult(
    val title: String,
    val commandPreview: String,
    val ok: Boolean,
    val message: String
)

/**
 * Shizuku bridge using official rikka.shizuku API + UserService (AIDL).
 * Never uses deprecated Shizuku.newProcess(). Strictly restricted to fixed grant templates.
 */
class ShizukuBridge(
    private val context: Context
) {
    private var shellService: IShizukuShellService? = null
    private var bindingDeferred: CompletableDeferred<IShizukuShellService?>? = null

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(context.packageName, ShizukuShellService::class.java.name))
            .daemon(false)
            .processNameSuffix("lyra_shizuku_shell")
            .debuggable(false)
            .version(1)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val stub = IShizukuShellService.Stub.asInterface(service)
            shellService = stub
            bindingDeferred?.complete(stub)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shellService = null
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        shellService = null
        bindingDeferred?.complete(null)
    }

    init {
        runCatching { Shizuku.addBinderDeadListener(binderDeadListener) }
    }

    fun release() {
        runCatching { Shizuku.removeBinderDeadListener(binderDeadListener) }
        runCatching { Shizuku.unbindUserService(userServiceArgs, serviceConnection, true) }
        shellService = null
        bindingDeferred = null
    }

    fun isInstalled(): Boolean =
        runCatching { context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0) }.isSuccess

    fun isRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean {
        if (!isRunning()) return false
        return runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun getStatus(): ShizukuStatus = ShizukuStatus(
        installed = isInstalled(),
        running = isRunning(),
        permissionGranted = hasPermission()
    )

    fun requestPermission(requestCode: Int = SHIZUKU_REQUEST_CODE): Boolean {
        if (!isRunning()) return false
        return runCatching {
            Shizuku.requestPermission(requestCode)
            true
        }.getOrDefault(false)
    }

    fun openShizukuApp(): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    private suspend fun bindShellService(): IShizukuShellService? = withContext(Dispatchers.Main) {
        shellService?.let { if (it.asBinder().isBinderAlive) return@withContext it }
        val deferred = CompletableDeferred<IShizukuShellService?>()
        bindingDeferred = deferred
        val started = runCatching {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
        }.isSuccess
        if (!started) return@withContext null
        withTimeoutOrNull(8_000L) { deferred.await() }
    }

    private suspend fun runFixedCommand(command: String): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            if (!isRunning() || !hasPermission()) {
                return@withContext false to "Shizuku running ya authorized nahi hai."
            }
            val service = bindShellService() ?: return@withContext false to "UserService connect nahi hui."
            runCatching {
                val raw = service.execCommand(command)
                val firstLine = raw.lineSequence().firstOrNull().orEmpty()
                val ok = firstLine == "EXIT=0"
                val detail = raw.substringAfter('\n', "").trim().ifBlank { if (ok) "Done" else firstLine }
                ok to detail
            }.getOrElse { false to (it.message ?: "Command error") }
        }

    /**
     * Runs the exact fixed permission-grant helper templates via Shizuku.
     */
    suspend fun grantAllPermissions(): List<GrantStepResult> {
        val pkg = context.packageName
        val a11yComponent = "$pkg/com.lyra.ai.core.accessibility.LyraAccessibilityService"
        val assistantComponent = "$pkg/com.lyra.ai.core.assistant.LyraVoiceInteractionService"
        val recognitionComponent = "$pkg/com.lyra.ai.core.assistant.LyraRecognitionService"
        val steps = listOf(
            "Termux RUN_COMMAND" to "pm grant $pkg com.termux.permission.RUN_COMMAND",
            "Write Secure Settings" to "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS",
            "Enable Accessibility Service" to "cur=\$(settings get secure enabled_accessibility_services); case \"\$cur\" in *\"$a11yComponent\"*) ;; null|\"\") settings put secure enabled_accessibility_services \"$a11yComponent\" ;; *) settings put secure enabled_accessibility_services \"\$cur:$a11yComponent\" ;; esac; settings put secure accessibility_enabled 1",
            "Display over other apps" to "appops set $pkg SYSTEM_ALERT_WINDOW allow",
            "Allow restricted settings (Android 13+)" to "appops set $pkg ACCESS_RESTRICTED_SETTINGS allow",
            "Battery optimization exemption" to "dumpsys deviceidle whitelist +$pkg",
            "Default Assistant Role" to "cmd role add-role-holder --user 0 android.app.role.ASSISTANT $pkg"
        )
        return steps.map { (title, cmd) ->
            var (ok, detail) = runFixedCommand(cmd)
            if (!ok && title == "Default Assistant Role") {
                // 1. Try without --user 0 flag (some OEM builds reject explicit user flag)
                val (noUserOk, _) = runFixedCommand("cmd role add-role-holder android.app.role.ASSISTANT $pkg")
                if (noUserOk) {
                    ok = true
                    detail = "Done"
                } else {
                    // 2. Apply individual secure settings via Shizuku (avoid failing whole chain on one key)
                    runFixedCommand("settings put secure assistant \"$assistantComponent\"")
                    runFixedCommand("settings put secure voice_interaction_service \"$assistantComponent\"")
                    runFixedCommand("settings put secure voice_recognition_service \"$recognitionComponent\"")

                    // 3. Direct Settings.Secure write using WRITE_SECURE_SETTINGS granted in step 2
                    runCatching {
                        android.provider.Settings.Secure.putString(
                            context.contentResolver, "assistant", assistantComponent
                        )
                        android.provider.Settings.Secure.putString(
                            context.contentResolver, "voice_interaction_service", assistantComponent
                        )
                        android.provider.Settings.Secure.putString(
                            context.contentResolver, "voice_recognition_service", recognitionComponent
                        )
                    }

                    // 4. Verify whether Android accepted LYRA as active assistant
                    val nowAssistant = runCatching {
                        android.provider.Settings.Secure.getString(context.contentResolver, "assistant")
                    }.getOrNull().orEmpty()
                    val nowVoice = runCatching {
                        android.provider.Settings.Secure.getString(context.contentResolver, "voice_interaction_service")
                    }.getOrNull().orEmpty()
                    if (nowAssistant.startsWith("$pkg/") || nowVoice.startsWith("$pkg/")) {
                        ok = true
                        detail = "Done (settings applied)"
                    } else {
                        detail = "Is phone ka system auto-grant block karta hai. Next page par 'Default digital assistant' tap karke LYRA manually select karo."
                    }
                }
            } else if (!ok && (detail.contains("java.lang.") || detail.contains("ExecutionException"))) {
                detail = "System ne allow nahi kiya. Settings me jakar manually enable karo."
            }
            GrantStepResult(
                title = title,
                commandPreview = cmd,
                ok = ok,
                message = detail
            )
        }
    }

    /**
     * Runs strictly validated screen-control commands via Shizuku UserService.
     * Blocks shell metacharacters and restricts verbs to `input` / `screencap -p`.
     */
    suspend fun runScreenCommand(command: String): Pair<Boolean, String> {
        val clean = command.trim()
        val allowed = clean.startsWith("input tap ") ||
            clean.startsWith("input swipe ") ||
            clean.startsWith("input text ") ||
            clean.startsWith("input keyevent ") ||
            clean == "screencap -p | base64 -w 0" ||
            clean == "screencap -p | base64"
        if (!allowed) return false to "Disallowed Shizuku screen command."
        val isAllowedPipe = clean.startsWith("screencap -p | base64")
        if (!isAllowedPipe && clean.any { it in charArrayOf(';', '&', '|', '`', '$', '\n', '\r') }) {
            return false to "Invalid characters in screen command."
        }
        return runFixedCommand(clean)
    }

    /**
     * Validates a free-form Shizuku shell command against Part 0 always-blocked rules.
     * Returns a rejection reason string if blocked, or null if allowed to prompt for user approval.
     */
    fun checkFreeFormBlockedReason(command: String): String? = checkBlockedCommand(command)

    suspend fun runFreeFormShell(command: String): Pair<Boolean, String> {
        val blocked = checkBlockedCommand(command)
        if (blocked != null) return false to "Blocked: $blocked"
        return runFixedCommand(command.trim())
    }

    companion object {
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val SHIZUKU_REQUEST_CODE = 10042

        /**
         * Pure-JVM validator enforcing Part 0 always-blocked Shizuku shell rules.
         * Returns a rejection reason if blocked, or null if eligible for user approval.
         */
        fun checkBlockedCommand(command: String): String? {
            val clean = command.trim()
            if (clean.isEmpty()) return "Command khaali hai."
            val blockedRules = listOf(
                Regex("""\bpm\s+uninstall\b""") to "pm uninstall blocked hai.",
                Regex("""\bpm\s+clear\b""") to "pm clear blocked hai.",
                Regex("""(^|[;&|(\s])rm(\s|$)""") to "rm command Shizuku shell me blocked hai.",
                Regex("""\b(reboot|poweroff|shutdown)\b""") to "reboot/poweroff blocked hai.",
                Regex("""\bsettings\s+put\s+global\b""") to "settings put global blocked hai.",
                Regex("""(^|[;&|(\s])(su|sudo|tsu)(\s|$)""") to "su/sudo blocked hai.",
                Regex("""/data/data/|/data/user/""") to "Doosre apps ka data access blocked hai."
            )
            for ((pattern, reason) in blockedRules) {
                if (pattern.containsMatchIn(clean)) return reason
            }
            return null
        }
    }
}
