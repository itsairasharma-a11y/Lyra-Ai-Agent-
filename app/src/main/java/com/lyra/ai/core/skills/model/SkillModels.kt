package com.lyra.ai.core.skills.model

import android.os.Build

enum class SkillSourceType(val label: String) {
    GITHUB_SEARCH("GitHub Search"),
    GITHUB_REPO("GitHub Repo"),
    GITHUB_RELEASE("GitHub Release"),
    ZIP_URL("ZIP URL"),
    LOCAL_ZIP("Local ZIP"),
    LOCAL_FILE("Local File"),
    DEVELOPER_STUDIO("Developer Studio")
}

enum class SkillRuntimeType(val label: String, val badge: String) {
    INSTRUCTION("Instruction (SKILL.md)", "MD"),
    NATIVE("Native Android", "NATIVE"),
    JAVASCRIPT("JavaScript Sandbox", "JS"),
    PYTHON("Python (Local Runtime)", "PY"),
    SHELL("Shell (Termux Bridge)", "SH"),
    API("API Integration (HTTPS)", "API")
}

enum class SkillTrustState(val label: String) {
    VERIFIED_SAFE("Verified Checks Passed"),
    UNVERIFIED("Unverified · Needs Approval"),
    WARNING("Security Warning · Needs Approval"),
    BLOCKED_QUARANTINED("Blocked / Quarantined")
}

enum class SecuritySeverity {
    INFO,
    WARNING,
    CRITICAL
}

data class SkillApiSpec(
    val method: String = "GET",
    val url: String = "",
    val headers: Map<String, String> = emptyMap(),
    val bodyTemplate: String = "",
    val allowedDomains: List<String> = emptyList(),
    val timeoutMs: Long = 15_000L
)

data class SkillManifest(
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val author: String,
    val repositoryUrl: String = "",
    val entryPoint: String,
    val runtimeType: SkillRuntimeType,
    val dependencies: List<String> = emptyList(),
    val requiredPermissions: List<String> = emptyList(),
    val supportedAndroidMinSdk: Int = 24,
    val supportedAndroidMaxSdk: Int = 99,
    val minRuntimeRequirements: List<String> = emptyList(),
    val integritySha256: String = "",
    val tags: List<String> = emptyList(),
    val apiSpec: SkillApiSpec? = null,
    val nativeToolName: String = ""
)

data class SecurityFinding(
    val id: String,
    val severity: SecuritySeverity,
    val category: String,
    val title: String,
    val detail: String,
    val filePath: String = ""
)

/**
 * Separates verified cryptographic/structural guarantees from heuristic static warnings.
 */
data class SecurityReport(
    val skillId: String,
    val trustState: SkillTrustState,
    val packageSha256: String,
    val fileCount: Int,
    val totalBytes: Long,
    val zipSlipSafe: Boolean,
    val manifestValid: Boolean,
    val integrityMatched: Boolean?,
    val verifiedGuarantees: List<String>,
    val heuristicDisclaimers: List<String>,
    val findings: List<SecurityFinding>,
    val scannedAtMs: Long = System.currentTimeMillis()
) {
    val criticalCount: Int get() = findings.count { it.severity == SecuritySeverity.CRITICAL }
    val warningCount: Int get() = findings.count { it.severity == SecuritySeverity.WARNING }
    val hasSuspiciousContent: Boolean get() = criticalCount > 0 || warningCount > 0
}

data class DependencyStatus(
    val name: String,
    val available: Boolean,
    val detail: String,
    val installHint: String = ""
)

data class CompatibilityReport(
    val compatible: Boolean,
    val currentAndroidSdk: Int = Build.VERSION.SDK_INT,
    val issues: List<String> = emptyList(),
    val dependencyStatuses: List<DependencyStatus> = emptyList(),
    val recommendations: List<String> = emptyList()
)

data class SkillVersionSnapshot(
    val version: String,
    val sha256: String,
    val installedAtMs: Long,
    val snapshotDirPath: String,
    val note: String = ""
)

data class InstalledSkillRecord(
    val manifest: SkillManifest,
    val sourceType: SkillSourceType,
    val sourceLocation: String,
    val installDirPath: String,
    val userDataDirPath: String,
    val enabled: Boolean,
    val approved: Boolean,
    val approvedPermissions: Set<String>,
    val trustState: SkillTrustState,
    val pinnedVersion: Boolean,
    val securityReport: SecurityReport,
    val compatibilityReport: CompatibilityReport,
    val installedAtMs: Long,
    val updatedAtMs: Long,
    val lastRunAtMs: Long? = null,
    val runCount: Int = 0,
    val failureCount: Int = 0,
    val versionHistory: List<SkillVersionSnapshot> = emptyList()
)

