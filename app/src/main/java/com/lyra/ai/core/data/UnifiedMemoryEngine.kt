package com.lyra.ai.core.data

import com.lyra.ai.core.coding.DevJobManager
import com.lyra.ai.core.coding.DevJobRecord
import com.lyra.ai.core.coding.SecretRedactor
import com.lyra.ai.core.data.db.LyraDao
import com.lyra.ai.core.data.db.TermuxLogEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class MemoryLayer(val label: String) {
    SHORT_TERM("Short-Term"),
    SESSION("Sessions"),
    LONG_TERM("Long-Term"),
    PROJECT("Projects"),
    EXECUTION("Execution")
}

data class ShortTermSnapshot(
    val activeSessionId: Long = -1L,
    val activeProject: String = "",
    val currentGoal: String = "",
    val activeTaskStatus: String = "",
    val pendingOperations: List<String> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class ProjectMemoryEntry(
    val id: String,
    val project: String,
    val kind: String = "note", // architecture | dependency | bug | milestone | version | note
    val content: String,
    val importance: Int = 3, // 1..5
    val expiresAtMs: Long? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class MemoryUsageStats(
    val shortTermActive: Boolean,
    val sessionCount: Int,
    val longTermCount: Int,
    val projectEntryCount: Int,
    val projectCount: Int,
    val executionLogCount: Int,
    val devJobCount: Int
)

/**
 * Unified 5-Layer Memory Engine layered cleanly on top of LYRA's existing Room DB,
 * MemoryStore (AES-GCM), ChatRepository, Termux logs, and DevJobManager.
 *
 * ZERO duplicate execution engines: Execution Memory is strictly read-only.
 * ZERO credential leaks: SecretRedactor runs on every write and export.
 * ZERO schema breakages: Project Memory uses an atomic UTF-8 TSV/escaped file.
 */
class UnifiedMemoryEngine(
    private val dao: LyraDao,
    private val memoryStore: MemoryStore,
    private val chatRepo: ChatRepository,
    private val devJobManager: DevJobManager? = null,
    private val projectStorageFile: File? = null
) {
    private val lock = Any()

    private val _shortTerm = MutableStateFlow(ShortTermSnapshot())
    val shortTerm: StateFlow<ShortTermSnapshot> = _shortTerm.asStateFlow()

    private val _projectEntries = MutableStateFlow<List<ProjectMemoryEntry>>(emptyList())
    val projectEntries: StateFlow<List<ProjectMemoryEntry>> = _projectEntries.asStateFlow()

    val executionLogsFlow: Flow<List<TermuxLogEntity>> = dao.observeTermuxLogs()

    init {
        loadProjectEntries()
        pruneExpiredProjectEntries()
    }

    fun updateShortTerm(
        activeSessionId: Long = _shortTerm.value.activeSessionId,
        activeProject: String = _shortTerm.value.activeProject,
        currentGoal: String = _shortTerm.value.currentGoal,
        activeTaskStatus: String = _shortTerm.value.activeTaskStatus,
        pendingOperations: List<String> = _shortTerm.value.pendingOperations
    ) {
        _shortTerm.value = ShortTermSnapshot(
            activeSessionId = activeSessionId,
            activeProject = activeProject,
            currentGoal = SecretRedactor.redact(currentGoal).take(200),
            activeTaskStatus = SecretRedactor.redact(activeTaskStatus).take(160),
            pendingOperations = pendingOperations.map { SecretRedactor.redact(it).take(120) }.take(10),
            updatedAtMs = System.currentTimeMillis()
        )
    }

    fun addProjectMemory(
        project: String,
        content: String,
        kind: String = "note",
        importance: Int = 3,
        ttlMs: Long? = null
    ): ProjectMemoryEntry? {
        val cleanProject = project.trim().lowercase().replace(Regex("[^a-z0-9._-]+"), "-").trim('-')
        val safeContent = SecretRedactor.redact(MemoryStore.sanitizeLesson(content))
        if (cleanProject.isEmpty() || safeContent.isEmpty() || containsRawSecret(content)) return null

        val now = System.currentTimeMillis()
        val expires = ttlMs?.takeIf { it > 0L }?.let { now + it }
        val entry = ProjectMemoryEntry(
            id = "pm_${UUID.randomUUID().toString().take(8)}",
            project = cleanProject,
            kind = kind.ifBlank { "note" },
            content = safeContent,
            importance = importance.coerceIn(1, 5),
            expiresAtMs = expires,
            createdAtMs = now,
            updatedAtMs = now
        )

        synchronized(lock) {
            pruneExpiredLocked(now)
            val current = _projectEntries.value
            // Deduplicate case-insensitively inside the same project & kind
            val existing = current.firstOrNull {
                it.project == cleanProject &&
                    it.kind.equals(entry.kind, ignoreCase = true) &&
                    it.content.equals(safeContent, ignoreCase = true)
            }
            if (existing != null) return existing
            // Contradiction replacement for singleton-style keys (e.g. "version: ...")
            val filtered = current.filterNot { prev ->
                prev.project == cleanProject &&
                    prev.kind.equals(entry.kind, ignoreCase = true) &&
                    isLikelyContradiction(prev.content, safeContent)
            }
            val next = (listOf(entry) + filtered).take(MAX_PROJECT_ENTRIES)
            _projectEntries.value = next
            saveProjectEntriesLocked(next)
        }
        return entry
    }

    fun deleteProjectMemory(id: String) {
        synchronized(lock) {
            val next = _projectEntries.value.filterNot { it.id == id }
            _projectEntries.value = next
            saveProjectEntriesLocked(next)
        }
    }

    fun clearProject(project: String) {
        val target = project.trim().lowercase()
        synchronized(lock) {
            val next = _projectEntries.value.filterNot { it.project == target }
            _projectEntries.value = next
            saveProjectEntriesLocked(next)
        }
    }

    fun getProjectMemories(project: String): List<ProjectMemoryEntry> {
        val target = project.trim().lowercase()
        if (target.isEmpty()) return emptyList()
        val now = System.currentTimeMillis()
        return _projectEntries.value
            .filter { it.project == target && (it.expiresAtMs == null || it.expiresAtMs > now) }
            .sortedWith(compareByDescending<ProjectMemoryEntry> { it.importance }.thenByDescending { it.updatedAtMs })
    }

    fun pruneExpiredProjectEntries() {
        synchronized(lock) {
            if (pruneExpiredLocked(System.currentTimeMillis())) {
                saveProjectEntriesLocked(_projectEntries.value)
            }
        }
    }

    /**
     * Builds compact, relevance-ranked, project-isolated context combining ALL 5 layers
     * for BOTH Gemini Text Chat AND Gemini Live Voice so switching modes never loses context.
     */
    suspend fun buildUnifiedContext(
        query: String,
        activeProject: String = _shortTerm.value.activeProject,
        activeSessionId: Long = _shortTerm.value.activeSessionId
    ): String = withContext(Dispatchers.IO) {
        val st = _shortTerm.value
        val longTerm = memoryStore.buildRelevantMemoryContext(query, maxFacts = 14, maxLessons = 8)
        val projectItems = if (activeProject.isNotBlank()) getProjectMemories(activeProject).take(10) else emptyList()
        val recentJobs = devJobManager?.jobs?.value.orEmpty()
            .filter { activeProject.isBlank() || it.project.equals(activeProject, ignoreCase = true) }
            .take(3)
        val sessionTail = if (activeSessionId > 0L) chatRepo.buildRecentTranscriptContext(activeSessionId, limit = 6) else ""

        buildString {
            if (st.currentGoal.isNotBlank() || st.activeTaskStatus.isNotBlank()) {
                appendLine("=== SHORT-TERM CONTEXT ===")
                if (st.activeProject.isNotBlank()) appendLine("Project: ${st.activeProject}")
                if (st.currentGoal.isNotBlank()) appendLine("Goal: ${st.currentGoal}")
                if (st.activeTaskStatus.isNotBlank()) appendLine("Status: ${st.activeTaskStatus}")
                if (st.pendingOperations.isNotEmpty()) appendLine("Pending: ${st.pendingOperations.joinToString("; ")}")
            }
            if (longTerm.isNotBlank()) {
                appendLine()
                appendLine("=== LONG-TERM MEMORY ===")
                appendLine(longTerm)
            }
            if (projectItems.isNotEmpty()) {
                appendLine()
                appendLine("=== PROJECT MEMORY ($activeProject — isolated) ===")
                projectItems.forEach { appendLine("- [${it.kind}] ${it.content}") }
            }
            if (recentJobs.isNotEmpty()) {
                appendLine()
                appendLine("=== EXECUTION MEMORY (read-only) ===")
                recentJobs.forEach { j ->
                    val pct = j.progressPercent()?.let { " $it%" }.orEmpty()
                    appendLine("- ${j.id} [${j.status}$pct] ${j.project}: ${j.title}")
                    if (!j.apkPath.isNullOrBlank()) appendLine("  APK: ${j.apkPath}")
                    if (!j.error.isNullOrBlank()) appendLine("  ERR: ${SecretRedactor.redact(j.error).take(140)}")
                }
            }
            if (sessionTail.isNotBlank()) {
                appendLine()
                appendLine("=== RECENT CONVERSATION (TEXT + VOICE) ===")
                appendLine(sessionTail)
            }
        }.trim()
    }

    suspend fun searchProjectMemories(query: String): List<ProjectMemoryEntry> {
        val tokens = query.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 2 }
        val now = System.currentTimeMillis()
        val live = _projectEntries.value.filter { it.expiresAtMs == null || it.expiresAtMs > now }
        if (tokens.isEmpty()) return live
        return live.filter { entry ->
            val hay = "${entry.project} ${entry.kind} ${entry.content}".lowercase()
            tokens.all { it in hay }
        }
    }

    suspend fun computeUsageStats(termuxLogCount: Int): MemoryUsageStats = withContext(Dispatchers.IO) {
        val sessions = chatRepo.getAllSessionsCount()
        val longTerm = memoryStore.getAllDecrypted().size
        val pList = _projectEntries.value
        val jobCount = devJobManager?.jobs?.value?.size ?: 0
        val st = _shortTerm.value
        MemoryUsageStats(
            shortTermActive = st.currentGoal.isNotBlank() || st.activeProject.isNotBlank(),
            sessionCount = sessions,
            longTermCount = longTerm,
            projectEntryCount = pList.size,
            projectCount = pList.map { it.project }.distinct().size,
            executionLogCount = termuxLogCount,
            devJobCount = jobCount
        )
    }

    suspend fun exportFullBackupJson(): String = withContext(Dispatchers.IO) {
        val base = JSONObject(chatRepo.exportBackupJson())
        base.put("version", 3)
        val projectArr = JSONArray()
        _projectEntries.value.forEach { entry ->
            projectArr.put(
                JSONObject().apply {
                    put("id", entry.id)
                    put("project", entry.project)
                    put("kind", entry.kind)
                    put("content", SecretRedactor.redact(entry.content))
                    put("importance", entry.importance)
                    put("expiresAtMs", entry.expiresAtMs ?: JSONObject.NULL)
                    put("createdAtMs", entry.createdAtMs)
                    put("updatedAtMs", entry.updatedAtMs)
                }
            )
        }
        base.put("projectMemories", projectArr)
        base.toString(2)
    }

    suspend fun importFullBackupJson(jsonText: String): Triple<Int, Int, Int> = withContext(Dispatchers.IO) {
        val (msgCount, memCount) = chatRepo.importBackupJson(jsonText)
        val root = JSONObject(jsonText)
        val pArr = root.optJSONArray("projectMemories") ?: JSONArray()
        var importedProject = 0
        for (i in 0 until pArr.length()) {
            val obj = pArr.getJSONObject(i)
            val saved = addProjectMemory(
                project = obj.optString("project"),
                content = obj.optString("content"),
                kind = obj.optString("kind", "note"),
                importance = obj.optInt("importance", 3)
            )
            if (saved != null) importedProject++
        }
        Triple(msgCount, memCount, importedProject)
    }

    suspend fun clearExecutionLogs() = withContext(Dispatchers.IO) {
        dao.clearTermuxLogs()
    }

    private fun pruneExpiredLocked(now: Long): Boolean {
        val before = _projectEntries.value
        val after = before.filter { it.expiresAtMs == null || it.expiresAtMs > now }
        if (after.size != before.size) {
            _projectEntries.value = after
            return true
        }
        return false
    }

    private fun loadProjectEntries() {
        val file = projectStorageFile ?: return
        if (!file.exists()) return
        runCatching {
            _projectEntries.value = file.readLines(Charsets.UTF_8).mapNotNull(::decodeProjectLine)
        }
    }

    private fun saveProjectEntriesLocked(entries: List<ProjectMemoryEntry>) {
        val file = projectStorageFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(entries.joinToString("\n", transform = ::encodeProjectLine), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }

    companion object {
        const val MAX_PROJECT_ENTRIES = 300

        /**
         * Pure-JVM detector blocking raw credentials/API keys from entering ordinary memory.
         */
        fun containsRawSecret(raw: String): Boolean {
            val redacted = SecretRedactor.redact(raw)
            return redacted != raw
        }

        /**
         * Pure-JVM contradiction heuristic for "key: value" or "key = value" memory facts
         * (e.g. "preferred language: Kotlin" replacing "preferred language: Java").
         */
        fun isLikelyContradiction(oldFact: String, newFact: String): Boolean {
            val oldPair = splitKeyValue(oldFact) ?: return false
            val newPair = splitKeyValue(newFact) ?: return false
            return oldPair.first == newPair.first &&
                oldPair.first.length in 3..40 &&
                !oldPair.second.equals(newPair.second, ignoreCase = true)
        }

        private fun splitKeyValue(text: String): Pair<String, String>? {
            val idx = text.indexOf(':').takeIf { it > 0 } ?: text.indexOf('=').takeIf { it > 0 } ?: return null
            val key = text.substring(0, idx).trim().lowercase()
            val value = text.substring(idx + 1).trim()
            return if (key.isNotEmpty() && value.isNotEmpty()) key to value else null
        }

        private fun esc(s: String): String = buildString(s.length) {
            for (c in s) {
                when (c) {
                    '\\' -> append("\\\\")
                    '\t' -> append("\\t")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    else -> append(c)
                }
            }
        }

        private fun unesc(s: String): String = buildString(s.length) {
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    when (s[i + 1]) {
                        '\\' -> append('\\')
                        't' -> append('\t')
                        'n' -> append('\n')
                        'r' -> append('\r')
                        else -> append(s[i + 1])
                    }
                    i += 2
                } else {
                    append(c)
                    i++
                }
            }
        }

        private fun encodeProjectLine(e: ProjectMemoryEntry): String = listOf(
            esc(e.id),
            esc(e.project),
            esc(e.kind),
            esc(e.content),
            e.importance.toString(),
            (e.expiresAtMs ?: -1L).toString(),
            e.createdAtMs.toString(),
            e.updatedAtMs.toString()
        ).joinToString("\t")

        private fun decodeProjectLine(line: String): ProjectMemoryEntry? {
            if (line.isBlank()) return null
            val p = line.split('\t')
            if (p.size < 8) return null
            return runCatching {
                val exp = p[5].toLong()
                ProjectMemoryEntry(
                    id = unesc(p[0]),
                    project = unesc(p[1]),
                    kind = unesc(p[2]),
                    content = unesc(p[3]),
                    importance = p[4].toInt(),
                    expiresAtMs = exp.takeIf { it > 0L },
                    createdAtMs = p[6].toLong(),
                    updatedAtMs = p[7].toLong()
                )
            }.getOrNull()
        }
    }
}
