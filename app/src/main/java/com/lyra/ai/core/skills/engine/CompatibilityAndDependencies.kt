package com.lyra.ai.core.skills.engine

import android.os.Build
import com.lyra.ai.core.shizuku.ShizukuBridge
import com.lyra.ai.core.skills.model.CompatibilityReport
import com.lyra.ai.core.skills.model.DependencyStatus
import com.lyra.ai.core.skills.model.ICompatibilityAnalyzer
import com.lyra.ai.core.skills.model.IDependencyResolver
import com.lyra.ai.core.skills.model.IPermissionManager
import com.lyra.ai.core.skills.model.ISkillDiagnostics
import com.lyra.ai.core.skills.model.ISkillRegistry
import com.lyra.ai.core.skills.model.InstalledSkillRecord
import com.lyra.ai.core.skills.model.RuntimeEnvironmentSnapshot
import com.lyra.ai.core.skills.model.SkillManifest
import com.lyra.ai.core.skills.model.SkillRuntimeType
import com.lyra.ai.core.skills.model.SkillTrustState
import com.lyra.ai.core.termux.TermuxBridge
import com.lyra.ai.core.tools.ToolRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Component #6: Compatibility Analyzer.
 * Probes real device capabilities (Android SDK, Termux RUN_COMMAND, Shizuku, Python3, Node.js)
 * with caching and never assumes runtimes exist unless actually verified.
 */
class CompatibilityAnalyzer(
    private val termuxBridge: TermuxBridge?,
    private val shizukuBridge: ShizukuBridge?
) : ICompatibilityAnalyzer {

    private val _environmentSnapshot = MutableStateFlow(RuntimeEnvironmentSnapshot())
    override val environmentSnapshot: StateFlow<RuntimeEnvironmentSnapshot> = _environmentSnapshot.asStateFlow()

    override suspend fun refreshEnvironment(force: Boolean): RuntimeEnvironmentSnapshot {
        val current = _environmentSnapshot.value
        val now = System.currentTimeMillis()
        if (!force && current.checkedAtMs > 0L && now - current.checkedAtMs < ENV_CACHE_TTL_MS) {
            return current
        }

        val termuxInstalled = termuxBridge?.isTermuxInstalled() == true
        val termuxPerm = termuxBridge?.hasRunCommandPermission() == true
        val shizukuReady = shizukuBridge?.getStatus()?.let { it.running && it.permissionGranted } == true

        var pyOk = false
        var nodeOk = false
        var bashOk = false
        var curlOk = false
        var gitOk = false
        var note: String

        if (termuxInstalled && termuxPerm && termuxBridge != null) {
            val env = termuxBridge.diagnoseEnvironment()
            pyOk = env.tools["python3"] == true
            nodeOk = env.tools["node"] == true
            bashOk = env.tools["bash"] == true
            curlOk = env.tools["curl"] == true
            gitOk = env.tools["git"] == true
            note = env.rawSummary
        } else {
            note = when {
                !termuxInstalled -> "Termux installed nahi hai — Shell/Python skills unavailable."
                !termuxPerm -> "Termux RUN_COMMAND permission missing hai."
                else -> "Termux bridge unavailable."
            }
        }

        val snap = RuntimeEnvironmentSnapshot(
            termuxInstalled = termuxInstalled,
            termuxPermissionGranted = termuxPerm,
            shizukuReady = shizukuReady,
            pythonAvailable = pyOk,
            nodeAvailable = nodeOk,
            bashAvailable = bashOk,
            curlAvailable = curlOk,
            gitAvailable = gitOk,
            checkedAtMs = now,
            detailNote = note
        )
        _environmentSnapshot.value = snap
        return snap
    }

    override suspend fun analyze(
        manifest: SkillManifest,
        dependencyStatuses: List<DependencyStatus>
    ): CompatibilityReport {
        val env = refreshEnvironment(force = false)
        val sdk = Build.VERSION.SDK_INT
        val issues = mutableListOf<String>()
        val recommendations = mutableListOf<String>()

        if (sdk < manifest.supportedAndroidMinSdk || sdk > manifest.supportedAndroidMaxSdk) {
            issues.add("Android SDK $sdk supported range (${manifest.supportedAndroidMinSdk}..${manifest.supportedAndroidMaxSdk}) ke bahar hai.")
        }

        when (manifest.runtimeType) {
            SkillRuntimeType.SHELL -> {
                if (!env.termuxInstalled || !env.termuxPermissionGranted) {
                    issues.add("Shell skill ke liye Termux aur RUN_COMMAND permission chahiye.")
                    recommendations.add("Termux install karke Settings → Terminal me permission allow karo.")
                }
            }
            SkillRuntimeType.PYTHON -> {
                if (!env.termuxInstalled || !env.termuxPermissionGranted) {
                    issues.add("Python skill ke liye Termux bridge chahiye.")
                    recommendations.add("Termux setup complete karo.")
                } else if (!env.pythonAvailable) {
                    issues.add("Local python3 runtime Termux me installed nahi hai.")
                    recommendations.add("Termux me 'pkg install -y python' run karo.")
                }
            }
            SkillRuntimeType.JAVASCRIPT -> {
                if (!env.nodeAvailable) {
                    recommendations.add("Node.js installed nahi hai; JS skill restricted built-in sandbox mode me hi chalegi.")
                }
            }
            SkillRuntimeType.NATIVE -> {
                if (manifest.nativeToolName.isBlank()) {
                    recommendations.add("Native skill host app tool mapping use karegi.")
                }
            }
            SkillRuntimeType.INSTRUCTION, SkillRuntimeType.API -> Unit
        }

        val missingDeps = dependencyStatuses.filter { !it.available }
        if (missingDeps.isNotEmpty()) {
            missingDeps.forEach { d ->
                issues.add("Missing dependency: ${d.name} (${d.detail})")
                if (d.installHint.isNotBlank()) recommendations.add(d.installHint)
            }
        }

        return CompatibilityReport(
            compatible = issues.isEmpty(),
            currentAndroidSdk = sdk,
            issues = issues,
            dependencyStatuses = dependencyStatuses,
            recommendations = recommendations.distinct()
        )
    }

    companion object {
        private const val ENV_CACHE_TTL_MS = 2L * 60L * 1000L
    }
}