data class StagedSkillPackage(
    val manifest: SkillManifest,
    val sourceType: SkillSourceType,
    val sourceLocation: String,
    val stagingDirPath: String,
    val packageSha256: String,
    val fileCount: Int,
    val totalBytes: Long,
    val zipSlipChecked: Boolean = true,
    val manifestRaw: String = ""
)

data class SkillInstallOutcome(
    val ok: Boolean,
    val message: String,
    val record: InstalledSkillRecord? = null,
    val duplicateOfId: String? = null,
    val requiresApproval: Boolean = false
)

enum class SkillExecutionStatus(val label: String) {
    QUEUED("Queued"),
    AWAITING_APPROVAL("Awaiting Approval"),
    RUNNING("Running"),
    COMPLETED("Completed"),
    FAILED("Failed"),
    CANCELLED("Cancelled")
}

data class SkillExecutionRecord(
    val executionId: String,
    val skillId: String,
    val skillName: String,
    val runtimeType: SkillRuntimeType,
    val taskInput: String,
    val status: SkillExecutionStatus,
    val progressPercent: Int = 0,
    val statusNote: String = "",
    val outputLines: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val errorMessage: String? = null,
    val startedAtMs: Long = System.currentTimeMillis(),
    val completedAtMs: Long? = null,
    val memoryUsedKb: Long = 0L
) {
    val durationMs: Long get() = (completedAtMs ?: System.currentTimeMillis()) - startedAtMs
}

data class SkillActivityEvent(
    val id: String,
    val timestampMs: Long,
    val kind: String, // SEARCH | IMPORT | SCAN | APPROVAL | INSTALL | EXECUTE | UPDATE | ROLLBACK | ERROR | MEMORY
    val skillId: String,
    val title: String,
    val detail: String,
    val isError: Boolean = false
)

data class GitHubRepoSummary(
    val fullName: String,
    val name: String,
    val owner: String,
    val description: String,
    val htmlUrl: String,
    val defaultBranch: String,
    val stars: Int,
    val updatedAt: String,
    val language: String,
    val isPrivate: Boolean,
    val topics: List<String> = emptyList(),
    val detectedSkillKind: String = "Repo",
    val latestReleaseTag: String? = null,
    val releaseZipUrl: String? = null
)

data class GitHubReleaseInfo(
    val tagName: String,
    val name: String,
    val body: String,
    val publishedAt: String,
    val zipballUrl: String,
    val assetZipUrls: List<Pair<String, String>> = emptyList()
)

data class GitHubRateLimitStatus(
    val limit: Int = 60,
    val remaining: Int = 60,
    val resetEpochSec: Long = 0L
)

data class GitHubConnectionAccount(
    val connected: Boolean = false,
    val username: String = "",
    val avatarUrl: String = "",
    val maskedToken: String = "",
    val includePrivateRepos: Boolean = false,
    val rateLimit: GitHubRateLimitStatus = GitHubRateLimitStatus()
)

data class SkillSettingsConfig(
    val autoSecurityScan: Boolean = true,
    val requireApprovalForAllImported: Boolean = true,
    val allowPrivateGithubRepos: Boolean = false,
    val allowedNetworkDomainsCsv: String = "api.github.com,raw.githubusercontent.com,api.open-meteo.com",
    val executionTimeoutSec: Int = 45,
    val maxOutputKb: Int = 64,
    val keepRollbackSnapshots: Int = 5,
    val syncSkillHistoryToMemory: Boolean = true
) {
    fun allowedDomains(): Set<String> = allowedNetworkDomainsCsv
        .split(',', '\n', ' ')
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .toSet()
}

data class SkillRecommendation(
    val userGoal: String,
    val requiredCapabilities: List<String>,
    val matchingInstalled: List<InstalledSkillRecord>,
    val missingCapabilities: List<String>,
    val suggestedMarketplaceRepos: List<GitHubRepoSummary>,
    val summary: String,
    val failureDiagnosis: String? = null
)

data class RuntimeEnvironmentSnapshot(
    val termuxInstalled: Boolean = false,
    val termuxPermissionGranted: Boolean = false,
    val shizukuReady: Boolean = false,
    val pythonAvailable: Boolean = false,
    val nodeAvailable: Boolean = false,
    val bashAvailable: Boolean = false,
    val curlAvailable: Boolean = false,
    val gitAvailable: Boolean = false,
    val checkedAtMs: Long = 0L,
    val detailNote: String = ""
)
