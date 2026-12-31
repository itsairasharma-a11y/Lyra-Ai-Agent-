package com.lyra.ai.core.customproviders.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lyra.ai.core.customproviders.model.AuthType
import com.lyra.ai.core.customproviders.model.CapabilitySource
import com.lyra.ai.core.customproviders.model.ConsoleLogItem
import com.lyra.ai.core.customproviders.model.CustomModelEntry
import com.lyra.ai.core.customproviders.model.CustomProviderConfig
import com.lyra.ai.core.customproviders.model.PlaygroundHistoryItem
import com.lyra.ai.core.customproviders.model.ProtocolType
import com.lyra.ai.core.customproviders.model.ProviderExportBundle
import com.lyra.ai.core.customproviders.model.ProviderHealthStatus
import com.lyra.ai.core.customproviders.model.StudioPreferences
import com.lyra.ai.core.customproviders.model.UsageRecordItem
import com.lyra.ai.core.customproviders.security.CustomProviderSecretVault
import com.lyra.ai.core.data.db.CustomModelEntity
import com.lyra.ai.core.data.db.CustomProviderEntity
import com.lyra.ai.core.data.db.LyraDao
import com.lyra.ai.core.data.db.PlaygroundHistoryEntity
import com.lyra.ai.core.data.db.ProviderConsoleLogEntity
import com.lyra.ai.core.data.db.ProviderUsageRecordEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "lyra_custom_provider_studio_prefs"
)

class StudioPreferencesStore(private val context: Context) {
    private object Keys {
        val DEFAULT_PROVIDER_ID = stringPreferencesKey("default_provider_id")
        val DEFAULT_MODEL_ID = stringPreferencesKey("default_model_id")
        val ROUTE_LYRA = booleanPreferencesKey("route_lyra_to_studio_provider")
        val ACTIVE_LYRA_PROVIDER_ID = stringPreferencesKey("active_lyra_provider_id")
        val ACTIVE_LYRA_MODEL_ID = stringPreferencesKey("active_lyra_model_id")
        val FALLBACK_GEMINI = booleanPreferencesKey("fallback_to_gemini_on_error")
        val REDUCED_MOTION = booleanPreferencesKey("reduced_motion")
        val ENFORCE_HTTPS = booleanPreferencesKey("enforce_https_only")
        val BLOCK_PRIVATE_NET = booleanPreferencesKey("block_private_networks")
        val MONTHLY_TOKEN_LIMIT = intPreferencesKey("monthly_token_warning_limit")
        val DAILY_REQUEST_LIMIT = intPreferencesKey("daily_request_warning_limit")
        val STUDIO_DARK_MIDNIGHT = booleanPreferencesKey("use_studio_dark_midnight_theme")
    }

    val prefsFlow: Flow<StudioPreferences> = context.studioDataStore.data.map { p ->
        StudioPreferences(
            defaultProviderId = p[Keys.DEFAULT_PROVIDER_ID].orEmpty(),
            defaultModelId = p[Keys.DEFAULT_MODEL_ID].orEmpty(),
            routeLyraToStudioProvider = p[Keys.ROUTE_LYRA] ?: false,
            activeLyraProviderId = p[Keys.ACTIVE_LYRA_PROVIDER_ID].orEmpty(),
            activeLyraModelId = p[Keys.ACTIVE_LYRA_MODEL_ID].orEmpty(),
            fallbackToGeminiOnError = p[Keys.FALLBACK_GEMINI] ?: false,
            reducedMotion = p[Keys.REDUCED_MOTION] ?: false,
            enforceHttpsOnly = p[Keys.ENFORCE_HTTPS] ?: true,
            blockPrivateNetworks = p[Keys.BLOCK_PRIVATE_NET] ?: true,
            monthlyTokenWarningLimit = (p[Keys.MONTHLY_TOKEN_LIMIT] ?: 500_000).coerceAtLeast(1_000),
            dailyRequestWarningLimit = (p[Keys.DAILY_REQUEST_LIMIT] ?: 250).coerceAtLeast(5),
            useStudioDarkMidnightTheme = p[Keys.STUDIO_DARK_MIDNIGHT] ?: true
        )
    }

