package com.lyra.ai.core.coding

import java.io.File

sealed class CommandDecision {
    data class Blocked(val reason: String) : CommandDecision()
    data class AutoAllowed(val reason: String) : CommandDecision()
    data class NeedsApproval(val reason: String) : CommandDecision()
}

/**
 * Enforces Part 0 blocked-command rules in code and evaluates whether a Termux command
 * is eligible for auto-approval when "Trust workspace commands" is enabled.
 */
object TermuxCommandGuard {
    const val WORKSPACE_ROOT = "/data/data/com.termux/files/home/lyra-workspace"
    const val WORKSPACE_TILDE = "~/lyra-workspace"

    private val SAFE_PROJECT_NAME = Regex("^[a-zA-Z0-9][a-zA-Z0-9_-]{0,47}$")

    // Always blocked regardless of user toggle or approval.
    private val BLOCKED_PATTERNS: List<Pair<Regex, String>> = listOf(
        Regex("""(^|[;&|(\s])(su|sudo|tsu)(\s|$)""") to "Privilege escalation (su/sudo/tsu) blocked hai.",
        Regex("""\brm\s+-[a-zA-Z]*[rR][a-zA-Z]*\s+(/($|\s|\*)|~/?($|\s|\*)|\${'$'}HOME/?($|\s|\*)|/data($|/|\s)|/system($|/|\s)|/vendor($|/|\s)|/sdcard($|/|\s)|/storage($|/|\s)|\.\.($|/|\s))""") to
            "Broad path par rm -rf blocked hai.",
        Regex("""\b(rm|mv|cp|truncate|shred|dd|tee|chmod|chown)\b[^;&|\n]*(/sdcard|/storage|/system|/vendor|/etc|/proc|/dev/block|\.\./)""") to
            "Workspace ke bahar file modification/deletion blocked hai.",
        Regex(""">{1,2}\s*(/sdcard|/storage|/system|/vendor|/etc|/data/(?!data/com\.termux/files/home/lyra-workspace)|\.\./)""") to
            "Workspace ke bahar redirection write blocked hai.",
        Regex("""\b(curl|wget)\b[^;&|\n]*(-o|-O|--output)\s*(/sdcard|/storage|/system|/vendor|/etc|/tmp|/data/(?!data/com\.termux/files/home/lyra-workspace)|\.\./)""") to
            "Workspace ke bahar download output blocked hai.",
        Regex("""\b(curl|wget|fetch)\b[^|\n]*\|\s*(sh|bash|zsh|ash|dash|python|python3|node|perl)\b""") to
            "Downloaded script ko seedha shell me pipe karna blocked hai.",
        Regex("""\bbase64\b[^|\n]*(-d|--decode)[^|\n]*\|\s*(sh|bash|zsh|ash|dash|python|python3|node|perl)\b""") to
            "Encoded payload ko seedha shell me pipe karna blocked hai.",
        Regex("""\b(r['"]{2}m|s['"]{2}u|s['"]{2}udo)\b""") to
            "Obfuscated command blocked hai.",
        Regex("""\beval\s+\$\(""") to
            "Dynamic eval command substitution blocked hai.",
        Regex("""\b(mkfs|fdisk|parted|reboot|poweroff|shutdown)\b""") to
            "Destructive system command blocked hai.",
        Regex(""":\s*\(\s*\)\s*\{\s*:\s*\|\s*:\s*&\s*\}\s*;\s*:""") to
            "Fork bomb pattern blocked hai."
    )

    // Chained/meta shell operators disallowed for auto-approval allowlist.
    private val SHELL_CHAIN_CHARS = Regex("""[;&|`$]|\n|\r|>>?|<""")

    // Read-only / safe inspection commands eligible for auto-approve when Trust is ON.
    private val READ_ONLY_PREFIXES = setOf(
        "ls", "pwd", "cat", "head", "tail", "find", "wc", "grep", "tree", "stat", "file", "echo"
    )

    private val SAFE_GIT_SUBCOMMANDS = setOf("status", "diff", "log", "branch")

    // In-workspace interpreters allowed for auto-approve when Trust is ON.
    private val WORKSPACE_RUNNERS = setOf("python", "python3", "node", "bash", "sh")

