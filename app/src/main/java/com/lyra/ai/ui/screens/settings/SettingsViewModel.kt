package com.lyra.ai.ui.screens.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.ai.core.data.ChatRepository
import com.lyra.ai.core.data.LyraLanguage
import com.lyra.ai.core.data.PauseAfterSpeak
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.ScreenBackend
import com.lyra.ai.core.data.TypingSpeed
import com.lyra.ai.core.data.UserPrefs
import com.lyra.ai.core.data.VoicePreset
import com.lyra.ai.core.data.VoiceStylePreset
import com.lyra.ai.core.llm.LlmModelInfo
import com.lyra.ai.core.llm.LlmProviderType
import com.lyra.ai.core.llm.LlmRouter
import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.core.voice.GeminiLiveClient
import com.lyra.ai.core.voice.VoiceDiagnosticsLog
import com.lyra.ai.core.wakeword.WakeWordEngine
import com.lyra.ai.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val prefs: UserPrefs = UserPrefs(),
    val maskedKey: String? = null,
    val statusMessage: String? = null,
    val isBusy: Boolean = false,
    val keyTestOk: Boolean? = null,
    val availableModels: List<LlmModelInfo> = emptyList(),
    val showModelsDialog: Boolean = false,
    val isLiveModelsDialog: Boolean = false,
    val wakeWordEngineName: String = "",
    val wakeWordReady: Boolean = false,
    val wakeWordStatus: String = "",
    val liveWsTestOk: Boolean? = null,
    val liveWsStatus: String? = null,
    val isTestingLiveWs: Boolean = false
)

