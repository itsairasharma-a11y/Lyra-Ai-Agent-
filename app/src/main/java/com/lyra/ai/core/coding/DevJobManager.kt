package com.lyra.ai.core.coding

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

enum class DevJobStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    DONE,
    FAILED,
    CANCELLED,
    INTERRUPTED_RECOVERABLE
}

data class DevJobRecord(
    val id: String,
    val title: String,
    val project: String,
    val mode: String = DevMode.BUILD.name,
    val agent: String = "CodingAgent",
    val status: String = DevJobStatus.QUEUED.name,
    val priority: Int = 5,
    val dependsOn: List<String> = emptyList(),
    val completedUnits: Int = 0,
    val totalUnits: Int = 0,
    val currentStep: String = "",
    val currentCommand: String = "",
    val outputTail: String = "",
    val generatedFiles: List<String> = emptyList(),
    val apkPath: String? = null,
    val lastDiagnostic: String? = null,
    val error: String? = null,
    val restartable: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    /**
     * Real progress percentage computed strictly from measurable completed/total units.
     * Never invents fake progress. Returns null when total units are not yet known.
     */
    fun progressPercent(): Int? = when {
        status == DevJobStatus.DONE.name -> 100
        totalUnits > 0 -> ((completedUnits.coerceIn(0, totalUnits) * 100f) / totalUnits).toInt()
        else -> null
    }
}

/**
 * Persistent Background Job Manager backed by an atomic UTF-8 TSV/Base64 file.
 * Zero extra dependencies, works identically on Android runtime and pure JVM tests,
 * and survives process kills without risking destructive Room schema migrations.
 *
 * On startup, any job previously left in RUNNING/PAUSED is marked
 * [DevJobStatus.INTERRUPTED_RECOVERABLE] so recovery state stays completely honest.
 */
