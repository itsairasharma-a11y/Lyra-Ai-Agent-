package com.lyra.ai.core.skills.engine

import com.lyra.ai.core.skills.model.IRollbackManager
import com.lyra.ai.core.skills.model.ISecurityScanner
import com.lyra.ai.core.skills.model.ISkillDiagnostics
import com.lyra.ai.core.skills.model.ISkillInstaller
import com.lyra.ai.core.skills.model.ISkillPackageParser
import com.lyra.ai.core.skills.model.ISkillRegistry
import com.lyra.ai.core.skills.model.ISkillRepositoryManager
import com.lyra.ai.core.skills.model.ISkillUpdateManager
import com.lyra.ai.core.skills.model.InstalledSkillRecord
import com.lyra.ai.core.skills.model.SkillInstallOutcome
import com.lyra.ai.core.skills.model.SkillSourceType
import com.lyra.ai.core.skills.model.SkillTrustState
import com.lyra.ai.core.skills.model.SkillVersionSnapshot
import com.lyra.ai.core.skills.model.StagedSkillPackage
import com.lyra.ai.core.skills.network.GitHubConnector
import com.lyra.ai.core.skills.storage.SkillSettingsStore
import com.lyra.ai.core.skills.storage.SkillStorageLayout
import java.io.File

/**
 * Component #13: Rollback Manager.
 * Captures pre-update snapshots and cleanly restores files, manifest, and SHA-256
 * while always preserving the skill's `userdata/` folder.
 */
class RollbackManager(
    private val storage: SkillStorageLayout,
    private val registry: ISkillRegistry,
    private val parser: ISkillPackageParser,
    private val securityScanner: ISecurityScanner,
    private val settingsStore: SkillSettingsStore,
    private val diagnostics: ISkillDiagnostics
) : IRollbackManager {

    override suspend fun createSnapshot(
        record: InstalledSkillRecord,
        note: String
    ): Result<SkillVersionSnapshot> = runCatching {
        val currentDir = File(record.installDirPath)
        require(currentDir.exists() && currentDir.isDirectory) { "Installed files snapshot ke liye missing hain." }
        val ts = System.currentTimeMillis()
        val snapDir = storage.snapshotDirFor(record.manifest.id, record.manifest.version, ts)
        if (snapDir.exists()) snapDir.deleteRecursively()
        snapDir.mkdirs()
        currentDir.copyRecursively(snapDir, overwrite = true)

        val snap = SkillVersionSnapshot(
            version = record.manifest.version,
            sha256 = record.securityReport.packageSha256,
            installedAtMs = record.updatedAtMs,
            snapshotDirPath = snapDir.absolutePath,
            note = note.ifBlank { "Snapshot before update" }
        )

        val maxSnaps = settingsStore.get().keepRollbackSnapshots
        val combined = listOf(snap) + record.versionHistory
        val kept = combined.take(maxSnaps)
        val trimmed = combined.drop(maxSnaps)
        trimmed.forEach { old -> runCatching { File(old.snapshotDirPath).deleteRecursively() } }

        registry.upsert(record.copy(versionHistory = kept))
        snap
    }

    override suspend fun rollback(
        skillId: String,
        targetVersion: String?
    ): Result<InstalledSkillRecord> = runCatching {
        val current = registry.getById(skillId) ?: error("Skill '$skillId' nahi mili.")
        val snap = if (targetVersion.isNullOrBlank()) {
            current.versionHistory.firstOrNull()
        } else {
            current.versionHistory.firstOrNull { it.version == targetVersion }
        } ?: error("Rollback ke liye koi previous version snapshot available nahi hai.")

        val snapDir = File(snap.snapshotDirPath)
        require(snapDir.exists() && snapDir.isDirectory) { "Snapshot folder disk par missing hai." }

        val targetDir = File(current.installDirPath)
        val tempBackup = File(storage.stagingRoot, "rb_tmp_${skillId}_${System.currentTimeMillis()}")
        if (targetDir.exists()) {
            targetDir.copyRecursively(tempBackup, overwrite = true)
            targetDir.deleteRecursively()
        }

        val restoreOk = runCatching {
            snapDir.copyRecursively(targetDir, overwrite = true)
        }
        if (restoreOk.isFailure) {
            if (tempBackup.exists()) {
                targetDir.deleteRecursively()
                tempBackup.copyRecursively(targetDir, overwrite = true)
                tempBackup.deleteRecursively()
            }
            throw restoreOk.exceptionOrNull()!!
        }
        tempBackup.deleteRecursively()

        val reparsed = parser.parseAndValidateDirectory(
            dir = targetDir,
            sourceType = current.sourceType,
            sourceLocation = current.sourceLocation
        ).getOrThrow()
        val scan = securityScanner.scanStagedPackage(reparsed)
        val remainingHistory = current.versionHistory.filterNot { it.snapshotDirPath == snap.snapshotDirPath }

        val rolledBack = current.copy(
            manifest = reparsed.manifest,
            securityReport = scan,
            trustState = scan.trustState,
            updatedAtMs = System.currentTimeMillis(),
            versionHistory = remainingHistory
        )
        registry.upsert(rolledBack)
        diagnostics.log(
            kind = "ROLLBACK",
            skillId = skillId,
            title = "Rolled back to v${rolledBack.manifest.version}",
            detail = "Restored snapshot safely while preserving userdata."
        )
        rolledBack
    }
}