    suspend fun getSnapshot(): StudioPreferences = prefsFlow.first()

    suspend fun setDefaultProviderAndModel(providerId: String, modelId: String) {
        context.studioDataStore.edit { p ->
            p[Keys.DEFAULT_PROVIDER_ID] = providerId.trim()
            p[Keys.DEFAULT_MODEL_ID] = modelId.trim()
        }
    }

    suspend fun setLyraRouting(
        enabled: Boolean,
        providerId: String? = null,
        modelId: String? = null
    ) {
        context.studioDataStore.edit { p ->
            p[Keys.ROUTE_LYRA] = enabled
            if (providerId != null) p[Keys.ACTIVE_LYRA_PROVIDER_ID] = providerId.trim()
            if (modelId != null) p[Keys.ACTIVE_LYRA_MODEL_ID] = modelId.trim()
        }
    }

    suspend fun setFallbackToGemini(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.FALLBACK_GEMINI] = enabled }
    }

    suspend fun setReducedMotion(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.REDUCED_MOTION] = enabled }
    }

    suspend fun setSecurityPolicies(enforceHttpsOnly: Boolean, blockPrivateNetworks: Boolean) {
        context.studioDataStore.edit { p ->
            p[Keys.ENFORCE_HTTPS] = enforceHttpsOnly
            p[Keys.BLOCK_PRIVATE_NET] = blockPrivateNetworks
        }
    }

    suspend fun setUsageLimits(monthlyTokenLimit: Int, dailyRequestLimit: Int) {
        context.studioDataStore.edit { p ->
            p[Keys.MONTHLY_TOKEN_LIMIT] = monthlyTokenLimit.coerceIn(1_000, 100_000_000)
            p[Keys.DAILY_REQUEST_LIMIT] = dailyRequestLimit.coerceIn(5, 100_000)
        }
    }

    suspend fun setStudioDarkMidnightTheme(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.STUDIO_DARK_MIDNIGHT] = enabled }
    }
}

data class ProviderUsageSummary(
    val providerId: String,
    val providerName: String,
    val requestCount: Int,
    val successCount: Int,
    val errorCount: Int,
    val cancelledCount: Int,
    val totalTokens: Long,
    val avgLatencyMs: Long,
    val knownCostUsd: Double?
)

data class ModelUsageSummary(
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val requestCount: Int,
    val successRatePercent: Int,
    val totalTokens: Long,
    val knownCostUsd: Double?
)

data class UsageAnalyticsSnapshot(
    val totalRequests: Int = 0,
    val successCount: Int = 0,
    val errorCount: Int = 0,
    val cancelledCount: Int = 0,
    val successRatePercent: Int = 100,
    val totalPromptTokens: Long = 0L,
    val totalCompletionTokens: Long = 0L,
    val totalTokens: Long = 0L,
    val totalKnownCostUsd: Double? = null,
    val requestsToday: Int = 0,
    val tokensLast30Days: Long = 0L,
    val byProvider: List<ProviderUsageSummary> = emptyList(),
    val byModel: List<ModelUsageSummary> = emptyList()
)

