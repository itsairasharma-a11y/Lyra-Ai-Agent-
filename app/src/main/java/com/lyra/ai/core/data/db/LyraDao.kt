package com.lyra.ai.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LyraDao {
    // Chat sessions
    @Query("SELECT * FROM chat_sessions ORDER BY updatedAt DESC")
    fun observeSessions(): Flow<List<ChatSessionEntity>>

    @Query("SELECT * FROM chat_sessions ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getLatestSession(): ChatSessionEntity?

    @Query("SELECT * FROM chat_sessions ORDER BY updatedAt DESC")
    suspend fun getAllSessions(): List<ChatSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: ChatSessionEntity): Long

    @Query("UPDATE chat_sessions SET title = :title, updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun updateSessionMeta(sessionId: Long, title: String, updatedAt: Long)

    @Query("UPDATE chat_sessions SET updatedAt = :updatedAt WHERE id = :sessionId")
    suspend fun touchSession(sessionId: Long, updatedAt: Long)

    @Query("DELETE FROM chat_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: Long)

    // Chat messages
    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY timestamp ASC, id ASC")
    fun observeMessages(sessionId: Long): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE sessionId = :sessionId ORDER BY timestamp ASC, id ASC")
    suspend fun getMessagesForSession(sessionId: Long): List<ChatMessageEntity>

    @Query("SELECT * FROM chat_messages ORDER BY timestamp ASC, id ASC")
    suspend fun getAllMessages(): List<ChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity): Long

    @Query("UPDATE chat_messages SET content = :content, isError = :isError WHERE id = :messageId")
    suspend fun updateMessageContent(messageId: Long, content: String, isError: Boolean)

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId")
    suspend fun clearMessagesInSession(sessionId: Long)

    @Query("DELETE FROM chat_sessions")
    suspend fun deleteAllSessions()

    // Memory vault entries
    @Query("SELECT * FROM memory_entries ORDER BY updatedAt DESC, id DESC")
    fun observeMemories(): Flow<List<MemoryEntryEntity>>

    @Query("SELECT * FROM memory_entries ORDER BY updatedAt DESC, id DESC")
    suspend fun getAllMemories(): List<MemoryEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMemory(entry: MemoryEntryEntity): Long

    @Update
    suspend fun updateMemory(entry: MemoryEntryEntity)

    @Query("DELETE FROM memory_entries WHERE id = :id")
    suspend fun deleteMemory(id: Long)

    @Query("DELETE FROM memory_entries")
    suspend fun deleteAllMemories()

    // Action logs
    @Query("SELECT * FROM action_logs ORDER BY timestamp DESC, id DESC LIMIT 300")
    fun observeActionLogs(): Flow<List<ActionLogEntity>>

    @Insert
    suspend fun insertActionLog(log: ActionLogEntity): Long

    @Query("DELETE FROM action_logs")
    suspend fun clearActionLogs()

    // Termux logs
    @Query("SELECT * FROM termux_logs ORDER BY timestamp DESC, id DESC LIMIT 200")
    fun observeTermuxLogs(): Flow<List<TermuxLogEntity>>

    @Insert
    suspend fun insertTermuxLog(log: TermuxLogEntity): Long

    @Query("DELETE FROM termux_logs")
    suspend fun clearTermuxLogs()

    // Saved routines ("Sikhe hue tasks")
    @Query("SELECT * FROM saved_routines ORDER BY createdAt DESC, id DESC")
    fun observeRoutines(): Flow<List<SavedRoutineEntity>>

    @Query("SELECT * FROM saved_routines ORDER BY createdAt DESC, id DESC")
    suspend fun getAllRoutines(): List<SavedRoutineEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoutine(entry: SavedRoutineEntity): Long

    @Query("UPDATE saved_routines SET lastRunAt = :ts WHERE id = :id")
    suspend fun markRoutineRun(id: Long, ts: Long)

    @Query("DELETE FROM saved_routines WHERE id = :id")
    suspend fun deleteRoutine(id: Long)

    @Query("DELETE FROM saved_routines")
    suspend fun deleteAllRoutines()

    // Journal entries
    @Query("SELECT * FROM journal_entries ORDER BY dateKey DESC, timestamp DESC, id DESC")
    fun observeJournalEntries(): Flow<List<JournalEntryEntity>>

    @Query("SELECT * FROM journal_entries WHERE dateKey = :dateKey ORDER BY timestamp DESC, id DESC")
    suspend fun getJournalByDate(dateKey: String): List<JournalEntryEntity>

    @Query("SELECT * FROM journal_entries ORDER BY dateKey DESC, timestamp DESC, id DESC")
    suspend fun getAllJournalEntries(): List<JournalEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJournalEntry(entry: JournalEntryEntity): Long

    @Query("DELETE FROM journal_entries WHERE id = :id")
    suspend fun deleteJournalEntry(id: Long)

    @Query("DELETE FROM journal_entries")
    suspend fun deleteAllJournalEntries()

    // LYRA notifications
    @Query("SELECT * FROM lyra_notifications ORDER BY timestamp DESC, id DESC LIMIT 200")
    fun observeNotifications(): Flow<List<LyraNotificationEntity>>

    @Insert
    suspend fun insertNotification(item: LyraNotificationEntity): Long

    @Query("UPDATE lyra_notifications SET isRead = 1")
    suspend fun markAllNotificationsRead()

    @Query("DELETE FROM lyra_notifications")
    suspend fun clearNotifications()

    // Touch Guard logs
    @Query("SELECT * FROM touch_guard_logs ORDER BY timestamp DESC, id DESC LIMIT 100")
    fun observeTouchGuardLogs(): Flow<List<TouchGuardLogEntity>>

    @Insert
    suspend fun insertTouchGuardLog(log: TouchGuardLogEntity): Long

    @Query("DELETE FROM touch_guard_logs")
    suspend fun clearTouchGuardLogs()

    // Universal Custom Provider Studio queries
    @Query("SELECT * FROM custom_providers ORDER BY updatedAtMs DESC")
    fun observeCustomProviders(): Flow<List<CustomProviderEntity>>

    @Query("SELECT * FROM custom_providers ORDER BY updatedAtMs DESC")
    suspend fun getAllCustomProviders(): List<CustomProviderEntity>

    @Query("SELECT * FROM custom_providers WHERE id = :id LIMIT 1")
    suspend fun getCustomProviderById(id: String): CustomProviderEntity?

    @Upsert
    suspend fun upsertCustomProvider(entity: CustomProviderEntity)

    @Query("DELETE FROM custom_providers WHERE id = :id")
    suspend fun deleteCustomProvider(id: String)

    @Query("SELECT * FROM custom_models ORDER BY displayName ASC")
    fun observeAllCustomModels(): Flow<List<CustomModelEntity>>

    @Query("SELECT * FROM custom_models WHERE providerId = :providerId ORDER BY displayName ASC")
    suspend fun getCustomModelsForProvider(providerId: String): List<CustomModelEntity>

    @Query("SELECT * FROM custom_models WHERE providerId = :providerId AND modelId = :modelId LIMIT 1")
    suspend fun getCustomModel(providerId: String, modelId: String): CustomModelEntity?

    @Upsert
    suspend fun upsertCustomModel(model: CustomModelEntity)

    @Upsert
    suspend fun upsertCustomModels(models: List<CustomModelEntity>)

    @Query("DELETE FROM custom_models WHERE id = :id")
    suspend fun deleteCustomModel(id: String)

    @Query("DELETE FROM custom_models WHERE providerId = :providerId")
    suspend fun deleteCustomModelsForProvider(providerId: String)

    @Query("SELECT * FROM provider_console_logs ORDER BY timestampMs DESC, id DESC LIMIT 400")
    fun observeProviderConsoleLogs(): Flow<List<ProviderConsoleLogEntity>>

    @Query("SELECT * FROM provider_console_logs ORDER BY timestampMs DESC, id DESC LIMIT 400")
    suspend fun getAllProviderConsoleLogs(): List<ProviderConsoleLogEntity>

    @Insert
    suspend fun insertProviderConsoleLog(log: ProviderConsoleLogEntity): Long

    @Query("DELETE FROM provider_console_logs")
    suspend fun clearProviderConsoleLogs()

    @Query("SELECT * FROM provider_usage_records ORDER BY timestampMs DESC, id DESC LIMIT 2000")
    fun observeProviderUsageRecords(): Flow<List<ProviderUsageRecordEntity>>

    @Insert
    suspend fun insertProviderUsageRecord(record: ProviderUsageRecordEntity): Long

    @Query("DELETE FROM provider_usage_records")
    suspend fun clearProviderUsageRecords()

    @Query("SELECT * FROM playground_history ORDER BY timestampMs DESC, id DESC LIMIT 200")
    fun observePlaygroundHistory(): Flow<List<PlaygroundHistoryEntity>>

    @Insert
    suspend fun insertPlaygroundHistory(item: PlaygroundHistoryEntity): Long

    @Query("DELETE FROM playground_history")
    suspend fun clearPlaygroundHistory()
}
