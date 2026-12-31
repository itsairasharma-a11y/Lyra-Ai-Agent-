package com.lyra.ai.core.skills.security

import com.lyra.ai.core.coding.SecretRedactor
import com.lyra.ai.core.skills.model.ISecurityScanner
import com.lyra.ai.core.skills.model.SecurityFinding
import com.lyra.ai.core.skills.model.SecurityReport
import com.lyra.ai.core.skills.model.SecuritySeverity
import com.lyra.ai.core.skills.model.SkillRuntimeType
import com.lyra.ai.core.skills.model.SkillTrustState
import com.lyra.ai.core.skills.model.StagedSkillPackage
import java.io.File
import java.net.URI
import java.util.Locale

/**
 * Component #5: Security Scanner.
 * Performs static code/script analysis, manifest permission audits, SSRF/private-IP URL checks,
 * embedded secret checks, and SHA-256 integrity checks.
 *
 * Explicitly separates:
 *  - Verified structural/cryptographic guarantees (ZipSlip confinement, manifest schema, SHA-256 match)
 *  - Heuristic static scan disclaimers (pattern matching cannot prove total absence of obfuscated payloads)
 */
class SkillSecurityScanner : ISecurityScanner {

    override fun computeDirectorySha256(dir: File): String {
        if (!dir.exists() || !dir.isDirectory) return ""
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        return SkillPackageParser.computeSha256OfFiles(dir, files)
    }