class CustomProviderRepository(
    private val dao: LyraDao,
    val vault: CustomProviderSecretVault,
    val prefsStore: StudioPreferencesStore
) {
    val providersFlow: Flow<List<CustomProviderConfig>> =
        dao.observeCustomProviders().map { list -> list.map { it.toDomain() } }

    val modelsFlow: Flow<List<CustomModelEntry>> =
        dao.observeAllCustomModels().map { list -> list.map { it.toDomain() } }

    val consoleLogsFlow: Flow<List<ConsoleLogItem>> =
        dao.observeProviderConsoleLogs().map { list -> list.map { it.toDomain() } }

    val usageRecordsFlow: Flow<List<UsageRecordItem>> =
        dao.observeProviderUsageRecords().map { list -> list.map { it.toDomain() } }

    val playgroundHistoryFlow: Flow<List<PlaygroundHistoryItem>> =
        dao.observePlaygroundHistory().map { list -> list.map { it.toDomain() } }

    val studioPrefsFlow: Flow<StudioPreferences> = prefsStore.prefsFlow

    suspend fun getAllProviders(): List<CustomProviderConfig> =
        dao.getAllCustomProviders().map { it.toDomain() }

    suspend fun getProvider(id: String): CustomProviderConfig? =
        dao.getCustomProviderById(id)?.toDomain()

    suspend fun getModelsForProvider(providerId: String): List<CustomModelEntry> =
        dao.getCustomModelsForProvider(providerId).map { it.toDomain() }

    suspend fun getModel(providerId: String, modelId: String): CustomModelEntry? =
        dao.getCustomModel(providerId, modelId)?.toDomain()

    suspend fun saveProvider(
        config: CustomProviderConfig,
        newSecret: String? = null,
        clearSecret: Boolean = false
    ): Result<CustomProviderConfig> = runCatching {
        val now = System.currentTimeMillis()
        val existing = dao.getCustomProviderById(config.id)?.toDomain()
        val sig = config.endpointSignature()
        val trustConfirmed = when {
            config.endpointTrustConfirmed && config.trustedEndpointSignature == sig -> true
            existing != null && existing.endpointTrustConfirmed && existing.trustedEndpointSignature == sig -> true
            else -> false
        }
        val normalized = config.copy(
            baseUrl = config.baseUrl.trim().trimEnd('/'),
            websiteUrl = config.websiteUrl.trim(),
            name = config.name.trim(),
            secretRefKey = config.secretRefKey.ifBlank { "vault:cps_${config.id}" },
            endpointTrustConfirmed = trustConfirmed,
            trustedEndpointSignature = if (trustConfirmed) sig else "",
            healthStatus = when {
                !config.enabled -> ProviderHealthStatus.DISABLED
                !trustConfirmed && config.authType != AuthType.NONE -> ProviderHealthStatus.NEEDS_TRUST_CONFIRM
                existing == null -> ProviderHealthStatus.UNTESTED
                else -> config.healthStatus
            },
            createdAtMs = existing?.createdAtMs ?: config.createdAtMs.takeIf { it > 0L } ?: now,
            updatedAtMs = now
        )
        dao.upsertCustomProvider(normalized.toEntity())
        if (clearSecret) {
            vault.deleteSecret(normalized.id)
        } else if (!newSecret.isNullOrBlank()) {
            vault.saveSecret(normalized.id, newSecret).getOrThrow()
        }
        normalized
    }

    suspend fun confirmEndpointTrust(providerId: String): CustomProviderConfig? {
        val current = getProvider(providerId) ?: return null
        val sig = current.endpointSignature()
        val updated = current.copy(
            endpointTrustConfirmed = true,
            trustedEndpointSignature = sig,
            healthStatus = if (!current.enabled) ProviderHealthStatus.DISABLED
            else if (current.healthStatus == ProviderHealthStatus.NEEDS_TRUST_CONFIRM) ProviderHealthStatus.UNTESTED
            else current.healthStatus,
            updatedAtMs = System.currentTimeMillis()
        )
        dao.upsertCustomProvider(updated.toEntity())
        return updated
    }

    suspend fun updateProviderHealth(
        providerId: String,
        status: ProviderHealthStatus,
        latencyMs: Long = 0L,
        errorSummary: String = ""
    ) {
        val current = getProvider(providerId) ?: return
        val nextStatus = if (!current.enabled) ProviderHealthStatus.DISABLED else status
        dao.upsertCustomProvider(
            current.copy(
                healthStatus = nextStatus,
                lastLatencyMs = latencyMs,
                lastErrorSummary = errorSummary.take(280),
                updatedAtMs = System.currentTimeMillis()
            ).toEntity()
        )
    }

    suspend fun setProviderEnabled(providerId: String, enabled: Boolean) {
        val current = getProvider(providerId) ?: return
        val status = if (!enabled) ProviderHealthStatus.DISABLED
        else if (!current.endpointTrustConfirmed && current.authType != AuthType.NONE) ProviderHealthStatus.NEEDS_TRUST_CONFIRM
        else ProviderHealthStatus.UNTESTED
        dao.upsertCustomProvider(
            current.copy(
                enabled = enabled,
                healthStatus = status,
                updatedAtMs = System.currentTimeMillis()
            ).toEntity()
        )
    }

    suspend fun duplicateProvider(sourceId: String): CustomProviderConfig? {
        val src = getProvider(sourceId) ?: return null
        val newId = "prov_${UUID.randomUUID().toString().take(8)}"
        val copy = src.copy(
            id = newId,
            name = "${src.name} Copy",
            secretRefKey = "vault:cps_$newId",
            endpointTrustConfirmed = false,
            trustedEndpointSignature = "",
            healthStatus = ProviderHealthStatus.UNTESTED,
            lastLatencyMs = 0L,
            lastErrorSummary = "",
            createdAtMs = System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis()
        )
        dao.upsertCustomProvider(copy.toEntity())
        val existingModels = getModelsForProvider(sourceId)
        if (existingModels.isNotEmpty()) {
            dao.upsertCustomModels(
                existingModels.map { m ->
                    m.copy(
                        id = "$newId::${m.modelId}",
                        providerId = newId
                    ).toEntity()
                }
            )
        }
        return copy
    }

    suspend fun deleteProvider(providerId: String) {
        dao.deleteCustomProvider(providerId)
        vault.deleteSecret(providerId)
        val prefs = prefsStore.getSnapshot()
        if (prefs.defaultProviderId == providerId) {
            prefsStore.setDefaultProviderAndModel("", "")
        }
        if (prefs.activeLyraProviderId == providerId) {
            prefsStore.setLyraRouting(false, "", "")
        }
    }

    suspend fun upsertDiscoveredModels(providerId: String, discovered: List<CustomModelEntry>) {
        if (discovered.isEmpty()) return
        val existing = getModelsForProvider(providerId).associateBy { it.modelId }
        val merged = discovered.map { incoming ->
            val prev = existing[incoming.modelId]
            if (prev == null) {
                incoming
            } else {
                incoming.copy(
                    id = prev.id,
                    contextWindow = incoming.contextWindow ?: prev.contextWindow,
                    maxOutputTokens = incoming.maxOutputTokens ?: prev.maxOutputTokens,
                    supportsStreaming = incoming.supportsStreaming ?: prev.supportsStreaming,
                    supportsVision = incoming.supportsVision ?: prev.supportsVision,
                    supportsAudio = incoming.supportsAudio ?: prev.supportsAudio,
                    supportsTools = incoming.supportsTools ?: prev.supportsTools,
                    supportsStructuredOutput = incoming.supportsStructuredOutput ?: prev.supportsStructuredOutput,
                    lastTestedAtMs = prev.lastTestedAtMs,
                    lastLatencyMs = prev.lastLatencyMs,
                    inputCostPer1MUsd = incoming.inputCostPer1MUsd ?: prev.inputCostPer1MUsd,
                    outputCostPer1MUsd = incoming.outputCostPer1MUsd ?: prev.outputCostPer1MUsd
                )
            }
        }
        dao.upsertCustomModels(merged.map { it.toEntity() })
    }

    suspend fun saveManualModel(model: CustomModelEntry) {
        val id = model.id.ifBlank { "${model.providerId}::${model.modelId}" }
        dao.upsertCustomModel(model.copy(id = id).toEntity())
    }

    suspend fun deleteModel(modelRecordId: String) {
        dao.deleteCustomModel(modelRecordId)
    }

    suspend fun updateModelAvailability(
        providerId: String,
        modelId: String,
        available: Boolean,
        latencyMs: Long,
        streamingVerified: Boolean? = null
    ) {
        val existing = getModel(providerId, modelId)
        val model = (existing ?: CustomModelEntry(
            id = "$providerId::$modelId",
            providerId = providerId,
            modelId = modelId,
            displayName = modelId,
            capabilitySource = CapabilitySource.TESTED
        )).copy(
            isAvailable = available,
            lastTestedAtMs = System.currentTimeMillis(),
            lastLatencyMs = latencyMs,
            supportsStreaming = streamingVerified ?: existing?.supportsStreaming,
            capabilitySource = if (existing?.capabilitySource == CapabilitySource.API_DISCOVERED) {
                CapabilitySource.API_DISCOVERED
            } else {
                CapabilitySource.TESTED
            }
        )
        dao.upsertCustomModel(model.toEntity())
    }

    suspend fun recordConsoleLog(item: ConsoleLogItem) {
        dao.insertProviderConsoleLog(item.toEntity())
    }

    suspend fun recordUsage(item: UsageRecordItem) {
        dao.insertProviderUsageRecord(item.toEntity())
    }

    suspend fun recordPlaygroundRun(item: PlaygroundHistoryItem) {
        dao.insertPlaygroundHistory(item.toEntity())
    }

    suspend fun clearConsoleLogs() = dao.clearProviderConsoleLogs()
    suspend fun clearUsageRecords() = dao.clearProviderUsageRecords()
    suspend fun clearPlaygroundHistory() = dao.clearPlaygroundHistory()

    suspend fun exportSafeBundleJson(): String {
        val providers = getAllProviders()
        val models = dao.getAllCustomModelsForExportSafe()
        return ProviderExportBundle(providers = providers, models = models).toSafeJson()
    }

    suspend fun importSafeBundleJson(rawJson: String): Result<Int> = runCatching {
        val bundle = ProviderExportBundle.fromSafeJson(rawJson).getOrThrow()
        bundle.providers.forEach { p ->
            saveProvider(p, newSecret = null, clearSecret = false).getOrThrow()
        }
        val validProviderIds = bundle.providers.map { it.id }.toSet()
        val safeModels = bundle.models.filter { it.providerId in validProviderIds }
        if (safeModels.isNotEmpty()) {
            dao.upsertCustomModels(safeModels.map { it.toEntity() })
        }
        bundle.providers.size
    }

    suspend fun exportRedactedDiagnosticsJson(): String {
        val logs = dao.getAllProviderConsoleLogs().map { it.toDomain() }
        val root = org.json.JSONObject()
        root.put("exportedAtMs", System.currentTimeMillis())
        root.put("redacted", true)
        val arr = org.json.JSONArray()
        logs.forEach { l ->
            arr.put(
                org.json.JSONObject().apply {
                    put("requestId", l.requestId)
                    put("providerName", l.providerName)
                    put("modelId", l.modelId)
                    put("protocol", l.protocol)
                    put("httpMethod", l.httpMethod)
                    put("redactedUrl", l.redactedUrl)
                    put("redactedHeaders", l.redactedHeaders)
                    put("httpStatus", l.httpStatus)
                    put("status", l.status)
                    put("latencyMs", l.latencyMs)
                    put("promptTokens", l.promptTokens)
                    put("completionTokens", l.completionTokens)
                    put("totalTokens", l.totalTokens)
                    put("errorDetail", l.errorDetail)
                    put("timestampMs", l.timestampMs)
                }
            )
        }
        root.put("logs", arr)
        return root.toString(2)
    }

    private suspend fun LyraDao.getAllCustomModelsForExportSafe(): List<CustomModelEntry> =
        observeAllCustomModels().first().map { it.toDomain() }

    companion object {
        fun computeAnalytics(records: List<UsageRecordItem>, nowMs: Long = System.currentTimeMillis()): UsageAnalyticsSnapshot {
            if (records.isEmpty()) return UsageAnalyticsSnapshot()
            val dayAgo = nowMs - 86_400_000L
            val monthAgo = nowMs - 30L * 86_400_000L
            val total = records.size
            val okCount = records.count { it.success }
            val cancelCount = records.count { it.cancelled }
            val errCount = total - okCount - cancelCount
            val sumPrompt = records.sumOf { it.promptTokens.toLong() }
            val sumCompletion = records.sumOf { it.completionTokens.toLong() }
            val sumTotal = records.sumOf { it.totalTokens.toLong() }
            val costs = records.mapNotNull { it.estimatedCostUsd }
            val knownCost = if (costs.isNotEmpty()) costs.sum() else null

            val byProvider = records.groupBy { it.providerId }.map { (pid, list) ->
                val pCosts = list.mapNotNull { it.estimatedCostUsd }
                val avgLat = list.map { it.latencyMs }.filter { it > 0L }.let { lats ->
                    if (lats.isEmpty()) 0L else lats.average().toLong()
                }
                ProviderUsageSummary(
                    providerId = pid,
                    providerName = list.first().providerName,
                    requestCount = list.size,
                    successCount = list.count { it.success },
                    errorCount = list.count { !it.success && !it.cancelled },
                    cancelledCount = list.count { it.cancelled },
                    totalTokens = list.sumOf { it.totalTokens.toLong() },
                    avgLatencyMs = avgLat,
                    knownCostUsd = if (pCosts.isNotEmpty()) pCosts.sum() else null
                )
            }.sortedByDescending { it.requestCount }

            val byModel = records.groupBy { it.providerId to it.modelId }.map { (key, list) ->
                val mCosts = list.mapNotNull { it.estimatedCostUsd }
                val ok = list.count { it.success }
                ModelUsageSummary(
                    providerId = key.first,
                    providerName = list.first().providerName,
                    modelId = key.second,
                    requestCount = list.size,
                    successRatePercent = ((ok * 100f) / list.size).toInt().coerceIn(0, 100),
                    totalTokens = list.sumOf { it.totalTokens.toLong() },
                    knownCostUsd = if (mCosts.isNotEmpty()) mCosts.sum() else null
                )
            }.sortedByDescending { it.requestCount }

            return UsageAnalyticsSnapshot(
                totalRequests = total,
                successCount = okCount,
                errorCount = errCount,
                cancelledCount = cancelCount,
                successRatePercent = ((okCount * 100f) / total).toInt().coerceIn(0, 100),
                totalPromptTokens = sumPrompt,
                totalCompletionTokens = sumCompletion,
                totalTokens = sumTotal,
                totalKnownCostUsd = knownCost,
                requestsToday = records.count { it.timestampMs >= dayAgo },
                tokensLast30Days = records.filter { it.timestampMs >= monthAgo }.sumOf { it.totalTokens.toLong() },
                byProvider = byProvider,
                byModel = byModel
            )
        }
    }
}

