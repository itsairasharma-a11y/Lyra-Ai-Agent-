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

// Universal Custom AI Provider Studio entities (Room v6)
@Entity(tableName = "custom_providers")
data class CustomProviderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val websiteUrl: String = "",
    val baseUrl: String,
    val authType: String,
    val authHeaderName: String = "Authorization",
    val authHeaderPrefix: String = "Bearer ",
    val authQueryParamName: String = "key",
    val secretRefKey: String = "",
    val protocol: String,
    val customHeadersJson: String = "{}",
    val queryParamsJson: String = "{}",
    val chatEndpoint: String = "",
    val modelsEndpoint: String = "",
    val streamingEndpoint: String = "",
    val httpMethod: String = "POST",
    val requestBodyTemplate: String = "",
    val responseExtractPath: String = "",
    val streamDeltaPath: String = "",
    val errorMessagePath: String = "",
    val usagePath: String = "",
    val timeoutSec: Int = 60,
    val maxRetries: Int = 1,
    val supportsStreamingOverride: Boolean = true,
    val enabled: Boolean = true,
    val endpointTrustConfirmed: Boolean = false,
    val trustedEndpointSignature: String = "",
    val healthStatus: String = "UNTESTED",
    val lastLatencyMs: Long = 0L,
    val lastErrorSummary: String = "",
    val notes: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "custom_models",
    foreignKeys = [
        ForeignKey(
            entity = CustomProviderEntity::class,
            parentColumns = ["id"],
            childColumns = ["providerId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("providerId")]
)
data class CustomModelEntity(
    @PrimaryKey val id: String,
    val providerId: String,
    val modelId: String,
    val displayName: String,
    val category: String = "General",
    val contextWindow: Int? = null,
    val maxOutputTokens: Int? = null,
    val supportsStreaming: Boolean? = null,
    val supportsVision: Boolean? = null,
    val supportsAudio: Boolean? = null,
    val supportsTools: Boolean? = null,
    val supportsStructuredOutput: Boolean? = null,
    val capabilitySource: String = "UNVERIFIED",
    val isAvailable: Boolean = true,
    val lastTestedAtMs: Long = 0L,
    val lastLatencyMs: Long = 0L,
    val inputCostPer1MUsd: Double? = null,
    val outputCostPer1MUsd: Double? = null
)

@Entity(tableName = "provider_console_logs", indices = [Index("providerId"), Index("timestampMs")])
data class ProviderConsoleLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val requestId: String,
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val protocol: String,
    val httpMethod: String,
    val redactedUrl: String,
    val redactedHeaders: String,
    val redactedRequestBody: String,
    val redactedResponseBody: String,
    val httpStatus: Int? = null,
    val status: String,
    val latencyMs: Long = 0L,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    val errorDetail: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "provider_usage_records", indices = [Index("providerId"), Index("timestampMs")])
data class ProviderUsageRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val success: Boolean,
    val cancelled: Boolean = false,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    val estimatedCostUsd: Double? = null,
    val latencyMs: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "playground_history", indices = [Index("providerId"), Index("timestampMs")])
data class PlaygroundHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val systemInstruction: String,
    val prompt: String,
    val responseText: String,
    val paramsJson: String,
    val httpStatus: Int? = null,
    val latencyMs: Long = 0L,
    val totalTokens: Int = 0,
    val isError: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

