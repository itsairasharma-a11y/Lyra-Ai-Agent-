package com.lyra.ai.core.skills.storage

import com.lyra.ai.core.coding.SecretRedactor
import com.lyra.ai.core.skills.model.CompatibilityReport
import com.lyra.ai.core.skills.model.DependencyStatus
import com.lyra.ai.core.skills.model.ISkillDiagnostics
import com.lyra.ai.core.skills.model.ISkillRegistry
import com.lyra.ai.core.skills.model.InstalledSkillRecord
import com.lyra.ai.core.skills.model.SecurityFinding
import com.lyra.ai.core.skills.model.SecurityReport
import com.lyra.ai.core.skills.model.SecuritySeverity
import com.lyra.ai.core.skills.model.SkillActivityEvent
import com.lyra.ai.core.skills.model.SkillApiSpec
import com.lyra.ai.core.skills.model.SkillManifest
import com.lyra.ai.core.skills.model.SkillRuntimeType
import com.lyra.ai.core.skills.model.SkillSettingsConfig
import com.lyra.ai.core.skills.model.SkillSourceType
import com.lyra.ai.core.skills.model.SkillTrustState
import com.lyra.ai.core.skills.model.SkillVersionSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Organized local filesystem layout for LYRA Skill Engine:
 *  - skills_root/installed/<skillId>/       Active skill package files
 *  - skills_root/userdata/<skillId>/        Preserved across updates & rollbacks
 *  - skills_root/snapshots/<skillId>/<ver>/ Rollback history snapshots
 *  - skills_root/staging/                   Transactional staging area
 *  - skills_root/registry.json              Atomic skill registry & reports
 *  - skills_root/activity_logs.json         Redacted diagnostics & activity logs
 *  - skills_root/settings.json              Skill Engine settings
 */
class SkillStorageLayout(val rootDir: File) {
    val installedRoot: File = File(rootDir, "installed")
    val userDataRoot: File = File(rootDir, "userdata")
    val snapshotsRoot: File = File(rootDir, "snapshots")
    val stagingRoot: File = File(rootDir, "staging")
    val registryFile: File = File(rootDir, "registry.json")
    val logsFile: File = File(rootDir, "activity_logs.json")
    val settingsFile: File = File(rootDir, "settings.json")
    val executionRecoverFile: File = File(rootDir, "active_executions.json")

    init {
        listOf(rootDir, installedRoot, userDataRoot, snapshotsRoot, stagingRoot).forEach { it.mkdirs() }
    }

    fun installDirFor(skillId: String): File = File(installedRoot, sanitizeSegment(skillId))
    fun userDataDirFor(skillId: String): File = File(userDataRoot, sanitizeSegment(skillId)).apply { mkdirs() }
    fun snapshotDirFor(skillId: String, version: String, tag: Long): File =
        File(File(snapshotsRoot, sanitizeSegment(skillId)), "${sanitizeSegment(version)}_$tag")

    companion object {
        fun sanitizeSegment(raw: String): String =
            raw.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "skill" }