private fun CustomProviderEntity.toDomain(): CustomProviderConfig = CustomProviderConfig(
    id = id,
    name = name,
    websiteUrl = websiteUrl,
    baseUrl = baseUrl,
    authType = AuthType.entries.firstOrNull { it.name == authType } ?: AuthType.BEARER_TOKEN,
    authHeaderName = authHeaderName,
    authHeaderPrefix = authHeaderPrefix,
    authQueryParamName = authQueryParamName,
    secretRefKey = secretRefKey,
    protocol = ProtocolType.entries.firstOrNull { it.name == protocol } ?: ProtocolType.OPENAI_CHAT_COMPLETIONS,
    customHeadersJson = customHeadersJson,
    queryParamsJson = queryParamsJson,
    chatEndpoint = chatEndpoint,
    modelsEndpoint = modelsEndpoint,
    streamingEndpoint = streamingEndpoint,
    httpMethod = httpMethod,
    requestBodyTemplate = requestBodyTemplate,
    responseExtractPath = responseExtractPath,
    streamDeltaPath = streamDeltaPath,
    errorMessagePath = errorMessagePath,
    usagePath = usagePath,
    timeoutSec = timeoutSec,
    maxRetries = maxRetries,
    supportsStreamingOverride = supportsStreamingOverride,
    enabled = enabled,
    endpointTrustConfirmed = endpointTrustConfirmed,
    trustedEndpointSignature = trustedEndpointSignature,
    healthStatus = ProviderHealthStatus.entries.firstOrNull { it.name == healthStatus } ?: ProviderHealthStatus.UNTESTED,
    lastLatencyMs = lastLatencyMs,
    lastErrorSummary = lastErrorSummary,
    notes = notes,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs
)

