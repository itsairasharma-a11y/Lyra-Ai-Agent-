package com.lyra.ai.ui.screens.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.llm.GeminiClient
import com.lyra.ai.core.llm.LlmProvider
import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.core.shizuku.GrantStepResult
import com.lyra.ai.core.shizuku.ShizukuBridge
import com.lyra.ai.core.shizuku.ShizukuStatus
import com.lyra.ai.core.termux.TermuxBridge
import com.lyra.ai.core.termux.TermuxStatusCheck
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

import com.lyra.ai.core.data.LyraLanguage
import com.lyra.ai.core.data.VoiceStylePreset
import com.lyra.ai.core.voice.GeminiLiveClient

data class NarrationVoiceConfig(
    val liveVoiceModelId: String = GeminiLiveClient.DEFAULT_LIVE_MODEL,
    val voiceName: String = "Aoede",
    val voiceStyle: VoiceStylePreset = VoiceStylePreset.SOFT,
    val speakingSpeed: Float = 1.0f,
    val affectiveVoice: Boolean = true,
    val language: LyraLanguage = LyraLanguage.HINGLISH
)

data class OnboardingUiState(
    val currentPage: Int = 0,
    val orbBurst: Boolean = false,
    val narrationMuted: Boolean = false,
    val userName: String = "",
    val apiKeyInput: String = "",
    val savedKeyMasked: String? = null,
    val selectedModelId: String = GeminiClient.DEFAULT_MODEL,
    val narrationVoice: NarrationVoiceConfig = NarrationVoiceConfig(),
    val isTestingKey: Boolean = false,
    val keyTestPassed: Boolean = false,
    val keyTestMessage: String? = null,
    val shizukuStatus: ShizukuStatus = ShizukuStatus(false, false, false),
    val isGrantingShizuku: Boolean = false,
    val shizukuGrantResults: List<GrantStepResult> = emptyList(),
    val termuxStatus: TermuxStatusCheck = TermuxStatusCheck(false, false, false),
    val isTestingTermux: Boolean = false
)