        fun writeAtomicText(target: File, content: String) {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}

/**
 * Component #16: Diagnostics and Activity Logging (redacts secrets automatically).
 */
class SkillDiagnostics(
    private val logsFile: File
) : ISkillDiagnostics {

    private val lock = Any()
    private val _eventsFlow = MutableStateFlow<List<SkillActivityEvent>>(loadLogs())
    override val eventsFlow: StateFlow<List<SkillActivityEvent>> = _eventsFlow.asStateFlow()

    override fun log(kind: String, skillId: String, title: String, detail: String, isError: Boolean) {
        val event = SkillActivityEvent(
            id = "ev_${UUID.randomUUID().toString().take(8)}",
            timestampMs = System.currentTimeMillis(),
            kind = kind.uppercase(),
            skillId = skillId,
            title = SecretRedactor.redact(title).take(140),
            detail = SecretRedactor.redact(detail).take(800),
            isError = isError
        )
        synchronized(lock) {
            val next = (listOf(event) + _eventsFlow.value).take(MAX_LOG_EVENTS)
            _eventsFlow.value = next
            saveLogsLocked(next)
        }
    }

    override fun clear() {
        synchronized(lock) {
            _eventsFlow.value = emptyList()
            saveLogsLocked(emptyList())
        }
    }

    override fun exportLogsJson(): String {
        val arr = JSONArray()
        _eventsFlow.value.forEach { ev ->
            arr.put(JSONObject().apply {
                put("id", ev.id)
                put("timestampMs", ev.timestampMs)
                put("kind", ev.kind)
                put("skillId", ev.skillId)
                put("title", ev.title)
                put("detail", ev.detail)
                put("isError", ev.isError)
            })
        }
        return JSONObject().put("events", arr).toString(2)
    }

    private fun loadLogs(): List<SkillActivityEvent> {
        if (!logsFile.exists()) return emptyList()
        return runCatching {
            val root = JSONObject(logsFile.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("events") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        SkillActivityEvent(
                            id = o.optString("id", ""),
                            timestampMs = o.optLong("timestampMs", 0L),
                            kind = o.optString("kind", "INFO"),
                            skillId = o.optString("skillId", ""),
                            title = o.optString("title", ""),
                            detail = o.optString("detail", ""),
                            isError = o.optBoolean("isError", false)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveLogsLocked(events: List<SkillActivityEvent>) {
        val arr = JSONArray()
        events.forEach { ev ->
            arr.put(JSONObject().apply {
                put("id", ev.id)
                put("timestampMs", ev.timestampMs)
                put("kind", ev.kind)
                put("skillId", ev.skillId)
                put("title", ev.title)
                put("detail", ev.detail)
                put("isError", ev.isError)
            })
        }
        SkillStorageLayout.writeAtomicText(logsFile, JSONObject().put("events", arr).toString())
    }

    companion object {
        private const val MAX_LOG_EVENTS = 250
    }
}

/**
 * Persistent settings store for Skill Engine configuration.
 */
class SkillSettingsStore(private val settingsFile: File) {
    private val lock = Any()
    private val _configFlow = MutableStateFlow(load())
    val configFlow: StateFlow<SkillSettingsConfig> = _configFlow.asStateFlow()

    fun get(): SkillSettingsConfig = _configFlow.value

    fun update(transform: (SkillSettingsConfig) -> SkillSettingsConfig) {
        synchronized(lock) {
            val next = transform(_configFlow.value)
            _configFlow.value = next
            val json = JSONObject().apply {
                put("autoSecurityScan", next.autoSecurityScan)
                put("requireApprovalForAllImported", next.requireApprovalForAllImported)
                put("allowPrivateGithubRepos", next.allowPrivateGithubRepos)
                put("allowedNetworkDomainsCsv", next.allowedNetworkDomainsCsv)
                put("executionTimeoutSec", next.executionTimeoutSec.coerceIn(10, 240))
                put("maxOutputKb", next.maxOutputKb.coerceIn(8, 256))
                put("keepRollbackSnapshots", next.keepRollbackSnapshots.coerceIn(1, 15))
                put("syncSkillHistoryToMemory", next.syncSkillHistoryToMemory)
            }
            SkillStorageLayout.writeAtomicText(settingsFile, json.toString())
        }
    }

    private fun load(): SkillSettingsConfig {
        if (!settingsFile.exists()) return SkillSettingsConfig()
        return runCatching {
            val o = JSONObject(settingsFile.readText(Charsets.UTF_8))
            SkillSettingsConfig(
                autoSecurityScan = o.optBoolean("autoSecurityScan", true),
                requireApprovalForAllImported = o.optBoolean("requireApprovalForAllImported", true),
                allowPrivateGithubRepos = o.optBoolean("allowPrivateGithubRepos", false),
                allowedNetworkDomainsCsv = o.optString(
                    "allowedNetworkDomainsCsv",
                    "api.github.com,raw.githubusercontent.com,api.open-meteo.com"
                ),
                executionTimeoutSec = o.optInt("executionTimeoutSec", 45).coerceIn(10, 240),
                maxOutputKb = o.optInt("maxOutputKb", 64).coerceIn(8, 256),
                keepRollbackSnapshots = o.optInt("keepRollbackSnapshots", 5).coerceIn(1, 15),
                syncSkillHistoryToMemory = o.optBoolean("syncSkillHistoryToMemory", true)
            )
        }.getOrDefault(SkillSettingsConfig())
    }
}

/**
 * Component #14: Skill Registry backed by atomic JSON persistence.
 */
class SkillRegistry(
    private val storage: SkillStorageLayout
) : ISkillRegistry {

    private val lock = Any()
    private val _skillsFlow = MutableStateFlow<List<InstalledSkillRecord>>(loadAll())
    override val skillsFlow: StateFlow<List<InstalledSkillRecord>> = _skillsFlow.asStateFlow()

    override fun getAll(): List<InstalledSkillRecord> = _skillsFlow.value

    override fun getById(skillId: String): InstalledSkillRecord? =
        _skillsFlow.value.firstOrNull { it.manifest.id.equals(skillId, ignoreCase = true) }

    override fun getEnabledApproved(): List<InstalledSkillRecord> =
        _skillsFlow.value.filter { it.enabled && it.approved && it.trustState != SkillTrustState.BLOCKED_QUARANTINED }

    override fun findDuplicates(manifest: SkillManifest, sha256: String): InstalledSkillRecord? =
        _skillsFlow.value.firstOrNull { existing ->
            existing.manifest.id.equals(manifest.id, ignoreCase = true) ||
                (sha256.isNotBlank() && existing.securityReport.packageSha256 == sha256) ||
                (manifest.repositoryUrl.isNotBlank() &&
                    existing.manifest.repositoryUrl.equals(manifest.repositoryUrl, ignoreCase = true))
        }

    override fun upsert(record: InstalledSkillRecord) {
        synchronized(lock) {
            val filtered = _skillsFlow.value.filterNot { it.manifest.id == record.manifest.id }
            val next = (listOf(record) + filtered).sortedByDescending { it.updatedAtMs }
            _skillsFlow.value = next
            saveAllLocked(next)
        }
    }

    override fun remove(skillId: String) {
        synchronized(lock) {
            val next = _skillsFlow.value.filterNot { it.manifest.id.equals(skillId, ignoreCase = true) }
            _skillsFlow.value = next
            saveAllLocked(next)
        }
    }

    override fun exportBackupJson(): String {
        val arr = JSONArray()
        _skillsFlow.value.forEach { arr.put(encodeRecord(it)) }
        return JSONObject()
            .put("backupFormat", "lyra_skill_engine_v1")
            .put("exportedAtMs", System.currentTimeMillis())
            .put("skills", arr)
            .toString(2)
    }

    override fun importBackupMetadata(json: String): Result<Int> = runCatching {
        val root = JSONObject(json)
        val arr = root.optJSONArray("skills") ?: error("Invalid backup JSON: 'skills' missing.")
        var imported = 0
        for (i in 0 until arr.length()) {
            val rec = decodeRecord(arr.getJSONObject(i)) ?: continue
            // Force explicit re-approval if imported from backup metadata
            val safeRec = rec.copy(approved = false, enabled = false)
            if (getById(safeRec.manifest.id) == null) {
                upsert(safeRec)
                imported++
            }
        }
        imported
    }

    private fun loadAll(): List<InstalledSkillRecord> {
        if (!storage.registryFile.exists()) return emptyList()
        return runCatching {
            val root = JSONObject(storage.registryFile.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("skills") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    decodeRecord(arr.getJSONObject(i))?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveAllLocked(records: List<InstalledSkillRecord>) {
        val arr = JSONArray()
        records.forEach { arr.put(encodeRecord(it)) }
        val root = JSONObject()
            .put("schemaVersion", 1)
            .put("updatedAtMs", System.currentTimeMillis())
            .put("skills", arr)
        SkillStorageLayout.writeAtomicText(storage.registryFile, root.toString())
    }

    private fun encodeRecord(r: InstalledSkillRecord): JSONObject = JSONObject().apply {
        put("manifest", encodeManifest(r.manifest))
        put("sourceType", r.sourceType.name)
        put("sourceLocation", r.sourceLocation)
        put("installDirPath", r.installDirPath)
        put("userDataDirPath", r.userDataDirPath)
        put("enabled", r.enabled)
        put("approved", r.approved)
        put("approvedPermissions", JSONArray(r.approvedPermissions.toList()))
        put("trustState", r.trustState.name)
        put("pinnedVersion", r.pinnedVersion)
        put("securityReport", encodeSecurityReport(r.securityReport))
        put("compatibilityReport", encodeCompatibility(r.compatibilityReport))
        put("installedAtMs", r.installedAtMs)
        put("updatedAtMs", r.updatedAtMs)
        put("lastRunAtMs", r.lastRunAtMs ?: JSONObject.NULL)
        put("runCount", r.runCount)
        put("failureCount", r.failureCount)
        put("versionHistory", JSONArray().apply {
            r.versionHistory.forEach { snap ->
                put(JSONObject().apply {
                    put("version", snap.version)
                    put("sha256", snap.sha256)
                    put("installedAtMs", snap.installedAtMs)
                    put("snapshotDirPath", snap.snapshotDirPath)
                    put("note", snap.note)
                })
            }
        })
    }

    private fun decodeRecord(o: JSONObject): InstalledSkillRecord? = runCatching {
        val manifest = decodeManifest(o.getJSONObject("manifest"))
        val sourceType = runCatching { SkillSourceType.valueOf(o.optString("sourceType")) }
            .getOrDefault(SkillSourceType.LOCAL_FILE)
        val trustState = runCatching { SkillTrustState.valueOf(o.optString("trustState")) }
            .getOrDefault(SkillTrustState.UNVERIFIED)
        val lastRun = if (o.isNull("lastRunAtMs")) null else o.optLong("lastRunAtMs")
        val histArr = o.optJSONArray("versionHistory") ?: JSONArray()
        val history = buildList {
            for (i in 0 until histArr.length()) {
                val h = histArr.getJSONObject(i)
                add(
                    SkillVersionSnapshot(
                        version = h.optString("version"),
                        sha256 = h.optString("sha256"),
                        installedAtMs = h.optLong("installedAtMs"),
                        snapshotDirPath = h.optString("snapshotDirPath"),
                        note = h.optString("note", "")
                    )
                )
            }
        }
        InstalledSkillRecord(
            manifest = manifest,
            sourceType = sourceType,
            sourceLocation = o.optString("sourceLocation"),
            installDirPath = o.optString("installDirPath"),
            userDataDirPath = o.optString("userDataDirPath"),
            enabled = o.optBoolean("enabled", false),
            approved = o.optBoolean("approved", false),
            approvedPermissions = toStringList(o.optJSONArray("approvedPermissions")).toSet(),
            trustState = trustState,
            pinnedVersion = o.optBoolean("pinnedVersion", false),
            securityReport = decodeSecurityReport(o.optJSONObject("securityReport"), manifest.id),
            compatibilityReport = decodeCompatibility(o.optJSONObject("compatibilityReport")),
            installedAtMs = o.optLong("installedAtMs", System.currentTimeMillis()),
            updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis()),
            lastRunAtMs = lastRun,
            runCount = o.optInt("runCount", 0),
            failureCount = o.optInt("failureCount", 0),
            versionHistory = history
        )
    }.getOrNull()

    private fun encodeManifest(m: SkillManifest): JSONObject = JSONObject().apply {
        put("id", m.id)
        put("name", m.name)
        put("description", m.description)
        put("version", m.version)
        put("author", m.author)
        put("repositoryUrl", m.repositoryUrl)
        put("entryPoint", m.entryPoint)
        put("runtimeType", m.runtimeType.name)
        put("dependencies", JSONArray(m.dependencies))
        put("requiredPermissions", JSONArray(m.requiredPermissions))
        put("supportedAndroidMinSdk", m.supportedAndroidMinSdk)
        put("supportedAndroidMaxSdk", m.supportedAndroidMaxSdk)
        put("minRuntimeRequirements", JSONArray(m.minRuntimeRequirements))
        put("integritySha256", m.integritySha256)
        put("tags", JSONArray(m.tags))
        put("nativeToolName", m.nativeToolName)
        m.apiSpec?.let { api ->
            put("apiSpec", JSONObject().apply {
                put("method", api.method)
                put("url", api.url)
                put("headers", JSONObject(api.headers))
                put("bodyTemplate", api.bodyTemplate)
                put("allowedDomains", JSONArray(api.allowedDomains))
                put("timeoutMs", api.timeoutMs)
            })
        }
    }

    private fun decodeManifest(o: JSONObject): SkillManifest {
        val apiObj = o.optJSONObject("apiSpec")
        val apiSpec = apiObj?.let { api ->
            val hObj = api.optJSONObject("headers")
            val headers = buildMap {
                hObj?.keys()?.forEach { k -> put(k, hObj.optString(k)) }
            }
            SkillApiSpec(
                method = api.optString("method", "GET"),
                url = api.optString("url", ""),
                headers = headers,
                bodyTemplate = api.optString("bodyTemplate", ""),
                allowedDomains = toStringList(api.optJSONArray("allowedDomains")),
                timeoutMs = api.optLong("timeoutMs", 15_000L)
            )
        }
        return SkillManifest(
            id = o.optString("id"),
            name = o.optString("name"),
            description = o.optString("description"),
            version = o.optString("version", "1.0.0"),
            author = o.optString("author", "Unknown"),
            repositoryUrl = o.optString("repositoryUrl", ""),
            entryPoint = o.optString("entryPoint", "SKILL.md"),
            runtimeType = runCatching { SkillRuntimeType.valueOf(o.optString("runtimeType")) }
                .getOrDefault(SkillRuntimeType.INSTRUCTION),
            dependencies = toStringList(o.optJSONArray("dependencies")),
            requiredPermissions = toStringList(o.optJSONArray("requiredPermissions")),
            supportedAndroidMinSdk = o.optInt("supportedAndroidMinSdk", 24),
            supportedAndroidMaxSdk = o.optInt("supportedAndroidMaxSdk", 99),
            minRuntimeRequirements = toStringList(o.optJSONArray("minRuntimeRequirements")),
            integritySha256 = o.optString("integritySha256", ""),
            tags = toStringList(o.optJSONArray("tags")),
            apiSpec = apiSpec,
            nativeToolName = o.optString("nativeToolName", "")
        )
    }

    private fun encodeSecurityReport(s: SecurityReport): JSONObject = JSONObject().apply {
        put("skillId", s.skillId)
        put("trustState", s.trustState.name)
        put("packageSha256", s.packageSha256)
        put("fileCount", s.fileCount)
        put("totalBytes", s.totalBytes)
        put("zipSlipSafe", s.zipSlipSafe)
        put("manifestValid", s.manifestValid)
        put("integrityMatched", s.integrityMatched ?: JSONObject.NULL)
        put("verifiedGuarantees", JSONArray(s.verifiedGuarantees))
        put("heuristicDisclaimers", JSONArray(s.heuristicDisclaimers))
        put("scannedAtMs", s.scannedAtMs)
        put("findings", JSONArray().apply {
            s.findings.forEach { f ->
                put(JSONObject().apply {
                    put("id", f.id)
                    put("severity", f.severity.name)
                    put("category", f.category)
                    put("title", f.title)
                    put("detail", f.detail)
                    put("filePath", f.filePath)
                })
            }
        })
    }

    private fun decodeSecurityReport(o: JSONObject?, skillId: String): SecurityReport {
        if (o == null) {
            return SecurityReport(
                skillId = skillId,
                trustState = SkillTrustState.UNVERIFIED,
                packageSha256 = "",
                fileCount = 0,
                totalBytes = 0L,
                zipSlipSafe = true,
                manifestValid = true,
                integrityMatched = null,
                verifiedGuarantees = emptyList(),
                heuristicDisclaimers = emptyList(),
                findings = emptyList()
            )
        }
        val fArr = o.optJSONArray("findings") ?: JSONArray()
        val findings = buildList {
            for (i in 0 until fArr.length()) {
                val f = fArr.getJSONObject(i)
                add(
                    SecurityFinding(
                        id = f.optString("id"),
                        severity = runCatching { SecuritySeverity.valueOf(f.optString("severity")) }
                            .getOrDefault(SecuritySeverity.INFO),
                        category = f.optString("category"),
                        title = f.optString("title"),
                        detail = f.optString("detail"),
                        filePath = f.optString("filePath", "")
                    )
                )
            }
        }
        val intMatched = if (o.isNull("integrityMatched")) null else o.optBoolean("integrityMatched")
        return SecurityReport(
            skillId = o.optString("skillId", skillId),
            trustState = runCatching { SkillTrustState.valueOf(o.optString("trustState")) }
                .getOrDefault(SkillTrustState.UNVERIFIED),
            packageSha256 = o.optString("packageSha256"),
            fileCount = o.optInt("fileCount"),
            totalBytes = o.optLong("totalBytes"),
            zipSlipSafe = o.optBoolean("zipSlipSafe", true),
            manifestValid = o.optBoolean("manifestValid", true),
            integrityMatched = intMatched,
            verifiedGuarantees = toStringList(o.optJSONArray("verifiedGuarantees")),
            heuristicDisclaimers = toStringList(o.optJSONArray("heuristicDisclaimers")),
            findings = findings,
            scannedAtMs = o.optLong("scannedAtMs", System.currentTimeMillis())
        )
    }

    private fun encodeCompatibility(c: CompatibilityReport): JSONObject = JSONObject().apply {
        put("compatible", c.compatible)
        put("currentAndroidSdk", c.currentAndroidSdk)
        put("issues", JSONArray(c.issues))
        put("recommendations", JSONArray(c.recommendations))
        put("dependencyStatuses", JSONArray().apply {
            c.dependencyStatuses.forEach { d ->
                put(JSONObject().apply {
                    put("name", d.name)
                    put("available", d.available)
                    put("detail", d.detail)
                    put("installHint", d.installHint)
                })
            }
        })
    }

    private fun decodeCompatibility(o: JSONObject?): CompatibilityReport {
        if (o == null) return CompatibilityReport(compatible = true)
        val dArr = o.optJSONArray("dependencyStatuses") ?: JSONArray()
        val deps = buildList {
            for (i in 0 until dArr.length()) {
                val d = dArr.getJSONObject(i)
                add(
                    DependencyStatus(
                        name = d.optString("name"),
                        available = d.optBoolean("available"),
                        detail = d.optString("detail"),
                        installHint = d.optString("installHint", "")
                    )
                )
            }
        }
        return CompatibilityReport(
            compatible = o.optBoolean("compatible", true),
            currentAndroidSdk = o.optInt("currentAndroidSdk", android.os.Build.VERSION.SDK_INT),
            issues = toStringList(o.optJSONArray("issues")),
            dependencyStatuses = deps,
            recommendations = toStringList(o.optJSONArray("recommendations"))
        )
    }

    private fun toStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "")
                if (s.isNotBlank()) add(s)
            }
        }
    }
}
