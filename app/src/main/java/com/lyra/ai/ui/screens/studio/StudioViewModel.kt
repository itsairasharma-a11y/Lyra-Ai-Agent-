package com.lyra.ai.ui.screens.studio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.ai.core.customproviders.engine.UniversalCustomApiEngine
import com.lyra.ai.core.customproviders.model.AuthType
import com.lyra.ai.core.customproviders.model.CapabilitySource
import com.lyra.ai.core.customproviders.model.ConsoleLogItem
import com.lyra.ai.core.customproviders.model.CustomModelEntry
import com.lyra.ai.core.customproviders.model.CustomProviderConfig
import com.lyra.ai.core.customproviders.model.GenerationParams
import com.lyra.ai.core.customproviders.model.PlaygroundHistoryItem
import com.lyra.ai.core.customproviders.model.ProtocolType
import com.lyra.ai.core.customproviders.model.ProviderHealthStatus
import com.lyra.ai.core.customproviders.model.StudioPreferences
import com.lyra.ai.core.customproviders.model.StudioScreen
import com.lyra.ai.core.customproviders.model.UniversalExecutionPreview
import com.lyra.ai.core.customproviders.model.UniversalStreamEvent
import com.lyra.ai.core.customproviders.model.UniversalTokenUsage
import com.lyra.ai.core.customproviders.model.UsageRecordItem
import com.lyra.ai.core.customproviders.security.EndpointSecurityValidator
import com.lyra.ai.core.customproviders.storage.CustomProviderRepository
import com.lyra.ai.core.customproviders.storage.UsageAnalyticsSnapshot
import com.lyra.ai.core.llm.LlmMessage
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class ProviderBuilderDraft(
    val isEditingExisting: Boolean = false,
    val id: String = "prov_${UUID.randomUUID().toString().take(8)}",
    val name: String = "",
    val websiteUrl: String = "",
    val baseUrl: String = "",
    val apiKeyInput: String = "",
    val clearStoredKey: Boolean = false,
    val hasStoredSecret: Boolean = false,
    val maskedStoredSecret: String? = null,
    val authType: AuthType = AuthType.BEARER_TOKEN,
    val authHeaderName: String = AuthType.BEARER_TOKEN.defaultHeaderName,
    val authHeaderPrefix: String = AuthType.BEARER_TOKEN.defaultPrefix,
    val authQueryParamName: String = "key",
    val protocol: ProtocolType = ProtocolType.OPENAI_CHAT_COMPLETIONS,
    val customHeadersJson: String = "{}",
    val queryParamsJson: String = "{}",
    val chatEndpoint: String = ProtocolType.OPENAI_CHAT_COMPLETIONS.defaultChatPath,
    val modelsEndpoint: String = ProtocolType.OPENAI_CHAT_COMPLETIONS.defaultModelsPath,
    val streamingEndpoint: String = ProtocolType.OPENAI_CHAT_COMPLETIONS.defaultStreamingPath,
    val httpMethod: String = ProtocolType.OPENAI_CHAT_COMPLETIONS.defaultHttpMethod,
    val requestBodyTemplate: String = "",
    val responseExtractPath: String = "",
    val streamDeltaPath: String = "",
    val errorMessagePath: String = "",
    val usagePath: String = "",
    val timeoutSec: Int = 60,
    val maxRetries: Int = 1,
    val supportsStreamingOverride: Boolean = true,
    val enabled: Boolean = true,
    val notes: String = ""
)

enum class ProviderFilterMode(val label: String) {
    ALL("All"),
    CONNECTED("Connected"),
    DISCONNECTED("Issues / Untested"),
    DISABLED("Disabled")
}

enum class ModelCapabilityFilter(val label: String) {
    ALL("All"),
    VISION("Vision"),
    TOOLS("Tools"),
    STREAMING("Streaming"),
    STRUCTURED("JSON")
}