/**
 * Component #9: Transactional Skill Installer.
 * Uses staging -> security scan -> compatibility/dependency check -> duplicate check -> atomic move
 * -> registry commit -> cleanup. Never enables unapproved/suspicious skills automatically.
 */
class SkillInstaller(
    private val storage: SkillStorageLayout,
    private val registry: ISkillRegistry,
    private val securityScanner: ISecurityScanner,
    private val compatibilityAnalyzer: CompatibilityAnalyzer,
    private val dependencyResolver: DependencyResolver,
    private val rollbackManager: RollbackManager,
    private val settingsStore: SkillSettingsStore,
    private val diagnostics: ISkillDiagnostics
) : ISkillInstaller {

    override suspend fun installStaged(
        staged: StagedSkillPackage,
        explicitApproval: Boolean,
        grantedPermissions: Set<String>,
        allowOverwriteSameId: Boolean
    ): SkillInstallOutcome {
        val manifest = staged.manifest
        val stageDir = File(staged.stagingDirPath)

        return try {
            val scan = securityScanner.scanStagedPackage(staged)
            val deps = dependencyResolver.resolveDependencies(manifest)
            val compat = compatibilityAnalyzer.analyze(manifest, deps)

            val duplicate = registry.findDuplicates(manifest, scan.packageSha256)
            if (duplicate != null && !allowOverwriteSameId) {
                val isSameId = duplicate.manifest.id.equals(manifest.id, ignoreCase = true)
                val msg = if (isSameId) {
                    "Skill '${manifest.id}' pehle se installed hai (v${duplicate.manifest.version}). Update ya overwrite option use karein."
                } else {
                    "Duplicate skill detect hui: ye package '${duplicate.manifest.name}' (${duplicate.manifest.id}) jaisa hi hai."
                }
                diagnostics.log("INSTALL", manifest.id, "Duplicate detected", msg)
                return SkillInstallOutcome(
                    ok = false,
                    message = msg,
                    duplicateOfId = duplicate.manifest.id
                )
            }

            // Capture rollback snapshot before overwriting an existing skill
            var preservedRecord: InstalledSkillRecord? = null
            if (duplicate != null && allowOverwriteSameId) {
                preservedRecord = duplicate
                rollbackManager.createSnapshot(duplicate, "Pre-update backup before v${manifest.version}")
            }

            val installDir = storage.installDirFor(manifest.id)
            val userDataDir = storage.userDataDirFor(manifest.id)
            val backupTmp = File(storage.stagingRoot, "tx_bak_${manifest.id}_${System.currentTimeMillis()}")

            if (installDir.exists()) {
                installDir.copyRecursively(backupTmp, overwrite = true)
                installDir.deleteRecursively()
            }

            val copyResult = runCatching {
                installDir.mkdirs()
                stageDir.copyRecursively(installDir, overwrite = true)
            }
            if (copyResult.isFailure) {
                installDir.deleteRecursively()
                if (backupTmp.exists()) {
                    backupTmp.copyRecursively(installDir, overwrite = true)
                    backupTmp.deleteRecursively()
                }
                val err = copyResult.exceptionOrNull()?.message ?: "File commit fail hua"
                diagnostics.log("ERROR", manifest.id, "Transactional install aborted", err, isError = true)
                return SkillInstallOutcome(false, "Install fail (rolled back cleanly): $err")
            }
            backupTmp.deleteRecursively()

            val cfg = settingsStore.get()
            val blockedOrWarn = scan.trustState == SkillTrustState.BLOCKED_QUARANTINED ||
                scan.trustState == SkillTrustState.WARNING ||
                scan.trustState == SkillTrustState.UNVERIFIED
            val needsApproval = !explicitApproval && (cfg.requireApprovalForAllImported || blockedOrWarn)
            val approvedNow = explicitApproval && scan.trustState != SkillTrustState.BLOCKED_QUARANTINED

            val refreshedExisting = registry.getById(manifest.id) ?: preservedRecord
            val now = System.currentTimeMillis()
            val record = InstalledSkillRecord(
                manifest = manifest,
                sourceType = staged.sourceType,
                sourceLocation = staged.sourceLocation,
                installDirPath = installDir.absolutePath,
                userDataDirPath = userDataDir.absolutePath,
                enabled = approvedNow,
                approved = approvedNow,
                approvedPermissions = if (approvedNow) {
                    (manifest.requiredPermissions.toSet() + grantedPermissions)
                } else emptySet(),
                trustState = scan.trustState,
                pinnedVersion = refreshedExisting?.pinnedVersion ?: false,
                securityReport = scan,
                compatibilityReport = compat,
                installedAtMs = refreshedExisting?.installedAtMs ?: now,
                updatedAtMs = now,
                lastRunAtMs = refreshedExisting?.lastRunAtMs,
                runCount = refreshedExisting?.runCount ?: 0,
                failureCount = refreshedExisting?.failureCount ?: 0,
                versionHistory = refreshedExisting?.versionHistory ?: emptyList()
            )
            registry.upsert(record)

            val summaryMsg = when {
                scan.trustState == SkillTrustState.BLOCKED_QUARANTINED ->
                    "${manifest.name} quarantined state me install hui (${scan.criticalCount} critical finding). Security Center me inspect karein."
                !approvedNow ->
                    "${manifest.name} v${manifest.version} installed! Run karne ke liye Permission Approval zaroori hai."
                else ->
                    "${manifest.name} v${manifest.version} securely installed aur ready hai!"
            }
            diagnostics.log(
                kind = if (allowOverwriteSameId) "UPDATE" else "INSTALL",
                skillId = manifest.id,
                title = "${manifest.name} v${manifest.version}",
                detail = summaryMsg
            )

            SkillInstallOutcome(
                ok = true,
                message = summaryMsg,
                record = record,
                requiresApproval = !approvedNow
            )
        } finally {
            // Cleanup staging wrapper directory
            runCatching {
                val parent = stageDir.parentFile
                if (parent != null && parent.parentFile?.canonicalPath == storage.stagingRoot.canonicalPath) {
                    parent.deleteRecursively()
                } else if (stageDir.canonicalPath.startsWith(storage.stagingRoot.canonicalPath)) {
                    stageDir.deleteRecursively()
                }
            }
        }
    }

    override suspend fun setEnabled(skillId: String, enabled: Boolean): Result<InstalledSkillRecord> = runCatching {
        val current = registry.getById(skillId) ?: error("Skill '$skillId' nahi mili.")
        if (enabled && !current.approved) {
            error("Pehle Security/Permission approval dein, tabhi enable ho sakti hai.")
        }
        val updated = current.copy(enabled = enabled, updatedAtMs = System.currentTimeMillis())
        registry.upsert(updated)
        diagnostics.log("CONFIG", skillId, if (enabled) "Skill enabled" else "Skill disabled", updated.manifest.name)
        updated
    }

    override suspend fun setVersionPinned(skillId: String, pinned: Boolean): Result<InstalledSkillRecord> = runCatching {
        val current = registry.getById(skillId) ?: error("Skill '$skillId' nahi mili.")
        val updated = current.copy(pinnedVersion = pinned, updatedAtMs = System.currentTimeMillis())
        registry.upsert(updated)
        diagnostics.log("CONFIG", skillId, if (pinned) "Version pinned (v${current.manifest.version})" else "Version unpinned", updated.manifest.name)
        updated
    }

    override suspend fun uninstall(skillId: String, keepUserData: Boolean): Result<Unit> = runCatching {
        val current = registry.getById(skillId) ?: error("Skill '$skillId' nahi mili.")
        runCatching { File(current.installDirPath).deleteRecursively() }
        current.versionHistory.forEach { snap -> runCatching { File(snap.snapshotDirPath).deleteRecursively() } }
        if (!keepUserData) {
            runCatching { File(current.userDataDirPath).deleteRecursively() }
        }
        registry.remove(skillId)
        diagnostics.log("UNINSTALL", skillId, "Uninstalled ${current.manifest.name}", "keepUserData=$keepUserData")
    }

    override fun recoverInterruptedTransactions() {
        // Clean incomplete staging remnants from interrupted installs/downloads
        storage.stagingRoot.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
        // Verify every registered skill still has files on disk; restore latest snapshot if broken mid-update
        registry.getAll().forEach { record ->
            val dir = File(record.installDirPath)
            if (!dir.exists() || dir.listFiles().isNullOrEmpty()) {
                val snap = record.versionHistory.firstOrNull()
                if (snap != null && File(snap.snapshotDirPath).exists()) {
                    runCatching {
                        File(snap.snapshotDirPath).copyRecursively(dir, overwrite = true)
                        diagnostics.log(
                            "RECOVERY",
                            record.manifest.id,
                            "Recovered interrupted skill install",
                            "Restored snapshot v${snap.version} automatically."
                        )
                    }
                }
            }
        }
    }
}