class OnboardingViewModel(
    private val prefsRepo: PreferencesRepository,
    private val apiKeyStore: ApiKeyStore,
    private val llmProvider: LlmProvider,
    val shizukuBridge: ShizukuBridge,
    val termuxBridge: TermuxBridge
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        OnboardingUiState(
            savedKeyMasked = apiKeyStore.getMaskedGeminiKey(),
            shizukuStatus = shizukuBridge.getStatus(),
            termuxStatus = termuxBridge.getStatusCheck()
        )
    )
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val prefs = prefsRepo.getSnapshot()
            _uiState.update {
                it.copy(
                    currentPage = if (prefs.onboardingCompleted) 0 else prefs.onboardingLastPage.coerceIn(0, TOTAL_PAGES - 1),
                    narrationMuted = prefs.narrationMuted,
                    userName = prefs.userName,
                    selectedModelId = GeminiClient.normalizeGeminiModel(prefs.selectedModelId),
                    savedKeyMasked = apiKeyStore.getMaskedGeminiKey(),
                    narrationVoice = NarrationVoiceConfig(
                        liveVoiceModelId = prefs.liveVoiceModelId,
                        voiceName = prefs.voiceName,
                        voiceStyle = prefs.voiceStyle,
                        speakingSpeed = prefs.speakingSpeed,
                        affectiveVoice = prefs.affectiveVoice,
                        language = prefs.language
                    )
                )
            }
        }
    }

    suspend fun getGeminiKeyForNarration(): String = apiKeyStore.getGeminiKey().orEmpty()

    fun triggerOrbBurst() {
        _uiState.update { it.copy(orbBurst = true) }
    }

    fun setPage(page: Int) {
        val clamped = page.coerceIn(0, TOTAL_PAGES - 1)
        _uiState.update { it.copy(currentPage = clamped) }
        viewModelScope.launch { prefsRepo.setOnboardingLastPage(clamped) }
    }

    fun toggleMuteNarration() {
        val newMuted = !_uiState.value.narrationMuted
        _uiState.update { it.copy(narrationMuted = newMuted) }
        viewModelScope.launch { prefsRepo.setNarrationMuted(newMuted) }
    }

    fun updateApiKeyInput(value: String) {
        _uiState.update { it.copy(apiKeyInput = value, keyTestPassed = false, keyTestMessage = null) }
    }

    fun updateUserName(name: String) {
        _uiState.update { it.copy(userName = name) }
        viewModelScope.launch { prefsRepo.setUserName(name) }
    }

    fun testAndValidateKey() {
        val key = _uiState.value.apiKeyInput.trim()
        if (key.isEmpty()) {
            _uiState.update { it.copy(keyTestPassed = false, keyTestMessage = "Pehle apni Gemini API key daalo.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingKey = true, keyTestMessage = "Testing connection...") }
            val result = llmProvider.testConnection(key, GeminiClient.normalizeGeminiModel(_uiState.value.selectedModelId))
            if (result.ok) {
                apiKeyStore.saveGeminiKeyResult(key).fold(
                    onSuccess = { masked ->
                        _uiState.update {
                            it.copy(
                                isTestingKey = false,
                                keyTestPassed = true,
                                keyTestMessage = "${result.message} · Saved ($masked)",
                                savedKeyMasked = masked.ifBlank { null }
                            )
                        }
                    },
                    onFailure = { err ->
                        _uiState.update {
                            it.copy(
                                isTestingKey = false,
                                keyTestPassed = false,
                                keyTestMessage = err.message ?: "Key save nahi ho paayi."
                            )
                        }
                    }
                )
            } else {
                _uiState.update {
                    it.copy(isTestingKey = false, keyTestPassed = false, keyTestMessage = result.message)
                }
            }
        }
    }

    fun saveKeyAndProceed() {
        val state = _uiState.value
        val key = state.apiKeyInput.trim()
        if (key.isEmpty()) {
            if (state.savedKeyMasked != null) {
                setPage(2)
            } else {
                _uiState.update { it.copy(keyTestPassed = false, keyTestMessage = "Pehle apni Gemini API key daalo.") }
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingKey = true, keyTestMessage = "Key save ho rahi hai...") }
            apiKeyStore.saveGeminiKeyResult(key).fold(
                onSuccess = { masked ->
                    _uiState.update {
                        it.copy(
                            isTestingKey = false,
                            keyTestPassed = true,
                            savedKeyMasked = masked.ifBlank { null },
                            keyTestMessage = "Gemini key save ho gayi ($masked)!"
                        )
                    }
                    setPage(2)
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isTestingKey = false,
                            keyTestPassed = false,
                            keyTestMessage = err.message ?: "Key save nahi ho paayi. Dobara try karo."
                        )
                    }
                }
            )
        }
    }

    fun refreshShizukuStatus() {
        _uiState.update { it.copy(shizukuStatus = shizukuBridge.getStatus()) }
    }

    fun runShizukuGrantAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(isGrantingShizuku = true, shizukuGrantResults = emptyList()) }
            val results = shizukuBridge.grantAllPermissions()
            _uiState.update {
                it.copy(
                    isGrantingShizuku = false,
                    shizukuGrantResults = results,
                    shizukuStatus = shizukuBridge.getStatus()
                )
            }
        }
    }

    fun refreshTermuxStatus() {
        _uiState.update { it.copy(termuxStatus = termuxBridge.getStatusCheck(it.termuxStatus.lastSelfTest)) }
    }

    fun runTermuxSelfTest() {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingTermux = true) }
            val res = termuxBridge.selfTest()
            _uiState.update {
                it.copy(isTestingTermux = false, termuxStatus = termuxBridge.getStatusCheck(res))
            }
        }
    }

    fun skipOnboarding(onDone: () -> Unit) {
        viewModelScope.launch {
            prefsRepo.setOnboardingCompleted(true)
            onDone()
        }
    }

    fun completeOnboarding(onDone: () -> Unit) {
        viewModelScope.launch {
            val trimmedName = _uiState.value.userName.trim()
            if (trimmedName.isNotEmpty()) prefsRepo.setUserName(trimmedName)
            prefsRepo.setOnboardingCompleted(true)
            prefsRepo.setOnboardingLastPage(0)
            onDone()
        }
    }

    companion object {
        const val TOTAL_PAGES = 6
    }
}