data class StudioUiState(
    val currentScreen: StudioScreen = StudioScreen.DASHBOARD,
    val screenHistory: List<StudioScreen> = emptyList(),
    val providers: List<CustomProviderConfig> = emptyList(),
    val models: List<CustomModelEntry> = emptyList(),
    val consoleLogs: List<ConsoleLogItem> = emptyList(),
    val usageRecords: List<UsageRecordItem> = emptyList(),
    val playgroundHistory: List<PlaygroundHistoryItem> = emptyList(),
    val studioPrefs: StudioPreferences = StudioPreferences(),
    val analytics: UsageAnalyticsSnapshot = UsageAnalyticsSnapshot(),
    val vaultVersion: Int = 0,

    // Explorer filters
    val providerSearch: String = "",
    val providerFilter: ProviderFilterMode = ProviderFilterMode.ALL,

    // Model Explorer
    val modelProviderFilterId: String = "",
    val modelSearch: String = "",
    val modelCapabilityFilter: ModelCapabilityFilter = ModelCapabilityFilter.ALL,
    val manualModelDialogVisible: Boolean = false,
    val busyDiscoverProviderId: String? = null,
    val busyTestModelId: String? = null,

    // Builder
    val builderDraft: ProviderBuilderDraft = ProviderBuilderDraft(),

    // Playground
    val playgroundProviderId: String = "",
    val playgroundModelId: String = "",
    val playgroundSystemPrompt: String = "You are a helpful, accurate assistant.",
    val playgroundPrompt: String = "",
    val playgroundParams: GenerationParams = GenerationParams(),
    val playgroundStopInput: String = "",
    val playgroundRunning: Boolean = false,
    val playgroundStreamingText: String = "",
    val playgroundPreview: UniversalExecutionPreview? = null,
    val playgroundRawResponse: String = "",
    val playgroundError: String? = null,
    val playgroundHttpStatus: Int? = null,
    val playgroundLatencyMs: Long = 0L,
    val playgroundUsage: UniversalTokenUsage = UniversalTokenUsage(),
    val playgroundInspectorTab: Int = 0, // 0=Output, 1=Request, 2=Response, 3=History
    val activeRequestId: String? = null,
    val fullscreenPlayground: Boolean = false,

    // Console & Panels
    val bottomConsoleExpanded: Boolean = false,
    val rightInspectorOpenSheet: Boolean = false,
    val consoleFilter: String = "ALL",
    val selectedConsoleLog: ConsoleLogItem? = null,

    // Trust dialog & feedback
    val pendingTrustProvider: CustomProviderConfig? = null,
    val trustActionLabel: String = "",
    val statusBanner: String? = null,
    val errorBanner: String? = null
)