private fun CustomProviderConfig.toEntity(): CustomProviderEntity = CustomProviderEntity(
    id = id,
    name = name,
    websiteUrl = websiteUrl,
    baseUrl = baseUrl,
    authType = authType.name,
    authHeaderName = authHeaderName,
    authHeaderPrefix = authHeaderPrefix,
    authQueryParamName = authQueryParamName,
    secretRefKey = secretRefKey,
    protocol = protocol.name,
    customHeadersJson = customHeadersJson,
    queryParamsJson = queryParamsJson,
    chatEndpoint = chatEndpoint,
    modelsEndpoint = modelsEndpoint,
    streamingEndpoint = streamingEndpoint,
    httpMethod = httpMethod,
    requestBodyTemplate = requestBodyTemplate,
    responseExtractPath = responseExtractPath,
    streamDeltaPath = streamDeltaPath,
    errorMessagePath = errorMessagePath,
    usagePath = usagePath,
    timeoutSec = timeoutSec,
    maxRetries = maxRetries,
    supportsStreamingOverride = supportsStreamingOverride,
    enabled = enabled,
    endpointTrustConfirmed = endpointTrustConfirmed,
    trustedEndpointSignature = trustedEndpointSignature,
    healthStatus = healthStatus.name,
    lastLatencyMs = lastLatencyMs,
    lastErrorSummary = lastErrorSummary,
    notes = notes,
    createdAtMs = createdAtMs,
    updatedAtMs = updatedAtMs
)