    override fun scanStagedPackage(staged: StagedSkillPackage): SecurityReport {
        val dir = File(staged.stagingDirPath)
        val findings = mutableListOf<SecurityFinding>()

        // 1. Check declared Android / system permissions
        staged.manifest.requiredPermissions.forEach { perm ->
            val upper = perm.trim().uppercase(Locale.ROOT)
            when {
                upper in CRITICAL_PERMISSIONS -> findings += SecurityFinding(
                    id = "perm_crit_${upper.lowercase()}",
                    severity = SecuritySeverity.CRITICAL,
                    category = "Permissions",
                    title = "High-privilege permission requested: $upper",
                    detail = "Ye permission device security ya system settings ko affect kar sakti hai. Bina review ke approve mat karo."
                )
                upper in WARNING_PERMISSIONS -> findings += SecurityFinding(
                    id = "perm_warn_${upper.lowercase()}",
                    severity = SecuritySeverity.WARNING,
                    category = "Permissions",
                    title = "Sensitive permission requested: $upper",
                    detail = "Run karne se pehle explicit user approval zaroori hoga."
                )
            }
        }

        // 2. Runtime & API SSRF / transport check
        if (staged.manifest.runtimeType == SkillRuntimeType.API) {
            val api = staged.manifest.apiSpec
            val url = api?.url.orEmpty()
            if (!url.startsWith("https://", ignoreCase = true)) {
                findings += SecurityFinding(
                    id = "api_insecure_scheme",
                    severity = SecuritySeverity.CRITICAL,
                    category = "Network",
                    title = "Non-HTTPS API endpoint blocked",
                    detail = "Cleartext HTTP endpoints allowed nahi hain ($url)."
                )
            } else if (isLocalOrPrivateUrl(url)) {
                findings += SecurityFinding(
                    id = "api_ssrf_private",
                    severity = SecuritySeverity.CRITICAL,
                    category = "Network",
                    title = "Local/private network target detected",
                    detail = "Loopback ya private LAN IP ($url) SSRF risk ki wajah se blocked hai."
                )
            }
        }

        // 3. Static scan across all text/script files (skip huge binaries)
        if (dir.exists()) {
            dir.walkTopDown().filter { it.isFile }.forEach { file ->
                val rel = file.relativeTo(dir).path.replace('\\', '/')
                val ext = file.extension.lowercase(Locale.ROOT)
                if (ext in BINARY_DISALLOWED_EXTS) {
                    findings += SecurityFinding(
                        id = "dcl_binary_${rel.hashCode()}",
                        severity = SecuritySeverity.CRITICAL,
                        category = "System Integrity",
                        title = "Compiled/native binary file detected ($ext)",
                        detail = "Dynamic Code Loading (.dex/.jar/.so/.apk) Play Policy aur security rules ke khilaaf hai.",
                        filePath = rel
                    )
                } else if (file.length() <= 512 * 1024L && isScannableTextFile(file.name, ext)) {
                    val content = runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("")
                    findings += scanTextPayload(content, rel)
                }
            }
        }

        // 4. Integrity check if manifest pinned an expected SHA-256
        val declaredSha = staged.manifest.integritySha256.trim().lowercase(Locale.ROOT)
        val integrityMatched = if (declaredSha.isNotEmpty()) {
            declaredSha == staged.packageSha256
        } else null

        if (integrityMatched == false) {
            findings += SecurityFinding(
                id = "sha256_mismatch",
                severity = SecuritySeverity.CRITICAL,
                category = "Integrity",
                title = "SHA-256 checksum mismatch",
                detail = "Expected $declaredSha, computed ${staged.packageSha256}. Package tamper ho sakta hai!"
            )
        }

        val criticalCount = findings.count { it.severity == SecuritySeverity.CRITICAL }
        val warningCount = findings.count { it.severity == SecuritySeverity.WARNING }

        val trustState = when {
            criticalCount > 0 -> SkillTrustState.BLOCKED_QUARANTINED
            warningCount > 0 -> SkillTrustState.WARNING
            staged.manifest.runtimeType == SkillRuntimeType.SHELL ||
                staged.manifest.runtimeType == SkillRuntimeType.PYTHON ||
                staged.manifest.runtimeType == SkillRuntimeType.JAVASCRIPT -> SkillTrustState.UNVERIFIED
            else -> SkillTrustState.VERIFIED_SAFE
        }

        val verifiedGuarantees = buildList {
            if (staged.zipSlipChecked) add("Verified: Path traversal & ZipSlip confinement passed")
            add("Verified: Manifest schema & SDK bounds validated")
            add("Verified: SHA-256 computed (${staged.packageSha256.take(16)}...)")
            if (integrityMatched == true) add("Verified: Manifest SHA-256 checksum matched exact content")
            add("Verified: Skill starts disabled/unapproved until explicit user action")
        }

        val disclaimers = listOf(
            "Heuristic notice: Static pattern scan known dangerous commands check karta hai; yeh obfuscated ya dynamic runtime behavior ka complete mathematical proof nahi hai.",
            if (integrityMatched == null) "Unverified signature: Package me pinned SHA-256 checksum declared nahi tha (trust-on-first-use hash recorded)."
            else "Checksum recorded locally; author PGP/Sigstore signature verification implemented nahi hai."
        )

        return SecurityReport(
            skillId = staged.manifest.id,
            trustState = trustState,
            packageSha256 = staged.packageSha256,
            fileCount = staged.fileCount,
            totalBytes = staged.totalBytes,
            zipSlipSafe = staged.zipSlipChecked,
            manifestValid = true,
            integrityMatched = integrityMatched,
            verifiedGuarantees = verifiedGuarantees,
            heuristicDisclaimers = disclaimers,
            findings = findings.distinctBy { "${it.id}:${it.filePath}" }
        )
    }

    override fun scanTextPayload(content: String, filePath: String): List<SecurityFinding> {
        if (content.isBlank()) return emptyList()
        val findings = mutableListOf<SecurityFinding>()

        DANGEROUS_PATTERNS.forEach { rule ->
            if (rule.regex.containsMatchIn(content)) {
                findings += SecurityFinding(
                    id = rule.id,
                    severity = rule.severity,
                    category = rule.category,
                    title = rule.title,
                    detail = rule.detail,
                    filePath = filePath
                )
            }
        }

        if (SecretRedactor.redact(content) != content) {
            findings += SecurityFinding(
                id = "embedded_secret_detected",
                severity = SecuritySeverity.WARNING,
                category = "Secrets",
                title = "Possible hardcoded token or API key in package",
                detail = "Package file ke andar key/token pattern mila — install ke baad secret redact ya replace karein.",
                filePath = filePath
            )
        }
        return findings
    }

    private fun isScannableTextFile(name: String, ext: String): Boolean =
        ext in setOf("sh", "bash", "py", "js", "mjs", "cjs", "json", "md", "txt", "yaml", "yml", "toml", "env") ||
            name.equals("SKILL.md", ignoreCase = true)

    private data class PatternRule(
        val id: String,
        val severity: SecuritySeverity,
        val category: String,
        val title: String,
        val detail: String,
        val regex: Regex
    )