/**
 * Component #7: Dependency Resolver.
 * Checks runtime binaries, declared package dependencies, native tools, and conflicts with caching.
 */
class DependencyResolver(
    private val compatibilityAnalyzer: CompatibilityAnalyzer,
    private val toolRegistry: ToolRegistry?
) : IDependencyResolver {

    override suspend fun resolveDependencies(manifest: SkillManifest): List<DependencyStatus> {
        val env = compatibilityAnalyzer.environmentSnapshot.value.let {
            if (it.checkedAtMs == 0L) compatibilityAnalyzer.refreshEnvironment(false) else it
        }
        val items = mutableListOf<DependencyStatus>()

        val requested = (manifest.dependencies + manifest.minRuntimeRequirements)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }

        // Implicit runtime requirement
        when (manifest.runtimeType) {
            SkillRuntimeType.PYTHON -> items += DependencyStatus(
                name = "python3",
                available = env.pythonAvailable,
                detail = if (env.pythonAvailable) "Termux Python3 ready" else "Python3 Termux me nahi mila",
                installHint = if (env.pythonAvailable) "" else "pkg install -y python"
            )
            SkillRuntimeType.SHELL -> items += DependencyStatus(
                name = "termux-bash",
                available = env.termuxInstalled && env.termuxPermissionGranted,
                detail = if (env.termuxInstalled && env.termuxPermissionGranted) "Termux RUN_COMMAND ready" else "Termux bridge unavailable",
                installHint = if (env.termuxInstalled) "Allow Termux RUN_COMMAND permission" else "Install Termux"
            )
            SkillRuntimeType.JAVASCRIPT -> items += DependencyStatus(
                name = "js-runtime",
                available = true,
                detail = if (env.nodeAvailable) "Termux Node.js + Built-in sandbox ready" else "Built-in restricted sandbox ready (Node.js optional)",
                installHint = if (env.nodeAvailable) "" else "Optional full Node.js: pkg install -y nodejs"
            )
            SkillRuntimeType.NATIVE -> {
                val found = manifest.nativeToolName.isNotBlank() && toolRegistry?.getTool(manifest.nativeToolName) != null
                items += DependencyStatus(
                    name = manifest.nativeToolName.ifBlank { "native-tool" },
                    available = found || manifest.nativeToolName.isBlank(),
                    detail = if (found) "Registered in LYRA ToolRegistry" else "Native tool mapping not found"
                )
            }
            SkillRuntimeType.INSTRUCTION, SkillRuntimeType.API -> Unit
        }

        requested.forEach { dep ->
            val lower = dep.lowercase(Locale.ROOT)
            if (items.any { it.name.equals(dep, ignoreCase = true) }) return@forEach
            val status = when {
                lower.startsWith("python") -> DependencyStatus(
                    name = dep,
                    available = env.pythonAvailable,
                    detail = if (env.pythonAvailable) "python3 available" else "Python3 missing in Termux",
                    installHint = "pkg install -y python"
                )
                lower in setOf("node", "nodejs", "npm") -> DependencyStatus(
                    name = dep,
                    available = env.nodeAvailable,
                    detail = if (env.nodeAvailable) "Node.js available" else "Node.js missing in Termux",
                    installHint = "pkg install -y nodejs"
                )
                lower == "git" -> DependencyStatus(
                    name = dep,
                    available = env.gitAvailable,
                    detail = if (env.gitAvailable) "git available" else "git missing in Termux",
                    installHint = "pkg install -y git"
                )
                lower == "curl" -> DependencyStatus(
                    name = dep,
                    available = env.curlAvailable,
                    detail = if (env.curlAvailable) "curl available" else "curl missing in Termux",
                    installHint = "pkg install -y curl"
                )
                lower == "shizuku" -> DependencyStatus(
                    name = dep,
                    available = env.shizukuReady,
                    detail = if (env.shizukuReady) "Shizuku authorized" else "Shizuku service running/authorized nahi hai",
                    installHint = "Start Shizuku & grant LYRA permission"
                )
                lower == "termux" || lower == "bash" -> DependencyStatus(
                    name = dep,
                    available = env.termuxInstalled && env.termuxPermissionGranted,
                    detail = if (env.termuxInstalled && env.termuxPermissionGranted) "Termux bridge ready" else "Termux bridge unavailable",
                    installHint = "Install Termux & grant RUN_COMMAND"
                )
                lower == "gemini" || lower == "llm" -> DependencyStatus(
                    name = dep,
                    available = true,
                    detail = "LYRA Gemini Brain integration"
                )
                else -> DependencyStatus(
                    name = dep,
                    available = env.termuxInstalled && env.pythonAvailable,
                    detail = "Package dependency ($dep) — verify inside Termux",
                    installHint = if (manifest.runtimeType == SkillRuntimeType.PYTHON) "pip install $dep" else "pkg install $dep"
                )
            }
            items += status
        }

        return items
    }

    override suspend fun detectConflicts(
        candidate: SkillManifest,
        installed: List<InstalledSkillRecord>
    ): List<String> {
        val conflicts = mutableListOf<String>()
        installed.forEach { existing ->
            if (!existing.manifest.id.equals(candidate.id, ignoreCase = true)) {
                if (existing.manifest.name.equals(candidate.name, ignoreCase = true)) {
                    conflicts.add("Name conflict with installed skill '${existing.manifest.id}' (${existing.manifest.name})")
                }
                if (candidate.nativeToolName.isNotBlank() &&
                    existing.manifest.nativeToolName.equals(candidate.nativeToolName, ignoreCase = true)
                ) {
                    conflicts.add("Native tool binding '${candidate.nativeToolName}' already claimed by '${existing.manifest.id}'")
                }
            }
        }
        return conflicts
    }
}