class DevJobManager(
    private val storageFile: File? = null
) {
    private val lock = Any()

    private val _jobs = MutableStateFlow<List<DevJobRecord>>(emptyList())
    val jobs: StateFlow<List<DevJobRecord>> = _jobs.asStateFlow()

    init {
        loadFromDiskAndRecover()
    }

    fun createJob(
        title: String,
        project: String,
        mode: DevMode,
        agent: String = "CodingAgent",
        priority: Int = 5,
        dependsOn: List<String> = emptyList(),
        totalUnits: Int = 0,
        restartable: Boolean = true
    ): DevJobRecord {
        val now = System.currentTimeMillis()
        val record = DevJobRecord(
            id = "job_${UUID.randomUUID().toString().take(8)}",
            title = SecretRedactor.redact(title).take(120),
            project = project.ifBlank { "default" },
            mode = mode.name,
            agent = agent,
            status = DevJobStatus.QUEUED.name,
            priority = priority,
            dependsOn = dependsOn,
            totalUnits = totalUnits.coerceAtLeast(0),
            restartable = restartable,
            createdAtMs = now,
            updatedAtMs = now
        )
        mutate { list -> listOf(record) + list.take(MAX_HISTORY - 1) }
        return record
    }

    fun updateJob(id: String, transform: (DevJobRecord) -> DevJobRecord) {
        mutate { list ->
            list.map { item ->
                if (item.id == id) {
                    val updated = transform(item)
                    updated.copy(
                        currentCommand = SecretRedactor.redact(updated.currentCommand),
                        outputTail = SecretRedactor.redact(updated.outputTail).takeLast(MAX_LOG_CHARS),
                        error = updated.error?.let { SecretRedactor.redact(it) },
                        lastDiagnostic = updated.lastDiagnostic?.let { SecretRedactor.redact(it) },
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else {
                    item
                }
            }
        }
    }

    fun appendLog(id: String, line: String) {
        val safe = SecretRedactor.redact(line)
        updateJob(id) { item ->
            val combined = if (item.outputTail.isEmpty()) safe else "${item.outputTail}\n$safe"
            item.copy(outputTail = combined.takeLast(MAX_LOG_CHARS))
        }
    }

    fun recordGeneratedFile(id: String, path: String) {
        val clean = path.trim()
        if (clean.isEmpty()) return
        updateJob(id) { item ->
            if (clean in item.generatedFiles) item
            else item.copy(generatedFiles = (item.generatedFiles + clean).takeLast(120))
        }
    }

    fun setStatus(id: String, status: DevJobStatus, error: String? = null) {
        updateJob(id) { item ->
            item.copy(
                status = status.name,
                error = error ?: item.error.takeIf { status == DevJobStatus.FAILED }
            )
        }
    }

    fun canStart(jobId: String): Boolean {
        val snapshot = _jobs.value
        val job = snapshot.find { it.id == jobId } ?: return false
        if (job.dependsOn.isEmpty()) return true
        return job.dependsOn.all { depId ->
            snapshot.find { it.id == depId }?.status == DevJobStatus.DONE.name
        }
    }

    fun nextRunnableJob(): DevJobRecord? =
        _jobs.value
            .filter { it.status == DevJobStatus.QUEUED.name && canStart(it.id) }
            .sortedWith(compareBy<DevJobRecord> { it.priority }.thenBy { it.createdAtMs })
            .firstOrNull()

    fun activeOrLatestJob(): DevJobRecord? {
        val list = _jobs.value
        return list.firstOrNull {
            it.status == DevJobStatus.RUNNING.name || it.status == DevJobStatus.PAUSED.name
        } ?: list.firstOrNull {
            it.status == DevJobStatus.INTERRUPTED_RECOVERABLE.name
        } ?: list.firstOrNull()
    }

    fun deleteJob(id: String) {
        mutate { list -> list.filterNot { it.id == id } }
    }

    private fun mutate(block: (List<DevJobRecord>) -> List<DevJobRecord>) {
        synchronized(lock) {
            val next = block(_jobs.value)
            _jobs.value = next
            saveToDisk(next)
        }
    }

    private fun loadFromDiskAndRecover() {
        val file = storageFile ?: return
        if (!file.exists()) return
        runCatching {
            val decoded = file.readLines(Charsets.UTF_8).mapNotNull(::decodeLine)
            val recovered = decoded.map { job ->
                if (job.status == DevJobStatus.RUNNING.name || job.status == DevJobStatus.PAUSED.name) {
                    job.copy(
                        status = DevJobStatus.INTERRUPTED_RECOVERABLE.name,
                        error = job.error ?: "Interrupted when app process stopped or restarted.",
                        updatedAtMs = System.currentTimeMillis()
                    )
                } else {
                    job
                }
            }
            _jobs.value = recovered
            if (recovered != decoded) saveToDisk(recovered)
        }
    }

    private fun saveToDisk(list: List<DevJobRecord>) {
        val file = storageFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(list.joinToString("\n", transform = ::encodeLine), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }

    companion object {
        const val MAX_HISTORY = 40
        const val MAX_LOG_CHARS = 6000
        private fun b64e(s: String): String = buildString(s.length) {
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

        private fun b64d(s: String): String = buildString(s.length) {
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

        private fun encodeLine(r: DevJobRecord): String = listOf(
            b64e(r.id),
            b64e(r.title),
            b64e(r.project),
            b64e(r.mode),
            b64e(r.agent),
            b64e(r.status),
            r.priority.toString(),
            b64e(r.dependsOn.joinToString(",")),
            r.completedUnits.toString(),
            r.totalUnits.toString(),
            b64e(r.currentStep),
            b64e(r.currentCommand),
            b64e(r.outputTail),
            b64e(r.generatedFiles.joinToString("\n")),
            b64e(r.apkPath.orEmpty()),
            b64e(r.lastDiagnostic.orEmpty()),
            b64e(r.error.orEmpty()),
            r.restartable.toString(),
            r.createdAtMs.toString(),
            r.updatedAtMs.toString()
        ).joinToString("\t")

        private fun decodeLine(line: String): DevJobRecord? {
            if (line.isBlank()) return null
            val p = line.split('\t')
            if (p.size < 20) return null
            return runCatching {
                DevJobRecord(
                    id = b64d(p[0]),
                    title = b64d(p[1]),
                    project = b64d(p[2]),
                    mode = b64d(p[3]),
                    agent = b64d(p[4]),
                    status = b64d(p[5]),
                    priority = p[6].toInt(),
                    dependsOn = b64d(p[7]).split(',').filter { it.isNotBlank() },
                    completedUnits = p[8].toInt(),
                    totalUnits = p[9].toInt(),
                    currentStep = b64d(p[10]),
                    currentCommand = b64d(p[11]),
                    outputTail = b64d(p[12]),
                    generatedFiles = b64d(p[13]).lines().filter { it.isNotBlank() },
                    apkPath = b64d(p[14]).ifEmpty { null },
                    lastDiagnostic = b64d(p[15]).ifEmpty { null },
                    error = b64d(p[16]).ifEmpty { null },
                    restartable = p[17].toBoolean(),
                    createdAtMs = p[18].toLong(),
                    updatedAtMs = p[19].toLong()
                )
            }.getOrNull()
        }
    }
}