    companion object {
        private val BINARY_DISALLOWED_EXTS = setOf("dex", "jar", "so", "apk", "exe", "elf", "bin")

        private val CRITICAL_PERMISSIONS = setOf(
            "WRITE_SECURE_SETTINGS",
            "REQUEST_INSTALL_PACKAGES",
            "BIND_ACCESSIBILITY_SERVICE",
            "SHIZUKU",
            "SYSTEM_ALERT_WINDOW",
            "CALL_PHONE"
        )

        private val WARNING_PERMISSIONS = setOf(
            "TERMUX_RUN_COMMAND",
            "RUN_COMMAND",
            "READ_CONTACTS",
            "CAMERA",
            "RECORD_AUDIO",
            "ACCESS_FINE_LOCATION",
            "INTERNET"
        )

        private val DANGEROUS_PATTERNS = listOf(
            PatternRule(
                id = "cmd_rm_rf",
                severity = SecuritySeverity.CRITICAL,
                category = "Destructive Command",
                title = "Destructive recursive delete (rm -rf)",
                detail = "Files ya system directories ko recursively delete karne wala command mila.",
                regex = Regex("""rm\s+-[a-zA-Z]*[rf][a-zA-Z]*\s+(/|~|\${'$'}HOME|\*|\.\.)""")
            ),
            PatternRule(
                id = "cmd_pipe_shell",
                severity = SecuritySeverity.CRITICAL,
                category = "Remote Code Execution",
                title = "Remote script pipe-to-shell (curl/wget | sh)",
                detail = "Internet se untrusted script download karke seedha bash/sh me execute karne ka pattern.",
                regex = Regex("""(curl|wget)\b[^\n|]*\|\s*(ba)?sh\b""", RegexOption.IGNORE_CASE)
            ),
            PatternRule(
                id = "cmd_reverse_shell",
                severity = SecuritySeverity.CRITICAL,
                category = "Backdoor / Network",
                title = "Potential reverse shell pattern",
                detail = "/dev/tcp, nc -e, ya socket reverse shell pattern mila.",
                regex = Regex("""(/dev/tcp/|\bnc\b[^\n]*\s-e\b|bash\s+-i\s+>&|pty\.spawn)""")
            ),
            PatternRule(
                id = "cmd_su_root",
                severity = SecuritySeverity.CRITICAL,
                category = "Privilege Escalation",
                title = "Root/privilege escalation command (su / sudo / chmod +s)",
                detail = "Root access ya setuid privilege escalation attempt detect hua.",
                regex = Regex("""(\bsu\s+-c\b|\bsudo\b|chmod\s+[+0-7]*[467]|\bdd\s+if=.*of=/dev/)""")
            ),
            PatternRule(
                id = "cmd_eval_exec",
                severity = SecuritySeverity.WARNING,
                category = "Dynamic Execution",
                title = "Dynamic eval / subprocess / child_process usage",
                detail = "eval(), exec(), ya subprocess/child_process shell invocation mila — review karke hi allow karein.",
                regex = Regex("""(\beval\s*\(|\bexec\s*\(|os\.system\s*\(|subprocess\.(run|Popen)|child_process)""")
            ),
            PatternRule(
                id = "cmd_sensitive_paths",
                severity = SecuritySeverity.WARNING,
                category = "Data Access",
                title = "Sensitive Android path access (/sdcard /data/data)",
                detail = "Shared storage ya app private directories ko access karne ka reference mila.",
                regex = Regex("""(/data/data/|/sdcard/|/storage/emulated/|shared_prefs|\.ssh/|id_rsa)""")
            )
        )

        fun isLocalOrPrivateUrl(rawUrl: String): Boolean = runCatching {
            val host = URI(rawUrl.trim()).host?.lowercase(Locale.ROOT) ?: return true
            if (host == "localhost" || host == "::1" || host.endsWith(".local")) return true
            if (host.startsWith("127.") || host.startsWith("10.") || host.startsWith("169.254.")) return true
            val parts = host.split('.')
            if (parts.size == 4 && parts[0] == "192" && parts[1] == "168") return true
            if (parts.size == 4 && parts[0] == "172") {
                val second = parts[1].toIntOrNull() ?: return true
                if (second in 16..31) return true
            }
            false
        }.getOrDefault(true)
    }
}