class StudioViewModel(
    val repository: CustomProviderRepository,
    val engine: UniversalCustomApiEngine
) : ViewModel() {

    private val local = MutableStateFlow(StudioUiState())
    private var playgroundJob: Job? = null
    private var pendingPostTrustAction: (() -> Unit)? = null

    val uiState: StateFlow<StudioUiState> = combine(
        local,
        repository.providersFlow,
        repository.modelsFlow,
        repository.consoleLogsFlow,
        repository.usageRecordsFlow
    ) { st, providers, models, logs, usage ->
        st.copy(
            providers = providers,
            models = models,
            consoleLogs = logs,
            usageRecords = usage,
            analytics = CustomProviderRepository.computeAnalytics(usage)
        )
    }.combine(
        combine(
            repository.playgroundHistoryFlow,
            repository.studioPrefsFlow,
            repository.vault.vaultVersion
        ) { history, sp, vVer -> Triple(history, sp, vVer) }
    ) { st, (history, sp, vVer) ->
        val resolvedPlaygroundProvider = st.playgroundProviderId.takeIf { id ->
            st.providers.any { it.id == id }
        } ?: sp.defaultProviderId.takeIf { id ->
            st.providers.any { it.id == id }
        } ?: st.providers.firstOrNull()?.id.orEmpty()

        val providerModels = st.models.filter { it.providerId == resolvedPlaygroundProvider }
        val resolvedPlaygroundModel = st.playgroundModelId.takeIf { it.isNotBlank() }
            ?: sp.defaultModelId.takeIf { mid -> providerModels.any { it.modelId == mid } }
            ?: providerModels.firstOrNull()?.modelId.orEmpty()

        st.copy(
            playgroundHistory = history,
            studioPrefs = sp,
            vaultVersion = vVer,
            playgroundProviderId = resolvedPlaygroundProvider,
            playgroundModelId = resolvedPlaygroundModel
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = StudioUiState()
    )

    fun navigateTo(screen: StudioScreen) {
        local.update { cur ->
            if (cur.currentScreen == screen) cur
            else cur.copy(
                currentScreen = screen,
                screenHistory = (cur.screenHistory + cur.currentScreen).takeLast(12),
                fullscreenPlayground = if (screen == StudioScreen.PLAYGROUND) cur.fullscreenPlayground else false
            )
        }
    }

    fun navigateBackInternal(): Boolean {
        val cur = local.value
        if (cur.fullscreenPlayground) {
            local.update { it.copy(fullscreenPlayground = false) }
            return true
        }
        val prev = cur.screenHistory.lastOrNull() ?: return false
        local.update {
            it.copy(
                currentScreen = prev,
                screenHistory = it.screenHistory.dropLast(1)
            )
        }
        return true
    }

    fun dismissBanners() {
        local.update { it.copy(statusBanner = null, errorBanner = null) }
    }

    fun setProviderSearch(q: String) = local.update { it.copy(providerSearch = q) }
    fun setProviderFilter(mode: ProviderFilterMode) = local.update { it.copy(providerFilter = mode) }

    fun toggleBottomConsole() = local.update { it.copy(bottomConsoleExpanded = !it.bottomConsoleExpanded) }
    fun setRightInspectorSheet(open: Boolean) = local.update { it.copy(rightInspectorOpenSheet = open) }
    fun toggleFullscreenPlayground() = local.update { it.copy(fullscreenPlayground = !it.fullscreenPlayground) }

    // --- Builder CRUD ---
    fun startNewProvider(protocol: ProtocolType = ProtocolType.OPENAI_CHAT_COMPLETIONS) {
        val defaultAuth = when (protocol) {
            ProtocolType.ANTHROPIC_MESSAGES -> AuthType.API_KEY_HEADER
            ProtocolType.GEMINI_NATIVE -> AuthType.API_KEY_HEADER
            else -> AuthType.BEARER_TOKEN
        }
        val defaultHeaderName = when (protocol) {
            ProtocolType.ANTHROPIC_MESSAGES -> "x-api-key"
            ProtocolType.GEMINI_NATIVE -> "x-goog-api-key"
            else -> defaultAuth.defaultHeaderName
        }
        val defaultPrefix = if (defaultAuth == AuthType.BEARER_TOKEN) "Bearer " else ""
        local.update {
            it.copy(
                currentScreen = StudioScreen.BUILDER,
                screenHistory = (it.screenHistory + it.currentScreen).takeLast(12),
                builderDraft = ProviderBuilderDraft(
                    isEditingExisting = false,
                    protocol = protocol,
                    authType = defaultAuth,
                    authHeaderName = defaultHeaderName,
                    authHeaderPrefix = defaultPrefix,
                    chatEndpoint = protocol.defaultChatPath,
                    modelsEndpoint = protocol.defaultModelsPath,
                    streamingEndpoint = protocol.defaultStreamingPath,
                    httpMethod = protocol.defaultHttpMethod
                )
            )
        }
    }

    fun editProvider(provider: CustomProviderConfig) {
        val masked = repository.vault.getMaskedSecret(provider.id)
        local.update {
            it.copy(
                currentScreen = StudioScreen.BUILDER,
                screenHistory = (it.screenHistory + it.currentScreen).takeLast(12),
                builderDraft = ProviderBuilderDraft(
                    isEditingExisting = true,
                    id = provider.id,
                    name = provider.name,
                    websiteUrl = provider.websiteUrl,
                    baseUrl = provider.baseUrl,
                    apiKeyInput = "",
                    clearStoredKey = false,
                    hasStoredSecret = masked != null,
                    maskedStoredSecret = masked,
                    authType = provider.authType,
                    authHeaderName = provider.authHeaderName,
                    authHeaderPrefix = provider.authHeaderPrefix,
                    authQueryParamName = provider.authQueryParamName,
                    protocol = provider.protocol,
                    customHeadersJson = provider.customHeadersJson,
                    queryParamsJson = provider.queryParamsJson,
                    chatEndpoint = provider.chatEndpoint,
                    modelsEndpoint = provider.modelsEndpoint,
                    streamingEndpoint = provider.streamingEndpoint,
                    httpMethod = provider.httpMethod,
                    requestBodyTemplate = provider.requestBodyTemplate,
                    responseExtractPath = provider.responseExtractPath,
                    streamDeltaPath = provider.streamDeltaPath,
                    errorMessagePath = provider.errorMessagePath,
                    usagePath = provider.usagePath,
                    timeoutSec = provider.timeoutSec,
                    maxRetries = provider.maxRetries,
                    supportsStreamingOverride = provider.supportsStreamingOverride,
                    enabled = provider.enabled,
                    notes = provider.notes
                )
            )
        }
    }

    fun updateDraft(transform: (ProviderBuilderDraft) -> ProviderBuilderDraft) {
        local.update { it.copy(builderDraft = transform(it.builderDraft), errorBanner = null) }
    }

    fun applyProtocolDefaultsToDraft(protocol: ProtocolType) {
        local.update { st ->
            val d = st.builderDraft
            val nextAuth = when (protocol) {
                ProtocolType.ANTHROPIC_MESSAGES -> AuthType.API_KEY_HEADER
                ProtocolType.GEMINI_NATIVE -> AuthType.API_KEY_HEADER
                ProtocolType.CUSTOM_REST_HTTP -> d.authType
                else -> AuthType.BEARER_TOKEN
            }
            val nextHeader = when (protocol) {
                ProtocolType.ANTHROPIC_MESSAGES -> "x-api-key"
                ProtocolType.GEMINI_NATIVE -> "x-goog-api-key"
                ProtocolType.CUSTOM_REST_HTTP -> d.authHeaderName
                else -> "Authorization"
            }
            st.copy(
                builderDraft = d.copy(
                    protocol = protocol,
                    authType = nextAuth,
                    authHeaderName = nextHeader,
                    authHeaderPrefix = if (nextAuth == AuthType.BEARER_TOKEN) "Bearer " else "",
                    chatEndpoint = protocol.defaultChatPath,
                    modelsEndpoint = protocol.defaultModelsPath,
                    streamingEndpoint = protocol.defaultStreamingPath,
                    httpMethod = protocol.defaultHttpMethod
                )
            )
        }
    }

    fun saveDraftProvider(openModelsAfterSave: Boolean = false) {
        val d = local.value.builderDraft
        val prefs = uiState.value.studioPrefs
        val candidate = CustomProviderConfig(
            id = d.id,
            name = d.name.trim(),
            websiteUrl = d.websiteUrl.trim(),
            baseUrl = d.baseUrl.trim().trimEnd('/'),
            authType = d.authType,
            authHeaderName = d.authHeaderName.trim(),
            authHeaderPrefix = d.authHeaderPrefix,
            authQueryParamName = d.authQueryParamName.trim().ifBlank { "key" },
            protocol = d.protocol,
            customHeadersJson = d.customHeadersJson.ifBlank { "{}" },
            queryParamsJson = d.queryParamsJson.ifBlank { "{}" },
            chatEndpoint = d.chatEndpoint.trim(),
            modelsEndpoint = d.modelsEndpoint.trim(),
            streamingEndpoint = d.streamingEndpoint.trim(),
            httpMethod = d.httpMethod.trim().uppercase().ifBlank { "POST" },
            requestBodyTemplate = d.requestBodyTemplate,
            responseExtractPath = d.responseExtractPath.trim(),
            streamDeltaPath = d.streamDeltaPath.trim(),
            errorMessagePath = d.errorMessagePath.trim(),
            usagePath = d.usagePath.trim(),
            timeoutSec = d.timeoutSec.coerceIn(5, 300),
            maxRetries = d.maxRetries.coerceIn(0, 4),
            supportsStreamingOverride = d.supportsStreamingOverride,
            enabled = d.enabled,
            notes = d.notes.trim()
        )

        val validation = EndpointSecurityValidator.validateProviderConfig(
            config = candidate,
            enforceHttps = prefs.enforceHttpsOnly,
            blockPrivateNetworks = prefs.blockPrivateNetworks
        )
        if (!validation.valid) {
            local.update { it.copy(errorBanner = validation.reason) }
            return
        }

        viewModelScope.launch {
            repository.saveProvider(
                config = candidate,
                newSecret = d.apiKeyInput.takeIf { it.isNotBlank() },
                clearSecret = d.clearStoredKey
            ).fold(
                onSuccess = { saved ->
                    val masked = repository.vault.getMaskedSecret(saved.id)
                    local.update {
                        it.copy(
                            builderDraft = d.copy(
                                isEditingExisting = true,
                                apiKeyInput = "",
                                clearStoredKey = false,
                                hasStoredSecret = masked != null,
                                maskedStoredSecret = masked
                            ),
                            statusBanner = "${saved.name} saved securely to Custom Vault.",
                            errorBanner = null,
                            modelProviderFilterId = if (openModelsAfterSave) saved.id else it.modelProviderFilterId,
                            currentScreen = if (openModelsAfterSave) StudioScreen.MODELS else StudioScreen.PROVIDERS
                        )
                    }
                },
                onFailure = { err ->
                    local.update { it.copy(errorBanner = err.message ?: "Provider save fail hua.") }
                }
            )
        }
    }

    fun duplicateProvider(providerId: String) {
        viewModelScope.launch {
            val copy = repository.duplicateProvider(providerId)
            if (copy != null) {
                local.update { it.copy(statusBanner = "${copy.name} duplicate ban gaya (vault key alag set karein).") }
            }
        }
    }

    fun toggleProviderEnabled(providerId: String, enabled: Boolean) {
        viewModelScope.launch {
            repository.setProviderEnabled(providerId, enabled)
        }
    }

    fun deleteProvider(providerId: String) {
        viewModelScope.launch {
            repository.deleteProvider(providerId)
            local.update { it.copy(statusBanner = "Provider aur uska vault secret delete ho gaya.") }
        }
    }

    fun confirmPendingEndpointTrust() {
        val target = local.value.pendingTrustProvider ?: return
        viewModelScope.launch {
            repository.confirmEndpointTrust(target.id)
            local.update {
                it.copy(
                    pendingTrustProvider = null,
                    trustActionLabel = "",
                    statusBanner = "${target.name} endpoint verified & trusted."
                )
            }
            val next = pendingPostTrustAction
            pendingPostTrustAction = null
            next?.invoke()
        }
    }

    fun dismissTrustDialog() {
        pendingPostTrustAction = null
        local.update { it.copy(pendingTrustProvider = null, trustActionLabel = "") }
    }

    private fun checkTrustOrRun(
        provider: CustomProviderConfig,
        actionLabel: String,
        block: () -> Unit
    ) {
        val hasSecret = provider.authType != AuthType.NONE && repository.vault.hasSecret(provider.id)
        if (!EndpointSecurityValidator.isEndpointTrustSatisfied(provider, hasSecret)) {
            pendingPostTrustAction = block
            local.update {
                it.copy(
                    pendingTrustProvider = provider,
                    trustActionLabel = actionLabel
                )
            }
        } else {
            block()
        }
    }

    // --- Model Explorer ---
    fun setModelProviderFilter(providerId: String) = local.update { it.copy(modelProviderFilterId = providerId) }
    fun setModelSearch(q: String) = local.update { it.copy(modelSearch = q) }
    fun setModelCapabilityFilter(f: ModelCapabilityFilter) = local.update { it.copy(modelCapabilityFilter = f) }
    fun setManualModelDialog(open: Boolean) = local.update { it.copy(manualModelDialogVisible = open) }

    fun discoverModels(providerId: String) {
        val provider = uiState.value.providers.firstOrNull { it.id == providerId } ?: return
        checkTrustOrRun(provider, "Sync Models (/models)") {
            viewModelScope.launch {
                local.update { it.copy(busyDiscoverProviderId = providerId, errorBanner = null) }
                val outcome = engine.discoverModels(providerId)
                local.update {
                    it.copy(
                        busyDiscoverProviderId = null,
                        statusBanner = if (outcome.ok) outcome.message else null,
                        errorBanner = if (!outcome.ok) outcome.message else null
                    )
                }
            }
        }
    }

    fun saveManualModel(
        providerId: String,
        modelId: String,
        displayName: String,
        category: String,
        contextWindow: Int?,
        maxOutputTokens: Int?,
        supportsStreaming: Boolean?,
        supportsVision: Boolean?,
        supportsAudio: Boolean?,
        supportsTools: Boolean?,
        supportsStructured: Boolean?,
        inputCostPer1M: Double?,
        outputCostPer1M: Double?
    ) {
        val cleanId = modelId.trim()
        if (providerId.isBlank() || cleanId.isEmpty()) {
            local.update { it.copy(errorBanner = "Provider aur Model ID zaroori hain.") }
            return
        }
        viewModelScope.launch {
            repository.saveManualModel(
                CustomModelEntry(
                    id = "$providerId::$cleanId",
                    providerId = providerId,
                    modelId = cleanId,
                    displayName = displayName.trim().ifBlank { cleanId },
                    category = category.trim().ifBlank { "Manual" },
                    contextWindow = contextWindow,
                    maxOutputTokens = maxOutputTokens,
                    supportsStreaming = supportsStreaming,
                    supportsVision = supportsVision,
                    supportsAudio = supportsAudio,
                    supportsTools = supportsTools,
                    supportsStructuredOutput = supportsStructured,
                    capabilitySource = CapabilitySource.DOCUMENTED_MANUAL,
                    inputCostPer1MUsd = inputCostPer1M,
                    outputCostPer1MUsd = outputCostPer1M
                )
            )
            local.update {
                it.copy(
                    manualModelDialogVisible = false,
                    statusBanner = "Model '$cleanId' register ho gaya.",
                    playgroundProviderId = providerId,
                    playgroundModelId = cleanId
                )
            }
        }
    }

    fun deleteModel(recordId: String) {
        viewModelScope.launch {
            repository.deleteModel(recordId)
            local.update { it.copy(statusBanner = "Model removed.") }
        }
    }

    fun testModelAvailability(providerId: String, modelId: String) {
        val provider = uiState.value.providers.firstOrNull { it.id == providerId } ?: return
        checkTrustOrRun(provider, "Test Model Availability") {
            viewModelScope.launch {
                local.update { it.copy(busyTestModelId = "$providerId::$modelId", errorBanner = null) }
                engine.testModelAvailability(providerId, modelId).fold(
                    onSuccess = { lat ->
                        local.update {
                            it.copy(
                                busyTestModelId = null,
                                statusBanner = "$modelId available (${lat}ms)"
                            )
                        }
                    },
                    onFailure = { err ->
                        local.update {
                            it.copy(
                                busyTestModelId = null,
                                errorBanner = "$modelId test fail: ${err.message}"
                            )
                        }
                    }
                )
            }
        }
    }

    // --- Playground ---
    fun openInPlayground(providerId: String, modelId: String? = null) {
        val models = uiState.value.models.filter { it.providerId == providerId }
        val resolvedModel = modelId ?: models.firstOrNull()?.modelId.orEmpty()
        local.update {
            it.copy(
                currentScreen = StudioScreen.PLAYGROUND,
                screenHistory = (it.screenHistory + it.currentScreen).takeLast(12),
                playgroundProviderId = providerId,
                playgroundModelId = resolvedModel
            )
        }
        refreshPlaygroundPreview()
    }

    fun setPlaygroundProvider(providerId: String) {
        val models = uiState.value.models.filter { it.providerId == providerId }
        local.update {
            it.copy(
                playgroundProviderId = providerId,
                playgroundModelId = models.firstOrNull()?.modelId.orEmpty()
            )
        }
        refreshPlaygroundPreview()
    }

    fun setPlaygroundModel(modelId: String) {
        local.update { it.copy(playgroundModelId = modelId) }
        refreshPlaygroundPreview()
    }

    fun setPlaygroundSystemPrompt(text: String) {
        local.update { it.copy(playgroundSystemPrompt = text) }
        refreshPlaygroundPreview()
    }

    fun setPlaygroundPrompt(text: String) {
        local.update { it.copy(playgroundPrompt = text) }
        refreshPlaygroundPreview()
    }

    fun setPlaygroundStopInput(text: String) {
        val list = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        local.update {
            it.copy(
                playgroundStopInput = text,
                playgroundParams = it.playgroundParams.copy(stopSequences = list)
            )
        }
        refreshPlaygroundPreview()
    }

    fun updatePlaygroundParams(transform: (GenerationParams) -> GenerationParams) {
        local.update { it.copy(playgroundParams = transform(it.playgroundParams)) }
        refreshPlaygroundPreview()
    }

    fun setPlaygroundInspectorTab(tab: Int) = local.update { it.copy(playgroundInspectorTab = tab) }

    fun clearPlayground() {
        stopPlaygroundRun()
        local.update {
            it.copy(
                playgroundPrompt = "",
                playgroundStreamingText = "",
                playgroundRawResponse = "",
                playgroundError = null,
                playgroundHttpStatus = null,
                playgroundLatencyMs = 0L,
                playgroundUsage = UniversalTokenUsage()
            )
        }
        refreshPlaygroundPreview()
    }

    fun refreshPlaygroundPreview() {
        val st = uiState.value
        val provider = st.providers.firstOrNull { it.id == st.playgroundProviderId } ?: return
        val preview = engine.buildPreview(
            config = provider,
            modelId = st.playgroundModelId,
            systemInstruction = st.playgroundSystemPrompt,
            history = listOf(LlmMessage("user", st.playgroundPrompt)),
            params = st.playgroundParams,
            stream = st.playgroundParams.streamResponse
        )
        local.update { it.copy(playgroundPreview = preview) }
    }

    fun runPlayground() {
        val st = uiState.value
        val provider = st.providers.firstOrNull { it.id == st.playgroundProviderId }
        if (provider == null) {
            local.update { it.copy(errorBanner = "Pehle Provider Explorer/Builder me provider add karo.") }
            return
        }
        val modelId = st.playgroundModelId.trim()
        if (modelId.isEmpty()) {
            local.update { it.copy(errorBanner = "Model ID select ya type karo.") }
            return
        }
        val prompt = st.playgroundPrompt.trim()
        if (prompt.isEmpty()) {
            local.update { it.copy(errorBanner = "Prompt khaali hai.") }
            return
        }

        checkTrustOrRun(provider, "Execute Playground Request") {
            playgroundJob?.cancel()
            val reqId = UUID.randomUUID().toString().take(12)
            local.update {
                it.copy(
                    playgroundRunning = true,
                    activeRequestId = reqId,
                    playgroundStreamingText = "",
                    playgroundRawResponse = "",
                    playgroundError = null,
                    playgroundHttpStatus = null,
                    playgroundLatencyMs = 0L,
                    playgroundUsage = UniversalTokenUsage(),
                    playgroundInspectorTab = 0,
                    errorBanner = null
                )
            }

            playgroundJob = viewModelScope.launch {
                val sb = StringBuilder()
                engine.streamExecution(
                    providerId = provider.id,
                    modelId = modelId,
                    systemInstruction = st.playgroundSystemPrompt,
                    history = listOf(LlmMessage("user", prompt)),
                    params = st.playgroundParams,
                    savePlaygroundHistory = true,
                    requestId = reqId
                ).collect { ev ->
                    when (ev) {
                        is UniversalStreamEvent.Started -> {
                            local.update { it.copy(playgroundPreview = ev.preview) }
                        }
                        is UniversalStreamEvent.Delta -> {
                            sb.append(ev.text)
                            local.update { it.copy(playgroundStreamingText = sb.toString()) }
                        }
                        is UniversalStreamEvent.UsageUpdate -> {
                            local.update { it.copy(playgroundUsage = ev.usage) }
                        }
                        is UniversalStreamEvent.Completed -> {
                            local.update {
                                it.copy(
                                    playgroundRunning = false,
                                    activeRequestId = null,
                                    playgroundStreamingText = ev.fullText,
                                    playgroundHttpStatus = ev.httpStatus,
                                    playgroundLatencyMs = ev.latencyMs,
                                    playgroundUsage = ev.usage,
                                    playgroundRawResponse = ev.rawResponsePreview
                                )
                            }
                        }
                        is UniversalStreamEvent.Cancelled -> {
                            local.update {
                                it.copy(
                                    playgroundRunning = false,
                                    activeRequestId = null,
                                    playgroundLatencyMs = ev.latencyMs,
                                    playgroundError = "Request stopped."
                                )
                            }
                        }
                        is UniversalStreamEvent.Failed -> {
                            local.update {
                                it.copy(
                                    playgroundRunning = false,
                                    activeRequestId = null,
                                    playgroundHttpStatus = ev.httpStatus,
                                    playgroundLatencyMs = ev.latencyMs,
                                    playgroundError = ev.message,
                                    playgroundRawResponse = ev.rawErrorBody
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun stopPlaygroundRun() {
        local.value.activeRequestId?.let { engine.cancelRequest(it) }
        playgroundJob?.cancel()
        local.update { it.copy(playgroundRunning = false, activeRequestId = null) }
    }

    fun loadPlaygroundHistoryItem(item: PlaygroundHistoryItem) {
        local.update {
            it.copy(
                playgroundProviderId = item.providerId,
                playgroundModelId = item.modelId,
                playgroundSystemPrompt = item.systemInstruction,
                playgroundPrompt = item.prompt,
                playgroundStreamingText = if (item.isError) "" else item.responseText,
                playgroundError = if (item.isError) item.responseText else null,
                playgroundHttpStatus = item.httpStatus,
                playgroundLatencyMs = item.latencyMs,
                playgroundInspectorTab = 0
            )
        }
    }

    // --- Console ---
    fun setConsoleFilter(status: String) = local.update { it.copy(consoleFilter = status) }
    fun selectConsoleLog(log: ConsoleLogItem?) = local.update { it.copy(selectedConsoleLog = log) }
    fun clearConsoleLogs() = viewModelScope.launch { repository.clearConsoleLogs() }
    fun clearUsageRecords() = viewModelScope.launch { repository.clearUsageRecords() }

    fun retryFromConsoleLog(log: ConsoleLogItem) {
        local.update {
            it.copy(
                currentScreen = StudioScreen.PLAYGROUND,
                playgroundProviderId = log.providerId,
                playgroundModelId = log.modelId,
                selectedConsoleLog = null
            )
        }
    }

    // --- Studio Settings ---
    fun setDefaultProviderAndModel(providerId: String, modelId: String) {
        viewModelScope.launch {
            repository.prefsStore.setDefaultProviderAndModel(providerId, modelId)
            local.update { it.copy(statusBanner = "Studio default updated.") }
        }
    }

    fun setLyraRouting(enabled: Boolean, providerId: String? = null, modelId: String? = null) {
        viewModelScope.launch {
            repository.prefsStore.setLyraRouting(enabled, providerId, modelId)
            local.update {
                it.copy(
                    statusBanner = if (enabled) "LYRA Chat, Agents & Coding ab Studio Custom Provider use karengi."
                    else "LYRA built-in Voice Engine / Gemini routing active."
                )
            }
        }
    }

    fun setFallbackToGemini(enabled: Boolean) {
        viewModelScope.launch { repository.prefsStore.setFallbackToGemini(enabled) }
    }

    fun setReducedMotion(enabled: Boolean) {
        viewModelScope.launch { repository.prefsStore.setReducedMotion(enabled) }
    }

    fun setSecurityPolicies(enforceHttps: Boolean, blockPrivateNet: Boolean) {
        viewModelScope.launch { repository.prefsStore.setSecurityPolicies(enforceHttps, blockPrivateNet) }
    }

    fun setUsageLimits(monthlyTokens: Int, dailyRequests: Int) {
        viewModelScope.launch {
            repository.prefsStore.setUsageLimits(monthlyTokens, dailyRequests)
            local.update { it.copy(statusBanner = "Usage warning limits saved.") }
        }
    }

    fun setMidnightTheme(enabled: Boolean) {
        viewModelScope.launch { repository.prefsStore.setStudioDarkMidnightTheme(enabled) }
    }

    fun deleteVaultSecret(providerId: String) {
        viewModelScope.launch {
            repository.vault.deleteSecret(providerId)
            local.update { it.copy(statusBanner = "Encrypted secret cleared from Studio Vault.") }
        }
    }

    suspend fun buildSafeExportJson(): String = repository.exportSafeBundleJson()
    suspend fun buildRedactedDiagnosticsJson(): String = repository.exportRedactedDiagnosticsJson()

    fun importSafeBundleJson(rawJson: String) {
        viewModelScope.launch {
            repository.importSafeBundleJson(rawJson).fold(
                onSuccess = { count ->
                    local.update {
                        it.copy(
                            statusBanner = "$count providers safely import ho gaye (keys aapko Vault me add karni hongi).",
                            errorBanner = null
                        )
                    }
                },
                onFailure = { err ->
                    local.update { it.copy(errorBanner = "Import failed: ${err.message}") }
                }
            )
        }
    }
}