private fun CustomModelEntity.toDomain(): CustomModelEntry = CustomModelEntry(
    id = id,
    providerId = providerId,
    modelId = modelId,
    displayName = displayName,
    category = category,
    contextWindow = contextWindow,
    maxOutputTokens = maxOutputTokens,
    supportsStreaming = supportsStreaming,
    supportsVision = supportsVision,
    supportsAudio = supportsAudio,
    supportsTools = supportsTools,
    supportsStructuredOutput = supportsStructuredOutput,
    capabilitySource = CapabilitySource.entries.firstOrNull { it.name == capabilitySource } ?: CapabilitySource.UNVERIFIED,
    isAvailable = isAvailable,
    lastTestedAtMs = lastTestedAtMs,
    lastLatencyMs = lastLatencyMs,
    inputCostPer1MUsd = inputCostPer1MUsd,
    outputCostPer1MUsd = outputCostPer1MUsd
)

private fun CustomModelEntry.toEntity(): CustomModelEntity = CustomModelEntity(
    id = id,
    providerId = providerId,
    modelId = modelId,
    displayName = displayName,
    category = category,
    contextWindow = contextWindow,
    maxOutputTokens = maxOutputTokens,
    supportsStreaming = supportsStreaming,
    supportsVision = supportsVision,
    supportsAudio = supportsAudio,
    supportsTools = supportsTools,
    supportsStructuredOutput = supportsStructuredOutput,
    capabilitySource = capabilitySource.name,
    isAvailable = isAvailable,
    lastTestedAtMs = lastTestedAtMs,
    lastLatencyMs = lastLatencyMs,
    inputCostPer1MUsd = inputCostPer1MUsd,
    outputCostPer1MUsd = outputCostPer1MUsd
)

