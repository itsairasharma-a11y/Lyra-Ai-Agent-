package com.lyra.ai.ui.screens.skills

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.ai.core.skills.SkillEngineCoordinator
import com.lyra.ai.core.skills.model.CompatibilityReport
import com.lyra.ai.core.skills.model.GitHubConnectionAccount
import com.lyra.ai.core.skills.model.GitHubReleaseInfo
import com.lyra.ai.core.skills.model.GitHubRepoSummary
import com.lyra.ai.core.skills.model.InstalledSkillRecord
import com.lyra.ai.core.skills.model.RuntimeEnvironmentSnapshot
import com.lyra.ai.core.skills.model.SecurityReport
import com.lyra.ai.core.skills.model.SkillActivityEvent
import com.lyra.ai.core.skills.model.SkillApiSpec
import com.lyra.ai.core.skills.model.SkillExecutionRecord
import com.lyra.ai.core.skills.model.SkillManifest
import com.lyra.ai.core.skills.model.SkillRecommendation
import com.lyra.ai.core.skills.model.SkillRuntimeType
import com.lyra.ai.core.skills.model.SkillSettingsConfig
import com.lyra.ai.core.skills.model.SkillSourceType
import com.lyra.ai.core.skills.model.StagedSkillPackage
import com.lyra.ai.core.skills.network.GitHubConnector
import com.lyra.ai.core.skills.security.SkillPackageParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

enum class SkillCenterTab(val title: String, val testTag: String) {
    OVERVIEW("Skill Center", "skill_tab_overview"),
    MARKETPLACE("Marketplace", "skill_tab_marketplace"),
    INSTALLED("Installed Skills", "skill_tab_installed"),
    GITHUB("GitHub", "skill_tab_github"),
    IMPORT("Import Skill", "skill_tab_import"),
    SECURITY("Security Center", "skill_tab_security"),
    MONITOR("Monitor", "skill_tab_monitor"),
    DEPENDENCIES("Dependencies", "skill_tab_dependencies"),
    UPDATES("Updates", "skill_tab_updates"),
    HISTORY("History", "skill_tab_history"),
    STUDIO("Developer Studio", "skill_tab_studio"),
    SETTINGS("Settings", "skill_tab_settings")
}

enum class InstalledSortMode(val label: String) {
    RECENT("Recent"),
    NAME("A-Z"),
    MOST_RUN("Most Used")
}

