package com.lyra.ai.core.data

import com.lyra.ai.core.data.db.JournalEntryEntity
import com.lyra.ai.core.data.db.LyraDao
import com.lyra.ai.core.security.ApiKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class JournalItem(
    val id: Long,
    val dateKey: String,
    val content: String,
    val source: String,
    val timestamp: Long
)

class JournalStore(
    private val dao: LyraDao,
    private val keyStore: ApiKeyStore
) {
    val entriesFlow: Flow<List<JournalItem>> = dao.observeJournalEntries().map { list ->
        list.mapNotNull { it.toDomain() }
    }

    suspend fun addEntry(
        text: String,
        source: String = "TEXT",
        dateKey: String = todayKey()
    ): Long = withContext(Dispatchers.IO) {
        val clean = text.trim()
        if (clean.isEmpty()) return@withContext -1L
        val enc = keyStore.encryptText(clean)
        dao.insertJournalEntry(
            JournalEntryEntity(
                dateKey = dateKey,
                encryptedContent = enc,
                source = source,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun readByDate(dateKey: String): List<JournalItem> = withContext(Dispatchers.IO) {
        val target = dateKey.trim().ifBlank { todayKey() }
        dao.getJournalByDate(target).mapNotNull { it.toDomain() }
    }

    suspend fun deleteEntry(id: Long) = withContext(Dispatchers.IO) {
        dao.deleteJournalEntry(id)
    }

    suspend fun getAllDecrypted(): List<JournalItem> = withContext(Dispatchers.IO) {
        dao.getAllJournalEntries().mapNotNull { it.toDomain() }
    }

    suspend fun replaceAllFromBackup(items: List<JournalItem>) = withContext(Dispatchers.IO) {
        dao.deleteAllJournalEntries()
        items.forEach { item ->
            dao.insertJournalEntry(
                JournalEntryEntity(
                    dateKey = item.dateKey,
                    encryptedContent = keyStore.encryptText(item.content),
                    source = item.source,
                    timestamp = item.timestamp
                )
            )
        }
    }

    private fun JournalEntryEntity.toDomain(): JournalItem? {
        val text = keyStore.decryptText(encryptedContent) ?: return null
        return JournalItem(id = id, dateKey = dateKey, content = text, source = source, timestamp = timestamp)
    }

    companion object {
        fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }
}
