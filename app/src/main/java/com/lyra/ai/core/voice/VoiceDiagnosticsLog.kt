package com.lyra.ai.core.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class VoiceLogLevel(val tag: String) {
    INFO("INFO"),
    WARN("WARN"),
    ERROR("ERR")
}

data class VoiceLogEntry(
    val timestampMs: Long,
    val level: VoiceLogLevel,
    val component: String,
    val message: String
) {
    fun formattedTime(): String {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        return fmt.format(Date(timestampMs))
    }
}

/**
 * Thread-safe, capped in-memory ring buffer for Voice Engine diagnostics.
 * Automatically redacts API keys, bearer tokens, and raw secret strings before storing.
 */
object VoiceDiagnosticsLog {

    const val MAX_ENTRIES = 200

    private val lock = Any()
    private val buffer = ArrayDeque<VoiceLogEntry>(MAX_ENTRIES)
    private val _entries = MutableStateFlow<List<VoiceLogEntry>>(emptyList())
    val entries: StateFlow<List<VoiceLogEntry>> = _entries.asStateFlow()

    private val secretPatterns = listOf(
        Regex("""AIza[0-9A-Za-z\-_]{20,}"""),
        Regex("""sk-[0-9A-Za-z\-_]{16,}"""),
        Regex("""(?i)(x-goog-api-key|authorization|bearer|api[_-]?key)\s*[:=]\s*[^\s,;]+""")
    )

    fun info(component: String, message: String) = append(VoiceLogLevel.INFO, component, message)
    fun warn(component: String, message: String) = append(VoiceLogLevel.WARN, component, message)
    fun error(component: String, message: String) = append(VoiceLogLevel.ERROR, component, message)

    fun append(level: VoiceLogLevel, component: String, message: String, timestampMs: Long = System.currentTimeMillis()) {
        val clean = sanitize(message).take(320)
        val entry = VoiceLogEntry(
            timestampMs = timestampMs,
            level = level,
            component = component.take(24),
            message = clean
        )
        synchronized(lock) {
            if (buffer.size >= MAX_ENTRIES) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            _entries.value = buffer.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    fun sanitize(raw: String): String {
        var result = raw.replace('\n', ' ').replace('\r', ' ').trim()
        secretPatterns.forEach { regex ->
            result = result.replace(regex, "[REDACTED]")
        }
        return result
    }
}