private fun ProviderConsoleLogEntity.toDomain(): ConsoleLogItem = ConsoleLogItem(
    id = id,
    requestId = requestId,
    providerId = providerId,
    providerName = providerName,
    modelId = modelId,
    protocol = protocol,
    httpMethod = httpMethod,
    redactedUrl = redactedUrl,
    redactedHeaders = redactedHeaders,
    redactedRequestBody = redactedRequestBody,
    redactedResponseBody = redactedResponseBody,
    httpStatus = httpStatus,
    status = status,
    latencyMs = latencyMs,
    promptTokens = promptTokens,
    completionTokens = completionTokens,
    totalTokens = totalTokens,
    errorDetail = errorDetail,
    timestampMs = timestampMs
)

private fun ConsoleLogItem.toEntity(): ProviderConsoleLogEntity = ProviderConsoleLogEntity(
    id = id,
    requestId = requestId,
    providerId = providerId,
    providerName = providerName,
    modelId = modelId,
    protocol = protocol,
    httpMethod = httpMethod,
    redactedUrl = redactedUrl,
    redactedHeaders = redactedHeaders,
    redactedRequestBody = redactedRequestBody,
    redactedResponseBody = redactedResponseBody,
    httpStatus = httpStatus,
    status = status,
    latencyMs = latencyMs,
    promptTokens = promptTokens,
    completionTokens = completionTokens,
    totalTokens = totalTokens,
    errorDetail = errorDetail,
    timestampMs = timestampMs
)