data class SkillCenterUiState(
    val activeTab: SkillCenterTab = SkillCenterTab.OVERVIEW,
    val statusMessage: String? = null,
    val isStatusError: Boolean = false,

    // Installed & filter
    val installedSkills: List<InstalledSkillRecord> = emptyList(),
    val installedFilterQuery: String = "",
    val installedRuntimeFilter: SkillRuntimeType? = null,
    val installedSort: InstalledSortMode = InstalledSortMode.RECENT,

    // Marketplace search
    val searchQuery: String = "",
    val searchSort: String = "stars",
    val searchPage: Int = 1,
    val isSearching: Boolean = false,
    val marketplaceRepos: List<GitHubRepoSummary> = emptyList(),
    val selectedRepoDetail: GitHubRepoSummary? = null,
    val repoReleases: List<GitHubReleaseInfo> = emptyList(),
    val isLoadingRepoDetail: Boolean = false,

    // GitHub account
    val githubAccount: GitHubConnectionAccount = GitHubConnectionAccount(),
    val githubTokenInput: String = "",
    val includePrivateRepos: Boolean = false,
    val isConnectingGithub: Boolean = false,

    // Import & staged preview
    val importInput: String = "",
    val isStaging: Boolean = false,
    val stagedPackage: StagedSkillPackage? = null,
    val stagedSecurityReport: SecurityReport? = null,
    val stagedCompatReport: CompatibilityReport? = null,

    // Approval / Run / Diagnosis dialogs
    val approvalTarget: InstalledSkillRecord? = null,
    val runTarget: InstalledSkillRecord? = null,
    val runTaskInput: String = "",
    val diagnosisText: String? = null,

    // Monitor & environment
    val activeExecutions: List<SkillExecutionRecord> = emptyList(),
    val executionHistory: List<SkillExecutionRecord> = emptyList(),
    val activityEvents: List<SkillActivityEvent> = emptyList(),
    val envSnapshot: RuntimeEnvironmentSnapshot = RuntimeEnvironmentSnapshot(),

    // Updates
    val availableUpdates: Map<String, String> = emptyMap(),
    val isCheckingUpdates: Boolean = false,

    // Gemini AI Advisor
    val advisorGoalInput: String = "",
    val advisorRecommendation: SkillRecommendation? = null,
    val isAdvising: Boolean = false,

    // Developer Studio
    val studioName: String = "My Custom Skill",
    val studioId: String = "my-custom-skill",
    val studioDescription: String = "Analyzes input and returns structured steps.",
    val studioRuntime: SkillRuntimeType = SkillRuntimeType.INSTRUCTION,
    val studioEntryPoint: String = "SKILL.md",
    val studioCode: String = DEFAULT_STUDIO_MD,
    val studioApiUrl: String = "https://api.github.com/zen",
    val studioPermissionsCsv: String = "",
    val studioValidationErrors: List<String> = emptyList(),
    val studioLastReport: SecurityReport? = null,

    // Settings & backup
    val settingsConfig: SkillSettingsConfig = SkillSettingsConfig(),
    val exportedJsonPreview: String? = null,
    val backupImportInput: String = ""
) {
    companion object {
        val DEFAULT_STUDIO_MD = """
            ---
            id: my-custom-skill
            name: My Custom Skill
            version: 1.0.0
            author: LYRA Developer
            runtime: instruction
            ---
            # My Custom Skill
            Analyze the user's goal step by step, verify prerequisites honestly, and give actionable output.
        """.trimIndent()
    }
}