/**
 * Component #12: Skill Update Manager.
 * Checks GitHub releases/repo commits for newer versions, respects pinned versions,
 * stages updates cleanly, and preserves userdata + version history snapshots.
 */
class SkillUpdateManager(
    private val registry: ISkillRegistry,
    private val githubConnector: GitHubConnector,
    private val repoManager: ISkillRepositoryManager,
    private val installer: ISkillInstaller,
    private val diagnostics: ISkillDiagnostics
) : ISkillUpdateManager {

    override suspend fun checkForUpdates(): Map<String, String> {
        val available = linkedMapOf<String, String>()
        registry.getAll().forEach { rec ->
            if (rec.pinnedVersion) return@forEach
            val repoSlug = GitHubConnector.parseOwnerRepo(rec.manifest.repositoryUrl)
                ?: GitHubConnector.parseOwnerRepo(rec.sourceLocation)
                ?: return@forEach

            val (owner, repo) = repoSlug
            if (rec.sourceType == SkillSourceType.GITHUB_RELEASE) {
                val rel = githubConnector.listReleases(owner, repo).getOrNull()?.firstOrNull()
                if (rel != null && rel.tagName.isNotBlank() &&
                    !rel.tagName.removePrefix("v").equals(rec.manifest.version.removePrefix("v"), ignoreCase = true)
                ) {
                    available[rec.manifest.id] = "Release ${rel.tagName}"
                }
            } else {
                val details = githubConnector.getRepositoryDetails(owner, repo).getOrNull()
                if (details != null && details.updatedAt.isNotBlank()) {
                    available[rec.manifest.id] = "GitHub (${details.updatedAt.take(10)})"
                }
            }
        }
        return available
    }

    override suspend fun updateSkill(
        skillId: String,
        explicitApproval: Boolean
    ): SkillInstallOutcome {
        val current = registry.getById(skillId)
            ?: return SkillInstallOutcome(false, "Skill '$skillId' nahi mili.")
        if (current.pinnedVersion) {
            return SkillInstallOutcome(false, "${current.manifest.name} v${current.manifest.version} par pinned hai — pehle unpin karein.")
        }
        val source = current.manifest.repositoryUrl.ifBlank { current.sourceLocation }
        val stagedRes = when (current.sourceType) {
            SkillSourceType.GITHUB_RELEASE -> {
                val slug = GitHubConnector.parseOwnerRepo(source)
                    ?: return SkillInstallOutcome(false, "GitHub repo slug invalid hai.")
                repoManager.stageFromRelease(slug.first, slug.second, null)
            }
            SkillSourceType.GITHUB_REPO, SkillSourceType.ZIP_URL -> {
                repoManager.stageFromUrl(source)
            }
            else -> {
                return SkillInstallOutcome(false, "Local/Studio skill (${current.sourceType.label}) ke liye naya ZIP ya Developer Studio edit use karein.")
            }
        }

        val staged = stagedRes.getOrElse { err ->
            diagnostics.log("ERROR", skillId, "Update check/stage failed", err.message ?: "error", isError = true)
            return SkillInstallOutcome(false, "Update fail: ${err.message}")
        }

        return installer.installStaged(
            staged = staged,
            explicitApproval = explicitApproval,
            grantedPermissions = current.approvedPermissions,
            allowOverwriteSameId = true
        )
    }
}