private fun ProviderUsageRecordEntity.toDomain(): UsageRecordItem = UsageRecordItem(
    id = id,
    providerId = providerId,
    providerName = providerName,
    modelId = modelId,
    success = success,
    cancelled = cancelled,
    promptTokens = promptTokens,
    completionTokens = completionTokens,
    totalTokens = totalTokens,
    estimatedCostUsd = estimatedCostUsd,
    latencyMs = latencyMs,
    timestampMs = timestampMs
)

private fun UsageRecordItem.toEntity(): ProviderUsageRecordEntity = ProviderUsageRecordEntity(
    id = id,
    providerId = providerId,
    providerName = providerName,
    modelId = modelId,
    success = success,
    cancelled = cancelled,
    promptTokens = promptTokens,
    completionTokens = completionTokens,
    totalTokens = totalTokens,
    estimatedCostUsd = estimatedCostUsd,
    latencyMs = latencyMs,
    timestampMs = timestampMs
)

private fun PlaygroundHistoryEntity.toDomain(): PlaygroundHistoryItem = PlaygroundHistoryItem(
    id = id,
    providerId = providerId,
    providerName = providerName,
    modelId = modelId,
    systemInstruction = systemInstruction,
    prompt = prompt,
    responseText = responseText,
    paramsJson = paramsJson,
    httpStatus = httpStatus,
    latencyMs = latencyMs,
    totalTokens = totalTokens,
    isError = isError,
    timestampMs = timestampMs
)

private fun PlaygroundHistoryItem.toEntity(): PlaygroundHistoryEntity = PlaygroundHistoryEntity(
    id = id,
    providerId = providerId,
    providerName = providerName,
    modelId = modelId,
    systemInstruction = systemInstruction,
    prompt = prompt,
    responseText = responseText,
    paramsJson = paramsJson,
    httpStatus = httpStatus,
    latencyMs = latencyMs,
    totalTokens = totalTokens,
    isError = isError,
    timestampMs = timestampMs
)