    fun sanitizeProjectName(raw: String): String {
        val cleaned = raw.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "-")
            .trim('-', '_')
            .take(40)
        return if (SAFE_PROJECT_NAME.matches(cleaned)) cleaned else "lyra-project"
    }

    fun isSafeRelativePath(path: String): Boolean {
        val clean = path.trim()
        if (clean.isEmpty() || clean.startsWith("/") || clean.startsWith("~")) return false
        if (clean.contains("..") || clean.contains("\\") || clean.contains('\u0000')) return false
        return clean.matches(Regex("^[a-zA-Z0-9._/-]{1,120}$"))
    }

    /**
     * Resolves and canonicalizes a relative path under the project workspace root,
     * rejecting any traversal or escape outside the project directory boundary.
     */
    fun canonicalizeWorkspacePath(
        projectName: String,
        relPath: String,
        baseRoot: File = File(WORKSPACE_ROOT)
    ): File? {
        if (!isSafeRelativePath(relPath)) return null
        val safeProject = sanitizeProjectName(projectName)
        return runCatching {
            val projectRoot = File(baseRoot, safeProject).canonicalFile
            val candidate = File(projectRoot, relPath.trim()).canonicalFile
            val rootPrefix = projectRoot.path.trimEnd(File.separatorChar) + File.separator
            if (candidate.path.startsWith(rootPrefix)) candidate else null
        }.getOrNull()
    }

    /**
     * Safely single-quotes a value for POSIX shell execution.
     */
    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    fun projectDir(projectName: String): String =
        "$WORKSPACE_ROOT/${sanitizeProjectName(projectName)}"

    fun evaluate(
        rawCommand: String,
        trustWorkspaceCommands: Boolean,
        inWorkspace: Boolean = true
    ): CommandDecision {
        val cmd = rawCommand.trim()
        if (cmd.isEmpty()) return CommandDecision.Blocked("Command khaali hai.")

        for ((pattern, reason) in BLOCKED_PATTERNS) {
            if (pattern.containsMatchIn(cmd)) {
                return CommandDecision.Blocked(reason)
            }
        }

        // Extra check for rm -rf targeting absolute /data outside lyra-workspace.
        if (Regex("""\brm\s+-[a-zA-Z]*[rR]""").containsMatchIn(cmd)) {
            if (cmd.contains("/data/") && !cmd.contains(WORKSPACE_ROOT)) {
                return CommandDecision.Blocked("Workspace ke bahar rm -rf allowed nahi hai.")
            }
            if (Regex("""\s/(\s|$)""").containsMatchIn(cmd)) {
                return CommandDecision.Blocked("Root path par rm blocked hai.")
            }
        }

        if (trustWorkspaceCommands && inWorkspace && isAllowlistedWorkspaceCommand(cmd)) {
            return CommandDecision.AutoAllowed("Trusted workspace allowlist command")
        }

        return CommandDecision.NeedsApproval("Command chalane se pehle approval chahiye")
    }

    fun isAllowlistedWorkspaceCommand(rawCommand: String): Boolean {
        val cmd = rawCommand.trim()
        if (cmd.isEmpty() || SHELL_CHAIN_CHARS.containsMatchIn(cmd)) return false
        if (cmd.contains("..")) return false

        val parts = cmd.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return false
        val bin = parts[0]

        if (bin in READ_ONLY_PREFIXES) {
            // Ensure absolute path arguments stay inside the workspace
            return parts.drop(1).all { arg ->
                !arg.startsWith("/") || arg.startsWith(WORKSPACE_ROOT)
            }
        }

        if (bin == "git" && parts.size >= 2 && parts[1] in SAFE_GIT_SUBCOMMANDS) {
            return true
        }

        if (bin in WORKSPACE_RUNNERS) {
            if (parts.size == 2 && (parts[1] == "--version" || parts[1] == "-V")) return true
            val scriptArg = parts.getOrNull(1) ?: return false
            if (scriptArg == "-c" || scriptArg == "-e") return false
            return isSafeRelativePath(scriptArg)
        }

        return false
    }
}
