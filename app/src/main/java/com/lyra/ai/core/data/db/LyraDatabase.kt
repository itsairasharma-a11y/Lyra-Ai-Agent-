package com.lyra.ai.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ChatSessionEntity::class,
        ChatMessageEntity::class,
        MemoryEntryEntity::class,
        ActionLogEntity::class,
        TermuxLogEntity::class,
        SavedRoutineEntity::class,
        JournalEntryEntity::class,
        LyraNotificationEntity::class,
        TouchGuardLogEntity::class,
        CustomProviderEntity::class,
        CustomModelEntity::class,
        ProviderConsoleLogEntity::class,
        ProviderUsageRecordEntity::class,
        PlaygroundHistoryEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class LyraDatabase : RoomDatabase() {
    abstract fun lyraDao(): LyraDao

    companion object {
        @Volatile
        private var INSTANCE: LyraDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `action_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `toolName` TEXT NOT NULL,
                        `executionMode` TEXT NOT NULL,
                        `riskLevel` TEXT NOT NULL,
                        `decision` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `termux_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `command` TEXT NOT NULL,
                        `stdout` TEXT NOT NULL,
                        `stderr` TEXT NOT NULL,
                        `exitCode` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_routines` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `encryptedStepsJson` TEXT NOT NULL,
                        `stepCount` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `lastRunAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `journal_entries` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `dateKey` TEXT NOT NULL,
                        `encryptedContent` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `lyra_notifications` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `type` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `touch_guard_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `triggerType` TEXT NOT NULL,
                        `outcome` TEXT NOT NULL,
                        `photoPath` TEXT,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `modelUsed` TEXT")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `chat_sessions` ADD COLUMN `parentSessionId` INTEGER")
                db.execSQL("ALTER TABLE `chat_sessions` ADD COLUMN `branchFromMessageId` INTEGER")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `custom_providers` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `websiteUrl` TEXT NOT NULL,
                        `baseUrl` TEXT NOT NULL,
                        `authType` TEXT NOT NULL,
                        `authHeaderName` TEXT NOT NULL,
                        `authHeaderPrefix` TEXT NOT NULL,
                        `authQueryParamName` TEXT NOT NULL,
                        `secretRefKey` TEXT NOT NULL,
                        `protocol` TEXT NOT NULL,
                        `customHeadersJson` TEXT NOT NULL,
                        `queryParamsJson` TEXT NOT NULL,
                        `chatEndpoint` TEXT NOT NULL,
                        `modelsEndpoint` TEXT NOT NULL,
                        `streamingEndpoint` TEXT NOT NULL,
                        `httpMethod` TEXT NOT NULL,
                        `requestBodyTemplate` TEXT NOT NULL,
                        `responseExtractPath` TEXT NOT NULL,
                        `streamDeltaPath` TEXT NOT NULL,
                        `errorMessagePath` TEXT NOT NULL,
                        `usagePath` TEXT NOT NULL,
                        `timeoutSec` INTEGER NOT NULL,
                        `maxRetries` INTEGER NOT NULL,
                        `supportsStreamingOverride` INTEGER NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `endpointTrustConfirmed` INTEGER NOT NULL,
                        `trustedEndpointSignature` TEXT NOT NULL,
                        `healthStatus` TEXT NOT NULL,
                        `lastLatencyMs` INTEGER NOT NULL,
                        `lastErrorSummary` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `custom_models` (
                        `id` TEXT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `contextWindow` INTEGER,
                        `maxOutputTokens` INTEGER,
                        `supportsStreaming` INTEGER,
                        `supportsVision` INTEGER,
                        `supportsAudio` INTEGER,
                        `supportsTools` INTEGER,
                        `supportsStructuredOutput` INTEGER,
                        `capabilitySource` TEXT NOT NULL,
                        `isAvailable` INTEGER NOT NULL,
                        `lastTestedAtMs` INTEGER NOT NULL,
                        `lastLatencyMs` INTEGER NOT NULL,
                        `inputCostPer1MUsd` REAL,
                        `outputCostPer1MUsd` REAL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`providerId`) REFERENCES `custom_providers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_custom_models_providerId` ON `custom_models` (`providerId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `provider_console_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `requestId` TEXT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `providerName` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `protocol` TEXT NOT NULL,
                        `httpMethod` TEXT NOT NULL,
                        `redactedUrl` TEXT NOT NULL,
                        `redactedHeaders` TEXT NOT NULL,
                        `redactedRequestBody` TEXT NOT NULL,
                        `redactedResponseBody` TEXT NOT NULL,
                        `httpStatus` INTEGER,
                        `status` TEXT NOT NULL,
                        `latencyMs` INTEGER NOT NULL,
                        `promptTokens` INTEGER NOT NULL,
                        `completionTokens` INTEGER NOT NULL,
                        `totalTokens` INTEGER NOT NULL,
                        `errorDetail` TEXT NOT NULL,
                        `timestampMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_provider_console_logs_providerId` ON `provider_console_logs` (`providerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_provider_console_logs_timestampMs` ON `provider_console_logs` (`timestampMs`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `provider_usage_records` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `providerName` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `success` INTEGER NOT NULL,
                        `cancelled` INTEGER NOT NULL,
                        `promptTokens` INTEGER NOT NULL,
                        `completionTokens` INTEGER NOT NULL,
                        `totalTokens` INTEGER NOT NULL,
                        `estimatedCostUsd` REAL,
                        `latencyMs` INTEGER NOT NULL,
                        `timestampMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_provider_usage_records_providerId` ON `provider_usage_records` (`providerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_provider_usage_records_timestampMs` ON `provider_usage_records` (`timestampMs`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playground_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `providerName` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `systemInstruction` TEXT NOT NULL,
                        `prompt` TEXT NOT NULL,
                        `responseText` TEXT NOT NULL,
                        `paramsJson` TEXT NOT NULL,
                        `httpStatus` INTEGER,
                        `latencyMs` INTEGER NOT NULL,
                        `totalTokens` INTEGER NOT NULL,
                        `isError` INTEGER NOT NULL,
                        `timestampMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playground_history_providerId` ON `playground_history` (`providerId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_playground_history_timestampMs` ON `playground_history` (`timestampMs`)")
            }
        }

        fun getInstance(context: Context): LyraDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LyraDatabase::class.java,
                    "lyra_ai.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
