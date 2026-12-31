package com.lyra.ai.core.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "chat_sessions")
data class ChatSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val parentSessionId: Long? = null,
    val branchFromMessageId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "chat_messages",
    foreignKeys = [
        ForeignKey(
            entity = ChatSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId")]
)
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val role: String, // "user" or "model"
    val content: String,
    val attachmentName: String? = null,
    val attachmentMime: String? = null,
    val attachmentUri: String? = null,
    val modelUsed: String? = null,
    val isError: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "memory_entries")
data class MemoryEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String, // "PROFILE", "FACT", "LESSON"
    val encryptedContent: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "action_logs")
data class ActionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val toolName: String,
    val executionMode: String, // "BACKGROUND" or "FOREGROUND_UI"
    val riskLevel: String,     // "SAFE" or "SENSITIVE"
    val decision: String,      // "AUTO", "APPROVED", "CANCELLED", "FAILED"
    val summary: String,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "termux_logs")
data class TermuxLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val command: String,
    val stdout: String,
    val stderr: String,
    val exitCode: Int,
    val durationMs: Long,
    val timestamp: Long = System.currentTimeMillis()
)

// Phase 3 entities
@Entity(tableName = "saved_routines")
data class SavedRoutineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val encryptedStepsJson: String,
    val stepCount: Int,
    val createdAt: Long = System.currentTimeMillis(),
    val lastRunAt: Long = 0L
)

@Entity(tableName = "journal_entries")
data class JournalEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateKey: String, // YYYY-MM-DD
    val encryptedContent: String,
    val source: String = "TEXT", // "TEXT" or "VOICE"
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "lyra_notifications")
data class LyraNotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String, // "REMINDER", "TASK", "TOUCH_GUARD", "INFO"
    val title: String,
    val body: String,
    val isRead: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "touch_guard_logs")
data class TouchGuardLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val triggerType: String, // "SCREEN_ON", "MOTION", "CHARGER_UNPLUGGED"
    val outcome: String,     // "CANCELLED_UNLOCK", "ALARM_TRIGGERED"
    val photoPath: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)
