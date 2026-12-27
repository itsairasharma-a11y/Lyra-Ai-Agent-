package com.lyra.ai.core.coding

/**
 * Self-Diagnostic and Auto-Recovery classifier.
 * Maps real error text / exit codes / environment failures into structured root causes,
 * safe proposed fixes, and bounded-retry decisions (never allowing infinite retry loops).
 */
enum class DiagnosticCategory(val label: String) {
    TERMUX_PERMISSION("Termux Permission"),
    TERMUX_EXTERNAL_APPS("Termux External Apps"),
    TERMUX_SERVICE("Termux Service"),
    SHIZUKU_DISCONNECTED("Shizuku Disconnected"),
    RISH_MISSING("Rish Missing"),
    RISH_UID2000_MISUSE("Rish/Termux Separation"),
    MISSING_TOOL("Missing Tool"),
    WORKDIR_ERROR("Working Directory"),
    JAVA_GRADLE_MISMATCH("Java/Gradle Mismatch"),
    ANDROID_SDK_MISSING("Android SDK Missing"),
    DEPENDENCY_ERROR("Dependency Resolution"),
    DISK_FULL("Storage Full"),
    BUILD_COMPILE_ERROR("Compile Error"),
    NETWORK_ERROR("Network Error"),
    STUCK_LOOP("Repeated Failure Loop"),
    UNKNOWN("Execution Error")
}

data class DiagnosticReport(
    val category: DiagnosticCategory,
    val rootCause: String,
    val proposedFix: String,
    val safeToAutoFix: Boolean,
    val boundedRetryAllowed: Boolean,
    val requiresUserApproval: Boolean = !safeToAutoFix
) {
    fun formatSummary(): String =
        "[${category.label}] $rootCause -> Fix: $proposedFix"
}

object DevDiagnosticsEngine {
    const val MAX_AUTO_RETRIES_PER_CATEGORY = 2

