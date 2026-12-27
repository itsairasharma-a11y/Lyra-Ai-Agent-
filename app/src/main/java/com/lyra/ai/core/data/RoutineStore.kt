package com.lyra.ai.core.data

import com.lyra.ai.core.data.db.LyraDao
import com.lyra.ai.core.data.db.SavedRoutineEntity
import com.lyra.ai.core.security.ApiKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray

data class SavedRoutineItem(
    val id: Long,
    val title: String,
    val steps: List<String>,
    val stepCount: Int,
    val createdAt: Long,
    val lastRunAt: Long
)

class RoutineStore(
    private val dao: LyraDao,
    private val keyStore: ApiKeyStore
) {
    val routinesFlow: Flow<List<SavedRoutineItem>> = dao.observeRoutines().map { list ->
        list.mapNotNull { entity -> entity.toDomain() }
    }

    suspend fun saveRoutine(title: String, steps: List<String>): Long = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        val cleanSteps = steps.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanTitle.isEmpty() || cleanSteps.isEmpty()) return@withContext -1L
        val json = JSONArray().apply { cleanSteps.forEach { put(it) } }.toString()
        val encrypted = keyStore.encryptText(json)
        dao.insertRoutine(
            SavedRoutineEntity(
                title = cleanTitle,
                encryptedStepsJson = encrypted,
                stepCount = cleanSteps.size,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun markRun(id: Long) = withContext(Dispatchers.IO) {
        dao.markRoutineRun(id, System.currentTimeMillis())
    }

    suspend fun deleteRoutine(id: Long) = withContext(Dispatchers.IO) {
        dao.deleteRoutine(id)
    }

    suspend fun getAllDecrypted(): List<SavedRoutineItem> = withContext(Dispatchers.IO) {
        dao.getAllRoutines().mapNotNull { it.toDomain() }
    }

    suspend fun replaceAllFromBackup(items: List<SavedRoutineItem>) = withContext(Dispatchers.IO) {
        dao.deleteAllRoutines()
        items.forEach { item ->
            val json = JSONArray().apply { item.steps.forEach { put(it) } }.toString()
            dao.insertRoutine(
                SavedRoutineEntity(
                    title = item.title,
                    encryptedStepsJson = keyStore.encryptText(json),
                    stepCount = item.steps.size,
                    createdAt = item.createdAt,
                    lastRunAt = item.lastRunAt
                )
            )
        }
    }

    private fun SavedRoutineEntity.toDomain(): SavedRoutineItem? {
        val raw = keyStore.decryptText(encryptedStepsJson) ?: return null
        val steps = runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i, "").trim()
                    if (s.isNotEmpty()) add(s)
                }
            }
        }.getOrDefault(emptyList())
        return SavedRoutineItem(
            id = id,
            title = title,
            steps = steps,
            stepCount = steps.size.coerceAtLeast(stepCount),
            createdAt = createdAt,
            lastRunAt = lastRunAt
        )
    }
}