class SettingsViewModel(
    private val prefsRepo: PreferencesRepository,
    private val apiKeyStore: ApiKeyStore,
    private val chatRepo: ChatRepository,
    private val llmRouter: LlmRouter,
    private val wakeWordEngine: WakeWordEngine
) : ViewModel() {

    private val local = MutableStateFlow(SettingsUiState())

    val uiState: StateFlow<SettingsUiState> = combine(
        prefsRepo.prefsFlow,
        local,
        apiKeyStore.keyVersion
    ) { prefs, localState, _ ->
        localState.copy(
            prefs = prefs,
            maskedKey = apiKeyStore.getMaskedProviderKey(prefs.activeProvider.name),
            wakeWordEngineName = wakeWordEngine.engineName,
            wakeWordReady = wakeWordEngine.isReady,
            wakeWordStatus = wakeWordEngine.statusMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SettingsUiState(
            maskedKey = apiKeyStore.getMaskedGeminiKey(),
            wakeWordEngineName = wakeWordEngine.engineName,
            wakeWordReady = wakeWordEngine.isReady,
            wakeWordStatus = wakeWordEngine.statusMessage
        )
    )

    fun setUserName(name: String) = viewModelScope.launch { prefsRepo.setUserName(name) }
    fun setPreferredMusicApp(pkgOrName: String) = viewModelScope.launch { prefsRepo.setPreferredMusicApp(pkgOrName) }
    fun setLanguage(lang: LyraLanguage) = viewModelScope.launch { prefsRepo.setLanguage(lang) }
    fun setPersona(persona: String) = viewModelScope.launch { prefsRepo.setPersona(persona) }
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    fun setVoicePreset(preset: VoicePreset) = viewModelScope.launch {
        prefsRepo.setVoicePreset(preset)
        val recommendedStyle = when (preset) {
            VoicePreset.SWIFT -> VoiceStylePreset.SMART
            VoicePreset.SOUL -> VoiceStylePreset.SOFT
            VoicePreset.MIND -> VoiceStylePreset.SMART
        }
        prefsRepo.setVoiceStyle(recommendedStyle)
    }
    fun setLiveVoiceModelId(modelId: String) = viewModelScope.launch {
        prefsRepo.setLiveVoiceModelId(modelId)
        val label = GeminiLiveClient.LIVE_VOICE_MODELS.firstOrNull { it.id == modelId }?.label ?: modelId
        local.update { it.copy(statusMessage = "Live voice model set: $label", keyTestOk = true) }
    }
    fun setVoiceName(name: String) = viewModelScope.launch { prefsRepo.setVoiceName(name) }
    fun setVoiceStyle(style: VoiceStylePreset) = viewModelScope.launch { prefsRepo.setVoiceStyle(style) }
    fun setPauseAfterSpeak(pause: PauseAfterSpeak) = viewModelScope.launch { prefsRepo.setPauseAfterSpeak(pause) }
    fun setWakeWordSensitivity(value: Float) = viewModelScope.launch {
        val clamped = value.coerceIn(0.15f, 0.60f)
        prefsRepo.setWakeWordSensitivity(clamped)
        wakeWordEngine.setSensitivity(clamped)
    }
    fun setSpeakingSpeed(speed: Float) = viewModelScope.launch {
        prefsRepo.setSpeakingSpeed(speed.coerceIn(0.7f, 1.4f))
    }
    fun setManualMicMode(enabled: Boolean) = viewModelScope.launch {
        prefsRepo.setManualMicMode(enabled)
        VoiceDiagnosticsLog.info("Settings", "Manual mic / PTT mode = $enabled")
    }
    fun setWakePhrases(phrases: String) = viewModelScope.launch {
        prefsRepo.setWakePhrases(phrases)
        wakeWordEngine.setKeywords(phrases)
        local.update { it.copy(statusMessage = "Wake phrases saved.", keyTestOk = true) }
    }
    fun verifyWakeModel() = viewModelScope.launch {
        wakeWordEngine.refreshStatus()
        local.update {
            it.copy(
                wakeWordReady = wakeWordEngine.isReady,
                wakeWordStatus = wakeWordEngine.statusMessage,
                statusMessage = wakeWordEngine.statusMessage,
                keyTestOk = wakeWordEngine.isReady
            )
        }
        VoiceDiagnosticsLog.info("WakeWord", "Verify: ready=${wakeWordEngine.isReady} | ${wakeWordEngine.statusMessage}")
    }
    fun clearVoiceDiagnostics() {
        VoiceDiagnosticsLog.clear()
    }
    suspend fun getGeminiKeyForPreview(): String = apiKeyStore.getGeminiKey().orEmpty()
    fun markOverlayTipShown() = viewModelScope.launch { prefsRepo.setOverlayTipShown(true) }
    fun setAffectiveVoice(enabled: Boolean) = viewModelScope.launch { prefsRepo.setAffectiveVoice(enabled) }
    fun setThinkingMode(enabled: Boolean) = viewModelScope.launch { prefsRepo.setThinkingMode(enabled) }
    fun setCustomBaseUrl(url: String) = viewModelScope.launch { prefsRepo.setCustomBaseUrl(url) }
    fun setToolCategoryEnabled(cat: String, enabled: Boolean) =
        viewModelScope.launch { prefsRepo.setToolCategoryEnabled(cat, enabled) }
    fun setScreenBackend(backend: ScreenBackend) =
        viewModelScope.launch { prefsRepo.setScreenBackend(backend) }
    fun setRealisticTypingEnabled(enabled: Boolean) =
        viewModelScope.launch { prefsRepo.setRealisticTypingEnabled(enabled) }
    fun setTypingSpeed(speed: TypingSpeed) =
        viewModelScope.launch { prefsRepo.setTypingSpeed(speed) }
    fun setRealisticTypingForCoding(enabled: Boolean) =
        viewModelScope.launch { prefsRepo.setRealisticTypingForCoding(enabled) }
    fun setRealisticTypingPackages(csv: String) =
        viewModelScope.launch {
            prefsRepo.setRealisticTypingPackages(csv)
            local.update { it.copy(statusMessage = "Typing editor allowlist save ho gayi.", keyTestOk = true) }
        }
    fun clearTypingApprovedPackages() =
        viewModelScope.launch {
            prefsRepo.clearTypingApprovedPackages()
            local.update { it.copy(statusMessage = "Approved typing apps clear ho gayi.", keyTestOk = true) }
        }
    fun setTrustWorkspaceCommands(enabled: Boolean) =
        viewModelScope.launch { prefsRepo.setTrustWorkspaceCommands(enabled) }
    fun setShizukuFreeFormShell(enabled: Boolean) =
        viewModelScope.launch { prefsRepo.setShizukuFreeFormShell(enabled) }

    fun setActiveProvider(type: LlmProviderType) {
        viewModelScope.launch {
            prefsRepo.setActiveProvider(type)
            local.update {
                it.copy(
                    maskedKey = apiKeyStore.getMaskedProviderKey(type.name),
                    statusMessage = null,
                    keyTestOk = null
                )
            }
        }
    }

    fun setModelForActiveProvider(modelId: String) {
        viewModelScope.launch {
            val active = prefsRepo.getSnapshot().activeProvider
            prefsRepo.setModelForProvider(active, modelId)
            local.update {
                it.copy(statusMessage = "${active.label} model set: ${modelId.trim()}", keyTestOk = true)
            }
        }
    }

    fun clearStatus() = local.update { it.copy(statusMessage = null, keyTestOk = null) }
    fun dismissModelsDialog() = local.update { it.copy(showModelsDialog = false) }

    fun saveActiveProviderKey(rawKey: String, onSaved: (() -> Unit)? = null) {
        val clean = rawKey.trim()
        if (clean.isEmpty()) {
            local.update { it.copy(statusMessage = "API key khaali nahi ho sakti.", keyTestOk = false) }
            return
        }
        viewModelScope.launch {
            local.update { it.copy(isBusy = true, statusMessage = "Key encrypt karke save ho rahi hai...", keyTestOk = null) }
            val active = prefsRepo.getSnapshot().activeProvider
            apiKeyStore.saveProviderKeyResult(active.name, clean).fold(
                onSuccess = { masked ->
                    local.update {
                        it.copy(
                            isBusy = false,
                            maskedKey = masked.ifBlank { null },
                            statusMessage = "${active.label} key successfully save ho gayi ($masked).",
                            keyTestOk = true
                        )
                    }
                    onSaved?.invoke()
                },
                onFailure = { err ->
                    local.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = err.message ?: "${active.label} key save nahi ho paayi. Dobara try karo.",
                            keyTestOk = false
                        )
                    }
                }
            )
        }
    }

    fun testConnection(rawKeyOverride: String? = null, modelOverride: String? = null, baseUrlOverride: String? = null) {
        viewModelScope.launch {
            val prefs = prefsRepo.getSnapshot()
            val active = prefs.activeProvider
            val keyToUse = rawKeyOverride?.trim()?.takeIf { it.isNotEmpty() }
                ?: apiKeyStore.getProviderKey(active.name).orEmpty()
            val modelToUse = modelOverride?.trim()?.takeIf { it.isNotEmpty() } ?: prefs.modelFor(active)
            val baseUrl = baseUrlOverride?.trim()?.takeIf { it.isNotEmpty() } ?: prefs.customBaseUrl

            local.update { it.copy(isBusy = true, statusMessage = "Testing ${active.label}...", keyTestOk = null) }
            val result = llmRouter.providerFor(active, baseUrl).testConnection(keyToUse, modelToUse)
            local.update {
                it.copy(
                    isBusy = false,
                    statusMessage = result.message,
                    keyTestOk = result.ok
                )
            }
        }
    }

    fun fetchModels(baseUrlOverride: String? = null) {
        viewModelScope.launch {
            val prefs = prefsRepo.getSnapshot()
            val active = prefs.activeProvider
            val key = apiKeyStore.getProviderKey(active.name).orEmpty()
            if (key.isEmpty()) {
                local.update { it.copy(statusMessage = "Pehle ${active.label} API key save karo.", keyTestOk = false) }
                return@launch
            }
            val baseUrl = baseUrlOverride?.trim()?.takeIf { it.isNotEmpty() } ?: prefs.customBaseUrl
            local.update { it.copy(isBusy = true, statusMessage = "Models list fetch ho rahi hai...") }
            llmRouter.providerFor(active, baseUrl).listModels(key).fold(
                onSuccess = { models ->
                    val merged = if (active == LlmProviderType.GEMINI) {
                        (models + com.lyra.ai.core.llm.GeminiClient.GEMINI_3_MODELS)
                            .distinctBy { it.id.lowercase() }
                    } else {
                        models
                    }
                    local.update {
                        it.copy(
                            isBusy = false,
                            availableModels = merged,
                            showModelsDialog = true,
                            isLiveModelsDialog = false,
                            statusMessage = if (merged.isEmpty()) "Koi model nahi mila." else null
                        )
                    }
                },
                onFailure = { err ->
                    local.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = err.message ?: "Models list load nahi hui.",
                            keyTestOk = false
                        )
                    }
                }
            )
        }
    }

    fun fetchLiveModels() {
        viewModelScope.launch {
            val key = apiKeyStore.getGeminiKey().orEmpty()
            if (key.isEmpty()) {
                local.update { it.copy(statusMessage = "Pehle Google Gemini API key save karo.", keyTestOk = false) }
                return@launch
            }
            local.update { it.copy(isBusy = true, statusMessage = "Live voice models fetch ho rahe hain...") }
            GeminiLiveClient().listLiveModels(key).fold(
                onSuccess = { ids ->
                    val curated = GeminiLiveClient.LIVE_VOICE_MODELS
                        .filter { it.id != GeminiLiveClient.AUTO_LIVE_MODEL }
                        .map { LlmModelInfo(id = it.id, displayName = "${it.label} · ${it.subtitle}") }
                    val liveItems = ids.map { id ->
                        val known = GeminiLiveClient.LIVE_VOICE_MODELS.firstOrNull { it.id.equals(id, ignoreCase = true) }
                        LlmModelInfo(
                            id = id,
                            displayName = known?.let { "${it.label} · ${it.subtitle}" } ?: id
                        )
                    }
                    val merged = (liveItems + curated).distinctBy { it.id.lowercase() }
                    local.update {
                        it.copy(
                            isBusy = false,
                            availableModels = merged,
                            showModelsDialog = true,
                            isLiveModelsDialog = true,
                            statusMessage = if (ids.isEmpty()) {
                                "Account REST list me live tag nahi dikha — 'Test Live WS' tap karo, app auto-probe karke working Live model connect kar legi."
                            } else {
                                "${ids.size} live models mile."
                            }
                        )
                    }
                },
                onFailure = { err ->
                    local.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = err.message ?: "Live models fetch nahi hue.",
                            keyTestOk = false
                        )
                    }
                }
            )
        }
    }

    fun testLiveWebSocket() {
        viewModelScope.launch {
            val prefs = prefsRepo.getSnapshot()
            val key = apiKeyStore.getGeminiKey().orEmpty()
            if (key.isEmpty()) {
                local.update {
                    it.copy(
                        isTestingLiveWs = false,
                        liveWsTestOk = false,
                        liveWsStatus = "Google Gemini API key missing hai."
                    )
                }
                return@launch
            }
            local.update {
                it.copy(
                    isTestingLiveWs = true,
                    liveWsTestOk = null,
                    liveWsStatus = "Live WebSocket handshake test chal raha hai..."
                )
            }
            GeminiLiveClient().testLiveConnection(
                apiKey = key,
                preferredModelId = prefs.liveVoiceModelId,
                voiceName = prefs.voiceName,
                affectiveVoice = prefs.affectiveVoice
            ).fold(
                onSuccess = { msg ->
                    local.update {
                        it.copy(
                            isTestingLiveWs = false,
                            liveWsTestOk = true,
                            liveWsStatus = msg
                        )
                    }
                },
                onFailure = { err ->
                    local.update {
                        it.copy(
                            isTestingLiveWs = false,
                            liveWsTestOk = false,
                            liveWsStatus = err.message ?: "Live WebSocket connect nahi hua."
                        )
                    }
                }
            )
        }
    }

    fun exportBackup(context: Context, uri: Uri) {
        viewModelScope.launch {
            local.update { it.copy(isBusy = true, statusMessage = "Backup export ho raha hai...") }
            runCatching {
                val json = chatRepo.exportBackupJson()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("File open nahi ho paayi.")
                }
            }.fold(
                onSuccess = {
                    local.update { it.copy(isBusy = false, statusMessage = "Backup successfully export ho gaya.", keyTestOk = true) }
                },
                onFailure = { err ->
                    local.update { it.copy(isBusy = false, statusMessage = err.message ?: "Export fail hua.", keyTestOk = false) }
                }
            )
        }
    }

    fun importBackup(context: Context, uri: Uri) {
        viewModelScope.launch {
            local.update { it.copy(isBusy = true, statusMessage = "Backup import ho raha hai...") }
            runCatching {
                val json = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() } ?: error("File padh nahi paaye.")
                }
                chatRepo.importBackupJson(json)
            }.fold(
                onSuccess = { (msgs, mems) ->
                    local.update {
                        it.copy(
                            isBusy = false,
                            statusMessage = "Restore done: $msgs messages aur $mems memories imported.",
                            keyTestOk = true
                        )
                    }
                },
                onFailure = { err ->
                    local.update { it.copy(isBusy = false, statusMessage = err.message ?: "Invalid backup file.", keyTestOk = false) }
                }
            )
        }
    }

    fun reopenSetupWizard(onOpenOnboarding: () -> Unit) {
        viewModelScope.launch {
            prefsRepo.setOnboardingCompleted(false)
            prefsRepo.setOnboardingLastPage(0)
            onOpenOnboarding()
        }
    }
}
