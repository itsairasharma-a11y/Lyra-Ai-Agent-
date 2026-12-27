package com.lyra.ai.core.data

import com.lyra.ai.core.data.db.LyraDao
import com.lyra.ai.core.data.db.MemoryEntryEntity
import com.lyra.ai.core.security.ApiKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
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
 * Injects up to ~50 facts and ~20 lessons into the Gemini system prompt.
 */
class MemoryStore(
    private val dao: LyraDao,
    private val keyStore: ApiKeyStore
) {
    private val mutex = Mutex()

    val memoriesFlow: Flow<List<MemoryItem>> = dao.observeMemories().map { entities ->
        entities.mapNotNull { entity ->
            val decrypted = keyStore.decryptText(entity.encryptedContent) ?: return@mapNotNull null
            MemoryItem(
                id = entity.id,
                category = MemoryCategory.entries.firstOrNull { it.name == entity.category } ?: MemoryCategory.FACT,
                content = decrypted,
                createdAt = entity.createdAt,
                updatedAt = entity.updatedAt
            )
        }
    }

    suspend fun addMemory(category: MemoryCategory, text: String): Long = withContext(Dispatchers.IO) {
        mutex.withLock {
            val clean = text.trim()
            if (clean.isEmpty()) return@withLock -1L
            val now = System.currentTimeMillis()
            val enc = keyStore.encryptText(clean)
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
                val clean = text.trim()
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
            dao.getAllMemories().mapNotNull { entity ->
                val decrypted = keyStore.decryptText(entity.encryptedContent) ?: return@mapNotNull null
                MemoryItem(
                    id = entity.id,
                    category = MemoryCategory.entries.firstOrNull { it.name == entity.category } ?: MemoryCategory.FACT,
                    content = decrypted,
                    createdAt = entity.createdAt,
                    updatedAt = entity.updatedAt
                )
            }
        }
    }

    suspend fun buildSystemMemoryContext(): String {
        val all = getAllDecrypted()
        if (all.isEmpty()) return ""
        val profiles = all.filter { it.category == MemoryCategory.PROFILE }.take(10)
        val facts = all.filter { it.category == MemoryCategory.FACT }.take(50)
        val lessons = all.filter { it.category == MemoryCategory.LESSON }.take(20)

        return buildString {
            if (profiles.isNotEmpty()) {
                appendLine("About the user:")
                profiles.forEach { appendLine("- ${it.content}") }
            }
            if (facts.isNotEmpty()) {
                appendLine("Saved memories about the user:")
                facts.forEach { appendLine("- ${it.content}") }
            }
            if (lessons.isNotEmpty()) {
                appendLine("Lessons learned:")
                lessons.forEach { appendLine("- ${it.content}") }
            }
        }.trim()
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
}
