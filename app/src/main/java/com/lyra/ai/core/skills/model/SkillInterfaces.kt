package com.lyra.ai.core.skills.model

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Clean component contracts for all 16 LYRA Skill Engine subsystems.
 */

interface IGitHubConnector {
    val accountState: StateFlow<GitHubConnectionAccount>
    suspend fun connectWithToken(token: String, includePrivate: Boolean): Result<GitHubConnectionAccount>
    suspend fun disconnect()
    suspend fun refreshRateLimit(): Result<GitHubRateLimitStatus>
    suspend fun searchRepositories(
        query: String,
        sort: String = "stars",
        page: Int = 1,
        perPage: Int = 20
    ): Result<List<GitHubRepoSummary>>
    suspend fun getRepositoryDetails(owner: String, repo: String): Result<GitHubRepoSummary>
    suspend fun listReleases(owner: String, repo: String): Result<List<GitHubReleaseInfo>>
    suspend fun fetchRepoTreePaths(owner: String, repo: String, ref: String): Result<List<String>>
    suspend fun downloadFile(url: String, targetFile: File, maxBytes: Long = 50L * 1024L * 1024L): Result<File>
    suspend fun fetchRawText(url: String): Result<String>
    suspend fun fetchRepoFileText(owner: String, repo: String, ref: String, path: String): Result<String>
}

interface ISkillSourceConnector {
    val connectorId: String
    val displayName: String
    fun supports(input: String): Boolean
    suspend fun stageFromSource(input: String, stagingRoot: File): Result<StagedSkillPackage>
}

interface ISkillDiscoveryEngine {
    suspend fun discoverSkills(
        query: String,
        sort: String = "stars",
        page: Int = 1
    ): Result<List<GitHubRepoSummary>>
    suspend fun inspectRepository(repoUrlOrSlug: String): Result<GitHubRepoSummary>
}

interface ISkillRepositoryManager {
    val connectors: List<ISkillSourceConnector>
    fun registerConnector(connector: ISkillSourceConnector)
    suspend fun stageFromUrl(url: String): Result<StagedSkillPackage>
    suspend fun stageFromRelease(owner: String, repo: String, tagName: String? = null): Result<StagedSkillPackage>
    suspend fun stageFromLocalUri(context: Context, uri: Uri): Result<StagedSkillPackage>
    suspend fun stageFromRawFiles(
        files: Map<String, String>,
        sourceType: SkillSourceType,
        sourceLocation: String
    ): Result<StagedSkillPackage>
}

interface ISkillPackageParser {
    fun parseAndValidateDirectory(
        dir: File,
        sourceType: SkillSourceType,
        sourceLocation: String
    ): Result<StagedSkillPackage>

    fun extractZipSafely(zipFile: File, destDir: File): Result<Pair<Int, Long>>
    fun parseManifestJson(rawJson: String): Result<SkillManifest>
    fun parseSkillMarkdown(rawMd: String, fallbackId: String, sourceLocation: String): Result<SkillManifest>
    fun validateManifest(manifest: SkillManifest): List<String>
}

interface ISecurityScanner {
    fun scanStagedPackage(staged: StagedSkillPackage): SecurityReport
    fun scanTextPayload(content: String, filePath: String = ""): List<SecurityFinding>
    fun computeDirectorySha256(dir: File): String
}

interface ICompatibilityAnalyzer {
    suspend fun refreshEnvironment(force: Boolean = false): RuntimeEnvironmentSnapshot
    val environmentSnapshot: StateFlow<RuntimeEnvironmentSnapshot>
    suspend fun analyze(manifest: SkillManifest, dependencyStatuses: List<DependencyStatus>): CompatibilityReport
}

interface IDependencyResolver {
    suspend fun resolveDependencies(manifest: SkillManifest): List<DependencyStatus>
    suspend fun detectConflicts(candidate: SkillManifest, installed: List<InstalledSkillRecord>): List<String>
}

interface IPermissionManager {
    suspend fun approveSkill(skillId: String, grantPermissions: Set<String>): Result<InstalledSkillRecord>
    suspend fun revokeSkillApproval(skillId: String): Result<InstalledSkillRecord>
    suspend fun quarantineSkill(skillId: String): Result<InstalledSkillRecord>
    fun canExecute(record: InstalledSkillRecord): Pair<Boolean, String>
}

interface ISkillInstaller {
    suspend fun installStaged(
        staged: StagedSkillPackage,
        explicitApproval: Boolean = false,
        grantedPermissions: Set<String> = emptySet(),
        allowOverwriteSameId: Boolean = false
    ): SkillInstallOutcome
    suspend fun setEnabled(skillId: String, enabled: Boolean): Result<InstalledSkillRecord>
    suspend fun setVersionPinned(skillId: String, pinned: Boolean): Result<InstalledSkillRecord>
    suspend fun uninstall(skillId: String, keepUserData: Boolean = false): Result<Unit>
    fun recoverInterruptedTransactions()
}

interface ISkillRuntimeManager {
    suspend fun execute(
        record: InstalledSkillRecord,
        taskInput: String,
        params: Map<String, String>,
        config: SkillSettingsConfig,
        onProgress: (percent: Int, line: String) -> Unit
    ): SkillExecutionResult
}

data class SkillExecutionResult(
    val ok: Boolean,
    val output: String,
    val warnings: List<String> = emptyList(),
    val error: String? = null
)

interface IExecutionController {
    val activeExecutions: StateFlow<List<SkillExecutionRecord>>
    val executionHistory: StateFlow<List<SkillExecutionRecord>>
    suspend fun runSkill(
        skillId: String,
        taskInput: String,
        params: Map<String, String> = emptyMap(),
        interactiveApproval: Boolean = true
    ): SkillExecutionRecord
    fun stopExecution(executionId: String)
    fun emergencyStopAll()
    suspend fun retryExecution(executionId: String): SkillExecutionRecord?
}

interface ISkillUpdateManager {
    suspend fun checkForUpdates(): Map<String, String> // skillId -> available version/info
    suspend fun updateSkill(skillId: String, explicitApproval: Boolean = false): SkillInstallOutcome
}

interface IRollbackManager {
    suspend fun createSnapshot(record: InstalledSkillRecord, note: String = ""): Result<SkillVersionSnapshot>
    suspend fun rollback(skillId: String, targetVersion: String? = null): Result<InstalledSkillRecord>
}

interface ISkillRegistry {
    val skillsFlow: StateFlow<List<InstalledSkillRecord>>
    fun getAll(): List<InstalledSkillRecord>
    fun getById(skillId: String): InstalledSkillRecord?
    fun getEnabledApproved(): List<InstalledSkillRecord>
    fun findDuplicates(manifest: SkillManifest, sha256: String): InstalledSkillRecord?
    fun upsert(record: InstalledSkillRecord)
    fun remove(skillId: String)
    fun exportBackupJson(): String
    fun importBackupMetadata(json: String): Result<Int>
}

interface ISkillMemoryManager {
    fun updateShortTermSkillContext(skillName: String, taskInput: String, status: String)
    suspend fun recordExecutionMemory(record: SkillExecutionRecord, skill: InstalledSkillRecord)
    suspend fun recordCompatibilityLesson(skillId: String, message: String)
    suspend fun getSkillMemoryContext(query: String): String
}

interface ISkillDiagnostics {
    val eventsFlow: StateFlow<List<SkillActivityEvent>>
    fun log(kind: String, skillId: String, title: String, detail: String, isError: Boolean = false)
    fun clear()
    fun exportLogsJson(): String
}
