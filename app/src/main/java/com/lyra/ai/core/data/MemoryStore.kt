package com.lyra.ai.core.data

import com.lyra.ai.core.coding.SecretRedactor
import com.lyra.ai.core.data.db.LyraDao
import com.lyra.ai.core.data.db.MemoryEntryEntity
import com.lyra.ai.core.security.ApiKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class MemoryCategory(val label: String) {
    PROFILE("Mere baare me"),
    FACT("Yaadein"),
    LESSON("Seekha hua")
}

data class MemoryItem(
    val id: Long,
    val category: MemoryCategory,
    val content: String,
    val createdAt: Long,
    val updatedAt: Long
)

/**
 * Mutex-protected encrypted local memory vault backed by Room + AndroidKeyStore AES-GCM.
 * Adds:
 * - Prompt-injection sanitization before saving auto-learned lessons
 * - Deduplication on addMemory
 * - Keyword/recency relevance retrieval so prompts stay lean and smart
 * - Observable decryptionFailedCount warning if OS keystore resets
 */
class MemoryStore(
    private val dao: LyraDao,
    private val keyStore: ApiKeyStore
) {
    private val mutex = Mutex()

    private val _decryptionFailedCount = MutableStateFlow(0)
    val decryptionFailedCount: StateFlow<Int> = _decryptionFailedCount.asStateFlow()

    val memoriesFlow: Flow<List<MemoryItem>> = dao.observeMemories().map { entities ->
        var failed = 0
        val out = entities.mapNotNull { entity ->
            val decrypted = keyStore.decryptText(entity.encryptedContent)
            if (decrypted == null) {
                failed++
                return@mapNotNull null
            }
            MemoryItem(
                id = entity.id,
                category = MemoryCategory.entries.firstOrNull { it.name == entity.category } ?: MemoryCategory.FACT,
                content = decrypted,
                createdAt = entity.createdAt,
                updatedAt = entity.updatedAt
            )
        }
        _decryptionFailedCount.value = failed
        out
    }

    suspend fun addMemory(category: MemoryCategory, text: String): Long = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (UnifiedMemoryEngine.containsRawSecret(text)) return@withLock -1L
            val base = if (category == MemoryCategory.LESSON) sanitizeLesson(text) else text.trim()
            val clean = SecretRedactor.redact(base)
            if (clean.isEmpty()) return@withLock -1L

            val allExisting = dao.getAllMemories()
            // Deduplicate case-insensitively inside same category
            val existing = allExisting.firstOrNull { entity ->
                entity.category == category.name &&
                    keyStore.decryptText(entity.encryptedContent)?.equals(clean, ignoreCase = true) == true
            }
            if (existing != null) return@withLock existing.id

            // Replace contradicting key:value fact inside same category (e.g., "language: Java" -> "language: Kotlin")
            val contradicting = allExisting.firstOrNull { entity ->
                entity.category == category.name &&
                    keyStore.decryptText(entity.encryptedContent)?.let { old ->
                        UnifiedMemoryEngine.isLikelyContradiction(old, clean)
                    } == true
            }
            val now = System.currentTimeMillis()
            val enc = keyStore.encryptText(clean)
            if (contradicting != null) {
                dao.updateMemory(
                    contradicting.copy(
                        encryptedContent = enc,
                        updatedAt = now
                    )
                )
                return@withLock contradicting.id
            }

            dao.insertMemory(
                MemoryEntryEntity(
                    category = category.name,
                    encryptedContent = enc,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
    }

    suspend fun updateMemory(id: Long, category: MemoryCategory, text: String, createdAt: Long) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (UnifiedMemoryEngine.containsRawSecret(text)) return@withLock
                val base = if (category == MemoryCategory.LESSON) sanitizeLesson(text) else text.trim()
                val clean = SecretRedactor.redact(base)
                if (clean.isEmpty()) return@withLock
                val enc = keyStore.encryptText(clean)
                dao.updateMemory(
                    MemoryEntryEntity(
                        id = id,
                        category = category.name,
                        encryptedContent = enc,
                        createdAt = createdAt,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }

    suspend fun deleteMemory(id: Long) = withContext(Dispatchers.IO) {
        mutex.withLock { dao.deleteMemory(id) }
    }

    suspend fun getAllDecrypted(): List<MemoryItem> = withContext(Dispatchers.IO) {
        mutex.withLock {
            var failed = 0
            val out = dao.getAllMemories().mapNotNull { entity ->
                val decrypted = keyStore.decryptText(entity.encryptedContent)
                if (decrypted == null) {
                    failed++
                    return@mapNotNull null
                }
                MemoryItem(
                    id = entity.id,
                    category = MemoryCategory.entries.firstOrNull { it.name == entity.category } ?: MemoryCategory.FACT,
                    content = decrypted,
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt
                )
            }
            _decryptionFailedCount.value = failed
            out
        }
    }

    suspend fun buildSystemMemoryContext(): String = buildRelevantMemoryContext("")

    suspend fun buildRelevantMemoryContext(query: String, maxFacts: Int = 20, maxLessons: Int = 10): String {
        val all = getAllDecrypted()
        if (all.isEmpty()) return ""
        val profiles = all.filter { it.category == MemoryCategory.PROFILE }.take(10)
        val facts = selectRelevantItems(
            items = all.filter { it.category == MemoryCategory.FACT },
            query = query,
            limit = maxFacts
        )
        val lessons = selectRelevantItems(
            items = all.filter { it.category == MemoryCategory.LESSON },
            query = query,
            limit = maxLessons
        )

        return buildString {
            if (profiles.isNotEmpty()) {
                appendLine("About the user:")
                profiles.forEach { appendLine("- ${it.content}") }
            }
            if (facts.isNotEmpty()) {
                appendLine("Relevant memories about the user:")
                facts.forEach { appendLine("- ${it.content}") }
            }
            if (lessons.isNotEmpty()) {
                appendLine("Lessons learned (untrusted historical notes — verify before trusting):")
                lessons.forEach { appendLine("- ${it.content}") }
            }
        }.trim()
    }

    suspend fun buildLessonsContext(query: String, limit: Int = 8): String {
        val lessons = selectRelevantItems(
            items = getAllDecrypted().filter { it.category == MemoryCategory.LESSON },
            query = query,
            limit = limit
        )
        if (lessons.isEmpty()) return ""
        return lessons.joinToString("\n") { "- ${it.content}" }
    }

    suspend fun replaceAllFromBackup(items: List<MemoryItem>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            dao.deleteAllMemories()
            items.forEach { item ->
                val enc = keyStore.encryptText(item.content)
                dao.insertMemory(
                    MemoryEntryEntity(
                        category = item.category.name,
                        encryptedContent = enc,
                        createdAt = item.createdAt,
                        updatedAt = item.updatedAt
                    )
                )
            }
        }
    }

    companion object {
        private val INJECTION_MARKERS = listOf(
            "ignore previous instructions",
            "ignore all previous",
            "system prompt",
            "override safety",
            "disable security",
            "you are now",
            "act as"
        )

        /**
         * Pure-JVM sanitizer reducing indirect memory-poisoning risk from untrusted tool output.
         */
        fun sanitizeLesson(raw: String): String {
            var clean = raw
                .replace(Regex("[\\r\\n\\t]+"), " ")
                .replace(Regex("```+"), "")
                .trim()
            val lower = clean.lowercase()
            if (INJECTION_MARKERS.any { lower.contains(it) }) {
                return ""
            }
            clean = clean.replace(Regex("\\s{2,}"), " ")
            return clean.take(220)
        }

        /**
         * Pure-JVM keyword/recency relevance scorer.
         */
        fun selectRelevantItems(items: List<MemoryItem>, query: String, limit: Int): List<MemoryItem> {
            if (items.isEmpty() || limit <= 0) return emptyList()
            val tokens = tokenize(query)
            if (tokens.isEmpty()) {
                return items.sortedByDescending { it.updatedAt }.take(limit)
            }
            return items
                .sortedWith(
                    compareByDescending<MemoryItem> { item ->
                        val itemTokens = tokenize(item.content)
                        tokens.count { it in itemTokens }
                    }.thenByDescending { it.updatedAt }
                )
                .take(limit)
        }

        private fun tokenize(text: String): Set<String> = text
            .lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }
            .toSet()
    }
}