    fun diagnose(
        errorText: String,
        exitCode: Int = -1,
        command: String = "",
        previousAttemptsForError: Int = 0
    ): DiagnosticReport {
        val text = errorText.lowercase()
        val cmd = command.lowercase()

        // Guard against infinite auto-fix loops
        if (previousAttemptsForError >= MAX_AUTO_RETRIES_PER_CATEGORY) {
            return DiagnosticReport(
                category = DiagnosticCategory.STUCK_LOOP,
                rootCause = "Same failure repeated $previousAttemptsForError times (${errorText.lineSequence().firstOrNull().orEmpty().take(90)}).",
                proposedFix = "Auto-retry halted to prevent loop. Inspect terminal output and choose a different fix or approve manual intervention.",
                safeToAutoFix = false,
                boundedRetryAllowed = false,
                requiresUserApproval = true
            )
        }

        return when {
            "com.termux/files" in cmd && ("shizuku" in text || "uid 2000" in text || "permission denied" in text) ->
                DiagnosticReport(
                    category = DiagnosticCategory.RISH_UID2000_MISUSE,
                    rootCause = "Shizuku/Rish runs as UID 2000 (Android shell) and cannot execute private Termux binaries.",
                    proposedFix = "Route Java, Gradle, Git, and project commands through Termux RUN_COMMAND instead of Shizuku/Rish.",
                    safeToAutoFix = true,
                    boundedRetryAllowed = false
                )

            "allow-external-apps" in text || "run_command" in text && "disabled" in text ->
                DiagnosticReport(
                    category = DiagnosticCategory.TERMUX_EXTERNAL_APPS,
                    rootCause = "Termux external app execution is disabled in ~/.termux/termux.properties.",
                    proposedFix = "Run `mkdir -p ~/.termux && echo 'allow-external-apps=true' >> ~/.termux/termux.properties && termux-reload-settings` inside Termux.",
                    safeToAutoFix = false,
                    boundedRetryAllowed = false
                )

            "run_command permission" in text || "permission.run_command" in text ->
                DiagnosticReport(
                    category = DiagnosticCategory.TERMUX_PERMISSION,
                    rootCause = "LYRA does not have Termux RUN_COMMAND permission granted.",
                    proposedFix = "Open Android Settings -> Apps -> LYRA -> Permissions -> Additional permissions -> Allow Run commands in Termux environment.",
                    safeToAutoFix = false,
                    boundedRetryAllowed = false
                )

            "termux" in text && ("not installed" in text || "service not found" in text || "resolve" in text && "failed" in text || "unavailable" in text) ->
                DiagnosticReport(
                    category = DiagnosticCategory.TERMUX_SERVICE,
                    rootCause = "Termux app or RunCommandService is unavailable on this device.",
                    proposedFix = "Install/open Termux (F-Droid build recommended), verify it stays running, and retry.",
                    safeToAutoFix = false,
                    boundedRetryAllowed = false
                )

            "shizuku" in text && ("not running" in text || "not connected" in text || "deadobject" in text || "binder" in text) ->
                DiagnosticReport(
                    category = DiagnosticCategory.SHIZUKU_DISCONNECTED,
                    rootCause = "Shizuku service is stopped or disconnected.",
                    proposedFix = "Open Shizuku app, start the service via Wireless Debugging or ADB, then reconnect in LYRA.",
                    safeToAutoFix = false,
                    boundedRetryAllowed = false
                )

            "rish" in text && ("not found" in text || "missing" in text || "dex" in text) ->
                DiagnosticReport(
                    category = DiagnosticCategory.RISH_MISSING,
                    rootCause = "Rish launcher script or rish_shizuku.dex is missing or misconfigured.",
                    proposedFix = "Export rish and rish_shizuku.dex from Shizuku app into Termux or use LYRA's native Shizuku AIDL UserService.",
                    safeToAutoFix = false,
                    boundedRetryAllowed = false
                )

            "no space left on device" in text || "enospc" in text ->
                DiagnosticReport(
                    category = DiagnosticCategory.DISK_FULL,
                    rootCause = "Device storage is full.",
                    proposedFix = "Approve cleanup of old Gradle caches or unused workspace build artifacts before rebuilding.",
                    safeToAutoFix = false,
                    boundedRetryAllowed = false
                )

            "unsupported class file major version" in text ||
                ("incompatible" in text && "java" in text && "gradle" in text) ||
                ("requires jvm" in text) ->
                DiagnosticReport(
                    category = DiagnosticCategory.JAVA_GRADLE_MISMATCH,
                    rootCause = "Installed JDK version is incompatible with the project's Gradle/AGP version.",
                    proposedFix = "Check `java -version` and `gradle -v`; align JDK (usually OpenJDK 17) or Gradle wrapper version in gradle-wrapper.properties.",
                    safeToAutoFix = true,
                    boundedRetryAllowed = true
                )

            "sdk location not found" in text || "android_home" in text || "aapt2" in text && "not found" in text ->
                DiagnosticReport(
                    category = DiagnosticCategory.ANDROID_SDK_MISSING,
                    rootCause = "Android SDK path or build-tools (aapt2/d8) is missing inside Termux.",
                    proposedFix = "Verify ANDROID_HOME/ANDROID_SDK_ROOT and Termux android-sdk / aapt2 packages before building APKs.",
                    safeToAutoFix = false,
                    boundedRetryAllowed = false
                )

            "command not found" in text || exitCode == 127 -> {
                val missing = Regex("""(?:bash:\s*)?([a-z0-9._+-]+):\s*(?:command )?not found""")
                    .find(text)?.groupValues?.getOrNull(1) ?: "required tool"
                DiagnosticReport(
                    category = DiagnosticCategory.MISSING_TOOL,
                    rootCause = "Executable '$missing' is not installed or not in PATH inside Termux.",
                    proposedFix = "Run Tool Discovery and ask user permission to install '$missing' via Termux pkg.",
                    safeToAutoFix = false,
                    boundedRetryAllowed = false
                )
            }

            "no such file or directory" in text && ("cd " in cmd || "chdir" in text || "working" in text) ->
                DiagnosticReport(
                    category = DiagnosticCategory.WORKDIR_ERROR,
                    rootCause = "Target working directory does not exist inside Termux.",
                    proposedFix = "Ensure ~/lyra-workspace/<project> exists (`mkdir -p`) before executing commands there.",
                    safeToAutoFix = true,
                    boundedRetryAllowed = true
                )

            "could not resolve" in text || "could not download" in text || "unknownhostexception" in text || "timed out" in text && "gradle" in text ->
                DiagnosticReport(
                    category = DiagnosticCategory.DEPENDENCY_ERROR,
                    rootCause = "Gradle or package manager failed to resolve/download a dependency.",
                    proposedFix = "Check network connectivity, repository URLs (google()/mavenCentral()), and retry once.",
                    safeToAutoFix = true,
                    boundedRetryAllowed = true
                )

            "network is unreachable" in text || "failed to connect" in text || "connection refused" in text ->
                DiagnosticReport(
                    category = DiagnosticCategory.NETWORK_ERROR,
                    rootCause = "Network connection failed during command execution.",
                    proposedFix = "Verify internet access on the device and retry the task.",
                    safeToAutoFix = false,
                    boundedRetryAllowed = true
                )

            "compilation error" in text || "e: file://" in text || "cannot find symbol" in text || "unresolved reference" in text || "build failed" in text ->
                DiagnosticReport(
                    category = DiagnosticCategory.BUILD_COMPILE_ERROR,
                    rootCause = "Source code or build configuration failed to compile.",
                    proposedFix = "Read the exact compiler error line, patch the affected file, and rebuild (bounded retries).",
                    safeToAutoFix = true,
                    boundedRetryAllowed = true
                )

            else ->
                DiagnosticReport(
                    category = DiagnosticCategory.UNKNOWN,
                    rootCause = errorText.lineSequence().firstOrNull { it.isNotBlank() }?.take(140)
                        ?: "Command exited with code $exitCode.",
                    proposedFix = "Review the live terminal log for details and decide whether to retry or adjust the step.",
                    safeToAutoFix = false,
                    boundedRetryAllowed = false
                )
        }
    }
}