class SkillCenterViewModel(
    private val coordinator: SkillEngineCoordinator
) : ViewModel() {

    private val _uiState = MutableStateFlow(SkillCenterUiState())
    val uiState: StateFlow<SkillCenterUiState> = _uiState.asStateFlow()

    init {
        observeCoordinatorFlows()
        refreshEnvironment(force = false)
    }

    private fun observeCoordinatorFlows() {
        viewModelScope.launch {
            coordinator.registry.skillsFlow.collect { list ->
                _uiState.update { it.copy(installedSkills = list) }
            }
        }
        viewModelScope.launch {
            coordinator.gitHubConnector.accountState.collect { acc ->
                _uiState.update { it.copy(githubAccount = acc, includePrivateRepos = acc.includePrivateRepos) }
            }
        }
        viewModelScope.launch {
            coordinator.executionController.activeExecutions.collect { active ->
                _uiState.update { it.copy(activeExecutions = active) }
            }
        }
        viewModelScope.launch {
            coordinator.executionController.executionHistory.collect { hist ->
                _uiState.update { it.copy(executionHistory = hist) }
            }
        }
        viewModelScope.launch {
            coordinator.diagnostics.eventsFlow.collect { ev ->
                _uiState.update { it.copy(activityEvents = ev) }
            }
        }
        viewModelScope.launch {
            coordinator.compatibilityAnalyzer.environmentSnapshot.collect { env ->
                _uiState.update { it.copy(envSnapshot = env) }
            }
        }
        viewModelScope.launch {
            coordinator.settingsStore.configFlow.collect { cfg ->
                _uiState.update { it.copy(settingsConfig = cfg) }
            }
        }
    }

    fun selectTab(tab: SkillCenterTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == SkillCenterTab.MARKETPLACE && _uiState.value.marketplaceRepos.isEmpty()) {
            searchMarketplace(resetPage = true)
        }
    }

    fun clearStatus() = _uiState.update { it.copy(statusMessage = null, isStatusError = false) }
    private fun postStatus(msg: String, isError: Boolean = false) {
        _uiState.update { it.copy(statusMessage = msg, isStatusError = isError) }
    }

    // --- Marketplace & GitHub ---
    fun onSearchQueryChange(q: String) = _uiState.update { it.copy(searchQuery = q) }
    fun onSearchSortChange(sort: String) {
        _uiState.update { it.copy(searchSort = sort, searchPage = 1) }
        searchMarketplace(resetPage = true)
    }

    fun searchMarketplace(resetPage: Boolean = true, pageOverride: Int? = null) {
        val page = pageOverride ?: if (resetPage) 1 else _uiState.value.searchPage
        viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, searchPage = page) }
            val res = coordinator.discoveryEngine.discoverSkills(
                query = _uiState.value.searchQuery,
                sort = _uiState.value.searchSort,
                page = page
            )
            res.fold(
                onSuccess = { repos ->
                    coordinator.diagnostics.log("SEARCH", "marketplace", "Searched '${_uiState.value.searchQuery}'", "Found ${repos.size} repos (page $page)")
                    _uiState.update { it.copy(isSearching = false, marketplaceRepos = repos) }
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isSearching = false) }
                    postStatus("GitHub search error: ${err.message}", isError = true)
                }
            )
        }
    }

    fun inspectRepo(repo: GitHubRepoSummary) {
        _uiState.update { it.copy(selectedRepoDetail = repo, isLoadingRepoDetail = true, repoReleases = emptyList()) }
        viewModelScope.launch {
            val inspected = coordinator.discoveryEngine.inspectRepository(repo.fullName).getOrDefault(repo)
            val rels = coordinator.gitHubConnector.listReleases(repo.owner, repo.name).getOrDefault(emptyList())
            _uiState.update {
                it.copy(
                    selectedRepoDetail = inspected,
                    repoReleases = rels,
                    isLoadingRepoDetail = false
                )
            }
        }
    }

    fun dismissRepoDetail() = _uiState.update { it.copy(selectedRepoDetail = null, repoReleases = emptyList()) }

    fun onGithubTokenChange(t: String) = _uiState.update { it.copy(githubTokenInput = t) }
    fun onIncludePrivateChange(v: Boolean) = _uiState.update { it.copy(includePrivateRepos = v) }

    fun connectGithub() {
        val token = _uiState.value.githubTokenInput.trim()
        if (token.isBlank()) {
            postStatus("Valid GitHub PAT token enter karein.", isError = true)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isConnectingGithub = true) }
            val res = coordinator.gitHubConnector.connectWithToken(token, _uiState.value.includePrivateRepos)
            res.fold(
                onSuccess = { acc ->
                    _uiState.update { it.copy(isConnectingGithub = false, githubTokenInput = "") }
                    coordinator.diagnostics.log("GITHUB", "account", "Connected GitHub @${acc.username}", "Private=${acc.includePrivateRepos}")
                    postStatus("GitHub connected as @${acc.username}!")
                },
                onFailure = { err ->
                    _uiState.update { it.copy(isConnectingGithub = false) }
                    postStatus("GitHub connect failed: ${err.message}", isError = true)
                }
            )
        }
    }

    fun disconnectGithub() {
        viewModelScope.launch {
            coordinator.gitHubConnector.disconnect()
            postStatus("GitHub token safely cleared from AndroidKeyStore.")
        }
    }

    fun refreshRateLimit() {
        viewModelScope.launch {
            coordinator.gitHubConnector.refreshRateLimit()
                .onSuccess { postStatus("GitHub rate limit: ${it.remaining}/${it.limit} remaining") }
                .onFailure { postStatus("Rate limit check failed: ${it.message}", isError = true) }
        }
    }

    // --- Import & Stage ---
    fun onImportInputChange(v: String) = _uiState.update { it.copy(importInput = v) }

    fun stageFromUrl(url: String = _uiState.value.importInput) {
        val clean = url.trim()
        if (clean.isBlank()) {
            postStatus("GitHub URL, slug (owner/repo), ya ZIP URL enter karein.", isError = true)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isStaging = true, selectedRepoDetail = null) }
            val res = coordinator.repositoryManager.stageFromUrl(clean)
            handleStagedResult(res)
        }
    }

    fun stageFromRelease(owner: String, repo: String, tagName: String?) {
        viewModelScope.launch {
            _uiState.update { it.copy(isStaging = true, selectedRepoDetail = null) }
            val res = coordinator.repositoryManager.stageFromRelease(owner, repo, tagName)
            handleStagedResult(res)
        }
    }

    fun stageFromLocalUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isStaging = true) }
            val res = coordinator.repositoryManager.stageFromLocalUri(context, uri)
            handleStagedResult(res)
        }
    }

    private suspend fun handleStagedResult(res: Result<StagedSkillPackage>) {
        res.fold(
            onSuccess = { staged ->
                val sec = coordinator.securityScanner.scanStagedPackage(staged)
                val deps = coordinator.dependencyResolver.resolveDependencies(staged.manifest)
                val compat = coordinator.compatibilityAnalyzer.analyze(staged.manifest, deps)
                coordinator.diagnostics.log("SCAN", staged.manifest.id, "Staged & scanned ${staged.manifest.name}", "Trust=${sec.trustState.label}, critical=${sec.criticalCount}")
                _uiState.update {
                    it.copy(
                        isStaging = false,
                        stagedPackage = staged,
                        stagedSecurityReport = sec,
                        stagedCompatReport = compat
                    )
                }
            },
            onFailure = { err ->
                _uiState.update { it.copy(isStaging = false) }
                coordinator.diagnostics.log("ERROR", "import", "Import/stage failed", err.message ?: "error", isError = true)
                postStatus("Package load/validation failed: ${err.message}", isError = true)
            }
        )
    }

    fun dismissStagedPreview() = _uiState.update {
        it.copy(stagedPackage = null, stagedSecurityReport = null, stagedCompatReport = null)
    }

    fun confirmInstallStaged(explicitApprove: Boolean, overwriteDuplicate: Boolean = false) {
        val staged = _uiState.value.stagedPackage ?: return
        viewModelScope.launch {
            val outcome = coordinator.installer.installStaged(
                staged = staged,
                explicitApproval = explicitApprove,
                grantedPermissions = staged.manifest.requiredPermissions.toSet(),
                allowOverwriteSameId = overwriteDuplicate
            )
            dismissStagedPreview()
            postStatus(outcome.message, isError = !outcome.ok)
            if (outcome.ok) {
                _uiState.update { it.copy(activeTab = SkillCenterTab.INSTALLED) }
            }
        }
    }

    // --- Installed Management & Permissions ---
    fun onInstalledFilterQueryChange(q: String) = _uiState.update { it.copy(installedFilterQuery = q) }
    fun onInstalledRuntimeFilterChange(rt: SkillRuntimeType?) = _uiState.update { it.copy(installedRuntimeFilter = rt) }
    fun onInstalledSortChange(sort: InstalledSortMode) = _uiState.update { it.copy(installedSort = sort) }

    fun toggleSkillEnabled(record: InstalledSkillRecord, enabled: Boolean) {
        viewModelScope.launch {
            coordinator.installer.setEnabled(record.manifest.id, enabled)
                .onSuccess { postStatus("${record.manifest.name} ${if (enabled) "enabled" else "disabled"}.") }
                .onFailure {
                    if (!record.approved && enabled) {
                        _uiState.update { st -> st.copy(approvalTarget = record) }
                    }
                    postStatus(it.message ?: "Toggle failed", isError = true)
                }
        }
    }

    fun togglePinVersion(record: InstalledSkillRecord) {
        viewModelScope.launch {
            coordinator.installer.setVersionPinned(record.manifest.id, !record.pinnedVersion)
                .onSuccess { postStatus("${record.manifest.name} ${if (it.pinnedVersion) "pinned" else "unpinned"}.") }
                .onFailure { postStatus(it.message ?: "Pin update failed", isError = true) }
        }
    }

    fun openApprovalDialog(record: InstalledSkillRecord) = _uiState.update { it.copy(approvalTarget = record) }
    fun dismissApprovalDialog() = _uiState.update { it.copy(approvalTarget = null) }

    fun approveSkill(skillId: String, permissions: Set<String>) {
        viewModelScope.launch {
            coordinator.permissionManager.approveSkill(skillId, permissions)
                .onSuccess {
                    dismissApprovalDialog()
                    postStatus("${it.manifest.name} approved aur enabled!")
                }
                .onFailure { postStatus(it.message ?: "Approval failed", isError = true) }
        }
    }

    fun revokeApproval(skillId: String) {
        viewModelScope.launch {
            coordinator.permissionManager.revokeSkillApproval(skillId)
                .onSuccess { postStatus("${it.manifest.name} approval revoked.") }
                .onFailure { postStatus(it.message ?: "Revoke failed", isError = true) }
        }
    }

    fun quarantineSkill(skillId: String) {
        viewModelScope.launch {
            coordinator.permissionManager.quarantineSkill(skillId)
                .onSuccess {
                    dismissApprovalDialog()
                    postStatus("${it.manifest.name} moved to Security Quarantine.", isError = true)
                }
        }
    }

    fun uninstallSkill(skillId: String, keepUserData: Boolean) {
        viewModelScope.launch {
            coordinator.installer.uninstall(skillId, keepUserData)
                .onSuccess { postStatus("Skill uninstalled (userData preserved=$keepUserData).") }
                .onFailure { postStatus(it.message ?: "Uninstall failed", isError = true) }
        }
    }

    fun exportSkillZip(skillId: String) {
        viewModelScope.launch {
            coordinator.exportSkillZip(skillId)
                .onSuccess { f -> postStatus("Skill ZIP exported: ${f.name} (${f.length() / 1024} KB)") }
                .onFailure { postStatus("Export failed: ${it.message}", isError = true) }
        }
    }

    // --- Execution Monitor ---
    fun openRunDialog(record: InstalledSkillRecord) =
        _uiState.update { it.copy(runTarget = record, runTaskInput = "") }

    fun dismissRunDialog() = _uiState.update { it.copy(runTarget = null, runTaskInput = "") }
    fun onRunTaskInputChange(v: String) = _uiState.update { it.copy(runTaskInput = v) }

    fun executeTargetSkill() {
        val target = _uiState.value.runTarget ?: return
        val input = _uiState.value.runTaskInput.trim().ifBlank { "Run ${target.manifest.name}" }
        dismissRunDialog()
        _uiState.update { it.copy(activeTab = SkillCenterTab.MONITOR) }
        coordinator.executionController.launchSkillAsync(target.manifest.id, input, emptyMap(), interactiveApproval = true)
    }

    fun stopExecution(executionId: String) = coordinator.executionController.stopExecution(executionId)
    fun emergencyStopAll() {
        coordinator.executionController.emergencyStopAll()
        postStatus("Emergency Stop executed — all active skills halted.", isError = true)
    }

    fun retryExecution(executionId: String) {
        viewModelScope.launch { coordinator.executionController.retryExecution(executionId) }
    }

    fun diagnoseFailure(record: SkillExecutionRecord) {
        viewModelScope.launch {
            _uiState.update { it.copy(diagnosisText = "Analyzing failure with LYRA AI...") }
            val diag = coordinator.brainAdvisor.diagnoseFailure(record)
            _uiState.update { it.copy(diagnosisText = diag) }
        }
    }

    fun clearDiagnosis() = _uiState.update { it.copy(diagnosisText = null) }

    // --- Dependencies & Updates ---
    fun refreshEnvironment(force: Boolean = true) {
        viewModelScope.launch {
            val snap = coordinator.compatibilityAnalyzer.refreshEnvironment(force = force)
            if (force) postStatus("Runtime probe refreshed: ${snap.detailNote}")
        }
    }

    fun checkUpdates() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingUpdates = true) }
            val map = coordinator.updateManager.checkForUpdates()
            _uiState.update { it.copy(isCheckingUpdates = false, availableUpdates = map) }
            postStatus(
                if (map.isEmpty()) "All installed skills up to date (or pinned)."
                else "${map.size} skill update(s) available!"
            )
        }
    }

    fun updateSkill(skillId: String) {
        viewModelScope.launch {
            val outcome = coordinator.updateManager.updateSkill(skillId, explicitApproval = false)
            postStatus(outcome.message, isError = !outcome.ok)
            if (outcome.ok) checkUpdates()
        }
    }

    fun rollbackSkill(skillId: String, targetVersion: String? = null) {
        viewModelScope.launch {
            coordinator.rollbackManager.rollback(skillId, targetVersion)
                .onSuccess { postStatus("Rolled back ${it.manifest.name} to v${it.manifest.version}.") }
                .onFailure { postStatus("Rollback failed: ${it.message}", isError = true) }
        }
    }

    // --- Gemini AI Skill Advisor ---
    fun onAdvisorGoalChange(g: String) = _uiState.update { it.copy(advisorGoalInput = g) }

    fun analyzeGoalWithGemini() {
        val goal = _uiState.value.advisorGoalInput.trim()
        if (goal.isBlank()) {
            postStatus("Koi goal likhein (jaise 'Build an Android APK' ya 'Scrape RSS news').", isError = true)
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isAdvising = true) }
            val rec = coordinator.brainAdvisor.analyzeAndRecommendSkills(goal)
            _uiState.update { it.copy(isAdvising = false, advisorRecommendation = rec) }
        }
    }

    // --- History & Settings & Backup ---
    fun clearActivityLogs() {
        coordinator.diagnostics.clear()
        postStatus("Activity logs cleared.")
    }

    fun exportActivityLogsJson() {
        _uiState.update { it.copy(exportedJsonPreview = coordinator.diagnostics.exportLogsJson()) }
    }

    fun exportRegistryBackup() {
        _uiState.update { it.copy(exportedJsonPreview = coordinator.registry.exportBackupJson()) }
    }

    fun dismissExportPreview() = _uiState.update { it.copy(exportedJsonPreview = null) }
    fun onBackupImportInputChange(v: String) = _uiState.update { it.copy(backupImportInput = v) }

    fun importBackupMetadata() {
        val raw = _uiState.value.backupImportInput.trim()
        if (raw.isBlank()) return
        coordinator.registry.importBackupMetadata(raw)
            .onSuccess { cnt ->
                _uiState.update { it.copy(backupImportInput = "") }
                postStatus("$cnt skill records restored (re-approval required before run).")
            }
            .onFailure { postStatus("Backup import failed: ${it.message}", isError = true) }
    }

    fun updateSettings(transform: (SkillSettingsConfig) -> SkillSettingsConfig) {
        coordinator.settingsStore.update(transform)
    }

    // --- Developer Studio ---
    fun updateStudioFields(
        name: String = _uiState.value.studioName,
        id: String = _uiState.value.studioId,
        desc: String = _uiState.value.studioDescription,
        runtime: SkillRuntimeType = _uiState.value.studioRuntime,
        entryPoint: String = _uiState.value.studioEntryPoint,
        code: String = _uiState.value.studioCode,
        apiUrl: String = _uiState.value.studioApiUrl,
        permsCsv: String = _uiState.value.studioPermissionsCsv
    ) {
        _uiState.update {
            it.copy(
                studioName = name,
                studioId = id,
                studioDescription = desc,
                studioRuntime = runtime,
                studioEntryPoint = entryPoint,
                studioCode = code,
                studioApiUrl = apiUrl,
                studioPermissionsCsv = permsCsv
            )
        }
    }

    fun applyStudioTemplate(runtime: SkillRuntimeType) {
        val (entry, code) = when (runtime) {
            SkillRuntimeType.INSTRUCTION -> "SKILL.md" to SkillCenterUiState.DEFAULT_STUDIO_MD
            SkillRuntimeType.PYTHON -> "main.py" to "import os\ntask = os.environ.get('LYRA_SKILL_TASK', '')\nprint(f'Python skill processed: {task}')\n"
            SkillRuntimeType.JAVASCRIPT -> "index.js" to "// Runs in Node.js or LYRA Restricted Sandbox\nconsole.log(\"JS Skill Task: \" + task);\n"
            SkillRuntimeType.SHELL -> "run.sh" to "#!/usr/bin/env bash\necho \"Shell Skill Task: ${'$'}LYRA_SKILL_TASK\"\n"
            SkillRuntimeType.API -> "api" to "{\n  \"info\": \"HTTPS API call using apiUrl below\"\n}"
            SkillRuntimeType.NATIVE -> "native" to "Native Tool Proxy"
        }
        _uiState.update {
            it.copy(studioRuntime = runtime, studioEntryPoint = entry, studioCode = code, studioValidationErrors = emptyList(), studioLastReport = null)
        }
    }

    fun validateStudioPackage() {
        val st = _uiState.value
        val normId = SkillPackageParser.normalizeSkillId(st.studioId.ifBlank { st.studioName })
        val perms = st.studioPermissionsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val manifest = SkillManifest(
            id = normId,
            name = st.studioName.trim(),
            description = st.studioDescription.trim(),
            version = "1.0.0",
            author = "LYRA Developer Studio",
            entryPoint = st.studioEntryPoint.trim().ifBlank { "SKILL.md" },
            runtimeType = st.studioRuntime,
            requiredPermissions = perms,
            apiSpec = if (st.studioRuntime == SkillRuntimeType.API) {
                SkillApiSpec(method = "GET", url = st.studioApiUrl.trim())
            } else null
        )
        val errors = coordinator.packageParser.validateManifest(manifest)
        val findings = coordinator.securityScanner.scanTextPayload(st.studioCode, manifest.entryPoint)
        _uiState.update {
            it.copy(
                studioId = normId,
                studioValidationErrors = errors + findings.map { f -> "[${f.severity}] ${f.title}" }
            )
        }
        if (errors.isEmpty()) {
            postStatus("Studio manifest valid (${findings.size} scan notice).")
        } else {
            postStatus("${errors.size} validation error(s) found.", isError = true)
        }
    }

    fun stageAndInstallStudioSkill() {
        val st = _uiState.value
        val normId = SkillPackageParser.normalizeSkillId(st.studioId.ifBlank { st.studioName })
        val perms = st.studioPermissionsCsv.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val entry = st.studioEntryPoint.trim().ifBlank { "SKILL.md" }
        val manifestJson = JSONObject().apply {
            put("id", normId)
            put("name", st.studioName.trim())
            put("description", st.studioDescription.trim())
            put("version", "1.0.0")
            put("author", "LYRA Developer Studio")
            put("runtimeType", st.studioRuntime.name.lowercase())
            put("entryPoint", entry)
            put("requiredPermissions", JSONArray(perms))
            if (st.studioRuntime == SkillRuntimeType.API) {
                put("apiSpec", JSONObject().apply {
                    put("method", "GET")
                    put("url", st.studioApiUrl.trim())
                    put("allowedDomains", JSONArray())
                })
            }
        }.toString(2)

        val files = linkedMapOf("lyra-skill.json" to manifestJson)
        if (st.studioRuntime != SkillRuntimeType.API && st.studioRuntime != SkillRuntimeType.NATIVE) {
            files[entry] = st.studioCode
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isStaging = true) }
            val res = coordinator.repositoryManager.stageFromRawFiles(
                files = files,
                sourceType = SkillSourceType.DEVELOPER_STUDIO,
                sourceLocation = "lyra://developer-studio/$normId"
            )
            handleStagedResult(res)
        }
    }
}