/**
 * Component #8: Permission & Approval Enforcement Manager.
 * Unknown or suspicious skills stay disabled/unapproved until explicitly approved by the user.
 */
class SkillPermissionManager(
    private val registry: ISkillRegistry,
    private val diagnostics: ISkillDiagnostics
) : IPermissionManager {

    override suspend fun approveSkill(
        skillId: String,
        grantPermissions: Set<String>
    ): Result<InstalledSkillRecord> = runCatching {
        val existing = registry.getById(skillId)
            ?: error("Skill '$skillId' installed nahi hai.")
        val updated = existing.copy(
            approved = true,
            enabled = true,
            approvedPermissions = existing.manifest.requiredPermissions.toSet() + grantPermissions,
            trustState = if (existing.trustState == SkillTrustState.BLOCKED_QUARANTINED) {
                SkillTrustState.WARNING
            } else {
                existing.trustState
            },
            updatedAtMs = System.currentTimeMillis()
        )
        registry.upsert(updated)
        diagnostics.log(
            kind = "APPROVAL",
            skillId = skillId,
            title = "Skill approved by user",
            detail = "Granted permissions: ${updated.approvedPermissions.ifEmpty { setOf("none") }.joinToString(", ")}"
        )
        updated
    }

    override suspend fun revokeSkillApproval(skillId: String): Result<InstalledSkillRecord> = runCatching {
        val existing = registry.getById(skillId) ?: error("Skill '$skillId' nahi mili.")
        val updated = existing.copy(
            approved = false,
            enabled = false,
            approvedPermissions = emptySet(),
            updatedAtMs = System.currentTimeMillis()
        )
        registry.upsert(updated)
        diagnostics.log("APPROVAL", skillId, "Approval revoked", "Skill disabled until re-approved.")
        updated
    }

    override suspend fun quarantineSkill(skillId: String): Result<InstalledSkillRecord> = runCatching {
        val existing = registry.getById(skillId) ?: error("Skill '$skillId' nahi mili.")
        val updated = existing.copy(
            approved = false,
            enabled = false,
            trustState = SkillTrustState.BLOCKED_QUARANTINED,
            updatedAtMs = System.currentTimeMillis()
        )
        registry.upsert(updated)
        diagnostics.log("SCAN", skillId, "Skill quarantined", "Moved to blocked quarantine state.", isError = true)
        updated
    }

    override fun canExecute(record: InstalledSkillRecord): Pair<Boolean, String> {
        if (record.trustState == SkillTrustState.BLOCKED_QUARANTINED && !record.approved) {
            return false to "Skill '${record.manifest.name}' security quarantine me hai. Security Center me review/approve karein."
        }
        if (!record.approved) {
            return false to "Skill '${record.manifest.name}' user approval ka wait kar rahi hai."
        }
        if (!record.enabled) {
            return false to "Skill '${record.manifest.name}' currently disabled hai."
        }
        val missingPerms = record.manifest.requiredPermissions.filter { req ->
            record.approvedPermissions.none { it.equals(req, ignoreCase = true) }
        }
        if (missingPerms.isNotEmpty()) {
            return false to "Missing permission approval: ${missingPerms.joinToString(", ")}"
        }
        return true to "Allowed"
    }
}
