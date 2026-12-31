package com.lyra.ai.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lyra.ai.core.llm.GeminiClient
import com.lyra.ai.core.llm.LlmProviderType
import com.lyra.ai.core.update.UpdateConfig
import com.lyra.ai.core.update.UpdateSourceMode
import com.lyra.ai.core.voice.GeminiLiveClient
import com.lyra.ai.ui.theme.LyraAccentTheme
import com.lyra.ai.ui.theme.LyraBackgroundStyle
import com.lyra.ai.ui.theme.LyraCornerStyle
import com.lyra.ai.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.util.Calendar

private val Context.lyraDataStore: DataStore<Preferences> by preferencesDataStore(name = "lyra_prefs")

enum class LyraLanguage(val label: String, val instruction: String) {
    HINGLISH("Hinglish", "Reply naturally in warm Hinglish (Hindi words written in Roman script mixed with simple English)."),
    HINDI("Hindi", "Reply naturally in warm, clear Hindi using Devanagari script."),
    ENGLISH("English", "Reply naturally in warm, clear English.")
}

enum class VoicePreset(
    val title: String,
    val subtitle: String,
    val badge: String?,
    val stylePrompt: String,
    val recommendedLiveModel: String,
    val shortModelLabel: String
) {
    SWIFT(
        title = "LYRA Swift",
        subtitle = "Sabse tez",
        badge = null,
        stylePrompt = "Keep answers crisp, helpful, and concise.",
        recommendedLiveModel = "gemini-3.1-flash-live-preview",
        shortModelLabel = "3.1 Flash Live"
    ),
    SOUL(
        title = "LYRA Soul",
        subtitle = "Asli emotions",
        badge = "POPULAR",
        stylePrompt = "Be warm, expressive, empathetic, and human-like.",
        recommendedLiveModel = "gemini-live-1",
        shortModelLabel = "Live 1 GA"
    ),
    MIND(
        title = "LYRA Mind",
        subtitle = "Tez dimaag",
        badge = null,
        stylePrompt = "Think step by step, be analytical, thorough, and structured.",
        recommendedLiveModel = "gemini-3.8-live",
        shortModelLabel = "3.8 Live"
    )
}

enum class PauseAfterSpeak(val label: String, val silenceMs: Long) {
    AUTO("Auto", 700L),
    FAST("Fast", 480L),
    PATIENT("Sabar wala", 1400L),
    OFF("Off", 0L)
}

enum class VoiceStylePreset(val label: String, val prompt: String) {
    CUTE("Cute", "Speak in a cheerful, playful, upbeat friendly tone."),
    SOFT("Soft", "Speak gently, calmly, and soothingly."),
    SMART("Smart", "Speak clearly, confidently, and concisely like an expert.")
}

enum class ScreenBackend(val label: String) {
    AUTO("Auto (Accessibility → Shizuku)"),
    ACCESSIBILITY("Accessibility"),
    SHIZUKU("Shizuku")
}

enum class TypingSpeed(val label: String, val minDelayMs: Long, val maxDelayMs: Long) {
    SLOW("Dheere", 95L, 210L),
    NORMAL("Normal", 40L, 120L),
    FAST("Tez", 15L, 48L)
}

data class UserPrefs(
    val userName: String = "",
    val language: LyraLanguage = LyraLanguage.HINGLISH,
    val persona: String = "You are LYRA, a helpful, warm, loyal native Android AI assistant created for the user. Never pretend to be a chatbot; speak like a capable personal assistant.",
    val themeMode: ThemeMode = ThemeMode.DARK,
    val accentTheme: LyraAccentTheme = LyraAccentTheme.AURORA,
    val backgroundStyle: LyraBackgroundStyle = LyraBackgroundStyle.AURORA_GLOW,
    val cardCornerStyle: LyraCornerStyle = LyraCornerStyle.ROUNDED,
    val vividGlowEnabled: Boolean = true,
    val onboardingCompleted: Boolean = false,
    val onboardingLastPage: Int = 0,
    val narrationMuted: Boolean = false,
    val activeProvider: LlmProviderType = LlmProviderType.GEMINI,
    val customBaseUrl: String = "",
    val selectedModelId: String = GeminiClient.DEFAULT_MODEL,
    val providerModels: Map<String, String> = emptyMap(),
    val enabledToolCategories: Set<String> = DEFAULT_ENABLED_CATEGORIES,
    val voicePreset: VoicePreset = VoicePreset.SOUL,
    val liveVoiceModelId: String = VoicePreset.SOUL.recommendedLiveModel,
    val liveModelManualOverride: Boolean = false,
    val voiceName: String = "Aoede",
    val voiceStyle: VoiceStylePreset = VoiceStylePreset.SOFT,
    val pauseAfterSpeak: PauseAfterSpeak = PauseAfterSpeak.AUTO,
    val wakeWordSensitivity: Float = 0.35f,
    val speakingSpeed: Float = 1.0f,
    val manualMicMode: Boolean = false,
    val wakePhrases: String = "HEY LYRA, HELLO LYRA, WAKE UP LYRA, LYRA",
    val overlayTipShown: Boolean = false,
    val autoRememberAfterChat: Boolean = true,
    val preferredMusicApp: String = "",
    val journalReminderEnabled: Boolean = false,
    val journalReminderTime: String = "21:00",
    val touchGuardArmed: Boolean = false,
    val touchGuardIntroSeen: Boolean = false,
    val screenBackend: ScreenBackend = ScreenBackend.AUTO,
    val realisticTypingEnabled: Boolean = true,
    val typingSpeed: TypingSpeed = TypingSpeed.NORMAL,
    val realisticTypingForCoding: Boolean = false,
    val realisticTypingPackages: String = DEFAULT_TYPING_PACKAGES,
    val typingApprovedPackages: Set<String> = emptySet(),
    val trustWorkspaceCommands: Boolean = false,
    val shizukuFreeFormShell: Boolean = false,
    val affectiveVoice: Boolean = true,
    val thinkingMode: Boolean = false,
    val moodLabel: String = "Shaant",
    val moodNote: String = "Baat karne ke liye taiyaar",
    val usageToday: Int = 0,
    val usageWeek: Int = 0,
    val lastUsageDayKey: String = "",
    val lastUsageWeekKey: String = "",
    val lastUpdatedAt: Long = 0L
) {
    fun effectiveLiveModelId(): String =
        if (liveModelManualOverride && liveVoiceModelId.isNotBlank()) liveVoiceModelId
        else voicePreset.recommendedLiveModel

    fun modelFor(type: LlmProviderType): String {
        if (type == LlmProviderType.GEMINI) {
            val saved = providerModels[type.name]?.takeIf { it.isNotBlank() } ?: selectedModelId
            return GeminiClient.normalizeGeminiModel(saved)
        }
        return providerModels[type.name]?.takeIf { it.isNotBlank() } ?: type.defaultModel
    }

    fun typingPackageSet(): Set<String> = realisticTypingPackages
        .split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()

    companion object {
        val DEFAULT_ENABLED_CATEGORIES = setOf(
            "CORE",
            "SYSTEM",
            "COMMUNICATION",
            "MEMORY",
            "TERMUX",
            "EXTERNAL_AI",
            "PRODUCTIVITY",
            "DEVICE_CONTROLS"
        )
        const val DEFAULT_TYPING_PACKAGES =
            "com.google.android.keep,com.google.android.apps.docs.editors.docs,com.samsung.android.app.notes,com.termux,net.gsantner.markor,com.foxdebug.acode"
    }
}

class PreferencesRepository(private val context: Context) {

    val prefsFlow: Flow<UserPrefs> = context.lyraDataStore.data.map { p ->
        val provider = LlmProviderType.entries.firstOrNull { it.name == p[KEY_ACTIVE_PROVIDER] }
            ?: LlmProviderType.GEMINI
        val rawModelsMap = parseModelsJson(p[KEY_PROVIDER_MODELS_JSON])
        val legacyGeminiModel = GeminiClient.normalizeGeminiModel(p[KEY_MODEL_ID])
        val modelsMap = rawModelsMap.toMutableMap().apply {
            val geminiEntry = this[LlmProviderType.GEMINI.name]
            if (geminiEntry != null) {
                this[LlmProviderType.GEMINI.name] = GeminiClient.normalizeGeminiModel(geminiEntry)
            }
        }

        val preset = VoicePreset.entries.firstOrNull { it.name == p[KEY_VOICE_PRESET] } ?: VoicePreset.SOUL
        val manualOverride = p[KEY_LIVE_MODEL_MANUAL_OVERRIDE] ?: false
        val savedLiveModel = p[KEY_LIVE_VOICE_MODEL]?.takeIf { it.isNotBlank() } ?: preset.recommendedLiveModel
        val savedPause = PauseAfterSpeak.entries.firstOrNull { it.name == p[KEY_PAUSE_AFTER_SPEAK] } ?: PauseAfterSpeak.AUTO
        val migratedPause = if (savedPause == PauseAfterSpeak.OFF) PauseAfterSpeak.AUTO else savedPause

        UserPrefs(
            userName = p[KEY_USER_NAME] ?: "",
            language = LyraLanguage.entries.firstOrNull { it.name == p[KEY_LANGUAGE] } ?: LyraLanguage.HINGLISH,
            persona = p[KEY_PERSONA] ?: UserPrefs().persona,
            themeMode = ThemeMode.entries.firstOrNull { it.name == p[KEY_THEME_MODE] } ?: ThemeMode.DARK,
            accentTheme = LyraAccentTheme.entries.firstOrNull { it.name == p[KEY_ACCENT_THEME] } ?: LyraAccentTheme.AURORA,
            backgroundStyle = LyraBackgroundStyle.entries.firstOrNull { it.name == p[KEY_BG_STYLE] } ?: LyraBackgroundStyle.AURORA_GLOW,
            cardCornerStyle = LyraCornerStyle.entries.firstOrNull { it.name == p[KEY_CORNER_STYLE] } ?: LyraCornerStyle.ROUNDED,
            vividGlowEnabled = p[KEY_VIVID_GLOW] ?: true,
            onboardingCompleted = p[KEY_ONBOARDING_DONE] ?: false,
            onboardingLastPage = p[KEY_ONBOARDING_PAGE] ?: 0,
            narrationMuted = p[KEY_NARRATION_MUTED] ?: false,
            activeProvider = provider,
            customBaseUrl = p[KEY_CUSTOM_BASE_URL] ?: "",
            selectedModelId = legacyGeminiModel,
            providerModels = modelsMap,
            enabledToolCategories = p[KEY_ENABLED_TOOL_CATEGORIES] ?: UserPrefs.DEFAULT_ENABLED_CATEGORIES,
            voicePreset = preset,
            liveVoiceModelId = if (manualOverride) savedLiveModel else preset.recommendedLiveModel,
            liveModelManualOverride = manualOverride,
            voiceName = p[KEY_VOICE_NAME] ?: "Aoede",
            voiceStyle = VoiceStylePreset.entries.firstOrNull { it.name == p[KEY_VOICE_STYLE] } ?: VoiceStylePreset.SOFT,
            pauseAfterSpeak = migratedPause,
            wakeWordSensitivity = p[KEY_WAKE_SENSITIVITY] ?: 0.35f,
            speakingSpeed = (p[KEY_SPEAKING_SPEED] ?: 1.0f).coerceIn(0.7f, 1.4f),
            manualMicMode = p[KEY_MANUAL_MIC_MODE] ?: false,
            wakePhrases = p[KEY_WAKE_PHRASES]?.takeIf { it.isNotBlank() } ?: UserPrefs().wakePhrases,
            overlayTipShown = p[KEY_OVERLAY_TIP_SHOWN] ?: false,
            autoRememberAfterChat = p[KEY_AUTO_REMEMBER] ?: true,
            preferredMusicApp = p[KEY_PREFERRED_MUSIC_APP] ?: "",
            journalReminderEnabled = p[KEY_JOURNAL_REMINDER_ENABLED] ?: false,
            journalReminderTime = p[KEY_JOURNAL_REMINDER_TIME] ?: "21:00",
            touchGuardArmed = p[KEY_TOUCH_GUARD_ARMED] ?: false,
            touchGuardIntroSeen = p[KEY_TOUCH_GUARD_INTRO_SEEN] ?: false,
            screenBackend = ScreenBackend.entries.firstOrNull { it.name == p[KEY_SCREEN_BACKEND] } ?: ScreenBackend.AUTO,
            realisticTypingEnabled = p[KEY_REALISTIC_TYPING] ?: true,
            typingSpeed = TypingSpeed.entries.firstOrNull { it.name == p[KEY_TYPING_SPEED] } ?: TypingSpeed.NORMAL,
            realisticTypingForCoding = p[KEY_TYPING_FOR_CODING] ?: false,
            realisticTypingPackages = p[KEY_TYPING_PACKAGES] ?: UserPrefs.DEFAULT_TYPING_PACKAGES,
            typingApprovedPackages = p[KEY_TYPING_APPROVED_PKGS] ?: emptySet(),
            trustWorkspaceCommands = p[KEY_TRUST_WORKSPACE_COMMANDS] ?: false,
            shizukuFreeFormShell = p[KEY_SHIZUKU_FREE_FORM] ?: false,
            affectiveVoice = p[KEY_AFFECTIVE_VOICE] ?: true,
            thinkingMode = p[KEY_THINKING_MODE] ?: false,
            moodLabel = p[KEY_MOOD_LABEL] ?: "Shaant",
            moodNote = p[KEY_MOOD_NOTE] ?: "Baat karne ke liye taiyaar",
            usageToday = if (p[KEY_USAGE_DAY_KEY] == currentDayKey()) p[KEY_USAGE_TODAY] ?: 0 else 0,
            usageWeek = if (p[KEY_USAGE_WEEK_KEY] == currentWeekKey()) p[KEY_USAGE_WEEK] ?: 0 else 0,
            lastUsageDayKey = p[KEY_USAGE_DAY_KEY] ?: currentDayKey(),
            lastUsageWeekKey = p[KEY_USAGE_WEEK_KEY] ?: currentWeekKey(),
            lastUpdatedAt = p[KEY_UPDATED_AT] ?: 0L
        )
    }

    val updateConfigFlow: Flow<UpdateConfig> = context.lyraDataStore.data.map { p ->
        val mode = UpdateSourceMode.entries.firstOrNull { it.name == p[KEY_UPDATE_SOURCE_MODE] }
            ?: UpdateSourceMode.PUBLIC_GITHUB
        UpdateConfig(
            sourceMode = mode,
            githubRepo = p[KEY_UPDATE_GITHUB_REPO]?.takeIf { it.isNotBlank() } ?: UpdateConfig.DEFAULT_GITHUB_REPO,
            customManifestUrl = p[KEY_UPDATE_CUSTOM_URL] ?: "",
            autoCheckEnabled = p[KEY_UPDATE_AUTO_CHECK] ?: true,
            wifiOnly = p[KEY_UPDATE_WIFI_ONLY] ?: false,
            lastCheckAtMs = p[KEY_UPDATE_LAST_CHECK_MS] ?: 0L,
            lastEtag = p[KEY_UPDATE_LAST_ETAG] ?: "",
            skippedVersionCode = p[KEY_UPDATE_SKIPPED_CODE] ?: 0,
            snoozeUntilMs = p[KEY_UPDATE_SNOOZE_UNTIL_MS] ?: 0L
        )
    }

    suspend fun getSnapshot(): UserPrefs = prefsFlow.first()
    suspend fun getUpdateConfig(): UpdateConfig = updateConfigFlow.first()

    suspend fun setUserName(name: String) = editPrefs { it[KEY_USER_NAME] = name.trim() }
    suspend fun setLanguage(lang: LyraLanguage) = editPrefs { it[KEY_LANGUAGE] = lang.name }
    suspend fun setPersona(persona: String) = editPrefs { it[KEY_PERSONA] = persona.trim() }
    suspend fun setThemeMode(mode: ThemeMode) = editPrefs { it[KEY_THEME_MODE] = mode.name }
    suspend fun setAccentTheme(theme: LyraAccentTheme) = editPrefs { it[KEY_ACCENT_THEME] = theme.name }
    suspend fun setBackgroundStyle(style: LyraBackgroundStyle) = editPrefs { it[KEY_BG_STYLE] = style.name }
    suspend fun setCardCornerStyle(style: LyraCornerStyle) = editPrefs { it[KEY_CORNER_STYLE] = style.name }
    suspend fun setVividGlowEnabled(enabled: Boolean) = editPrefs { it[KEY_VIVID_GLOW] = enabled }
    suspend fun resetAppearance() = editPrefs {
        it[KEY_THEME_MODE] = ThemeMode.DARK.name
        it[KEY_ACCENT_THEME] = LyraAccentTheme.AURORA.name
        it[KEY_BG_STYLE] = LyraBackgroundStyle.AURORA_GLOW.name
        it[KEY_CORNER_STYLE] = LyraCornerStyle.ROUNDED.name
        it[KEY_VIVID_GLOW] = true
    }
    suspend fun setOnboardingCompleted(done: Boolean) = editPrefs { it[KEY_ONBOARDING_DONE] = done }
    suspend fun setOnboardingLastPage(page: Int) = editPrefs { it[KEY_ONBOARDING_PAGE] = page.coerceIn(0, 5) }
    suspend fun setNarrationMuted(muted: Boolean) = editPrefs { it[KEY_NARRATION_MUTED] = muted }
    suspend fun setActiveProvider(type: LlmProviderType) = editPrefs { it[KEY_ACTIVE_PROVIDER] = type.name }
    suspend fun setCustomBaseUrl(url: String) = editPrefs { it[KEY_CUSTOM_BASE_URL] = url.trim() }

    suspend fun setSelectedModelId(modelId: String) = setModelForProvider(LlmProviderType.GEMINI, modelId)

    suspend fun setModelForProvider(type: LlmProviderType, modelId: String) {
        val clean = modelId.trim()
        context.lyraDataStore.edit { p ->
            val map = parseModelsJson(p[KEY_PROVIDER_MODELS_JSON]).toMutableMap()
            map[type.name] = clean
            p[KEY_PROVIDER_MODELS_JSON] = JSONObject(map as Map<*, *>).toString()
            if (type == LlmProviderType.GEMINI) {
                p[KEY_MODEL_ID] = clean
            }
            p[KEY_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setToolCategoryEnabled(category: String, enabled: Boolean) {
        if (category == "CORE") return
        context.lyraDataStore.edit { p ->
            val current = (p[KEY_ENABLED_TOOL_CATEGORIES] ?: UserPrefs.DEFAULT_ENABLED_CATEGORIES).toMutableSet()
            if (enabled) current.add(category) else current.remove(category)
            current.add("CORE")
            p[KEY_ENABLED_TOOL_CATEGORIES] = current
            p[KEY_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun ensureNewSkillCategoriesSeeded() {
        context.lyraDataStore.edit { p ->
            if (p[KEY_SKILLS_EXT_V2_SEEDED] == true) return@edit
            val current = (p[KEY_ENABLED_TOOL_CATEGORIES] ?: UserPrefs.DEFAULT_ENABLED_CATEGORIES).toMutableSet()
            current.add("CORE")
            current.add("EXTERNAL_AI")
            current.add("PRODUCTIVITY")
            current.add("DEVICE_CONTROLS")
            p[KEY_ENABLED_TOOL_CATEGORIES] = current
            p[KEY_SKILLS_EXT_V2_SEEDED] = true
            p[KEY_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setVoicePreset(preset: VoicePreset) = editPrefs {
        it[KEY_VOICE_PRESET] = preset.name
        it[KEY_LIVE_VOICE_MODEL] = preset.recommendedLiveModel
        it[KEY_LIVE_MODEL_MANUAL_OVERRIDE] = false
    }
    suspend fun setLiveVoiceModelId(modelId: String, manualOverride: Boolean = true) = editPrefs {
        it[KEY_LIVE_VOICE_MODEL] = modelId.trim().ifBlank { GeminiLiveClient.DEFAULT_LIVE_MODEL }
        it[KEY_LIVE_MODEL_MANUAL_OVERRIDE] = manualOverride
    }
    suspend fun setLiveModelManualOverride(enabled: Boolean) = editPrefs {
        it[KEY_LIVE_MODEL_MANUAL_OVERRIDE] = enabled
    }
    suspend fun usePresetDefaultLiveModel() = editPrefs {
        val currentPreset = VoicePreset.entries.firstOrNull { entry -> entry.name == it[KEY_VOICE_PRESET] } ?: VoicePreset.SOUL
        it[KEY_LIVE_VOICE_MODEL] = currentPreset.recommendedLiveModel
        it[KEY_LIVE_MODEL_MANUAL_OVERRIDE] = false
    }
    suspend fun setVoiceName(name: String) = editPrefs { it[KEY_VOICE_NAME] = name.trim() }
    suspend fun setVoiceStyle(style: VoiceStylePreset) = editPrefs { it[KEY_VOICE_STYLE] = style.name }
    suspend fun setPauseAfterSpeak(pause: PauseAfterSpeak) = editPrefs { it[KEY_PAUSE_AFTER_SPEAK] = pause.name }
    suspend fun setWakeWordSensitivity(value: Float) = editPrefs { it[KEY_WAKE_SENSITIVITY] = value.coerceIn(0.15f, 0.60f) }
    suspend fun setSpeakingSpeed(speed: Float) = editPrefs { it[KEY_SPEAKING_SPEED] = speed.coerceIn(0.7f, 1.4f) }
    suspend fun setManualMicMode(enabled: Boolean) = editPrefs { it[KEY_MANUAL_MIC_MODE] = enabled }
    suspend fun setWakePhrases(phrases: String) = editPrefs { it[KEY_WAKE_PHRASES] = phrases.trim() }
    suspend fun setOverlayTipShown(shown: Boolean) = editPrefs { it[KEY_OVERLAY_TIP_SHOWN] = shown }
    suspend fun setAutoRememberAfterChat(enabled: Boolean) = editPrefs { it[KEY_AUTO_REMEMBER] = enabled }
    suspend fun setPreferredMusicApp(pkgOrName: String) = editPrefs { it[KEY_PREFERRED_MUSIC_APP] = pkgOrName.trim() }
    suspend fun setJournalReminder(enabled: Boolean, time: String) = editPrefs {
        it[KEY_JOURNAL_REMINDER_ENABLED] = enabled
        it[KEY_JOURNAL_REMINDER_TIME] = time.trim().ifBlank { "21:00" }
    }
    suspend fun setTouchGuardArmed(armed: Boolean) = editPrefs { it[KEY_TOUCH_GUARD_ARMED] = armed }
    suspend fun setTouchGuardIntroSeen(seen: Boolean) = editPrefs { it[KEY_TOUCH_GUARD_INTRO_SEEN] = seen }
    suspend fun setScreenBackend(backend: ScreenBackend) = editPrefs { it[KEY_SCREEN_BACKEND] = backend.name }
    suspend fun setRealisticTypingEnabled(enabled: Boolean) = editPrefs { it[KEY_REALISTIC_TYPING] = enabled }
    suspend fun setTypingSpeed(speed: TypingSpeed) = editPrefs { it[KEY_TYPING_SPEED] = speed.name }
    suspend fun setRealisticTypingForCoding(enabled: Boolean) = editPrefs { it[KEY_TYPING_FOR_CODING] = enabled }
    suspend fun setRealisticTypingPackages(csv: String) = editPrefs { it[KEY_TYPING_PACKAGES] = csv.trim() }
    suspend fun approveTypingForPackage(pkg: String) = editPrefs { prefs ->
        val clean = pkg.trim()
        if (clean.isNotEmpty()) {
            val current = (prefs[KEY_TYPING_APPROVED_PKGS] ?: emptySet()).toMutableSet()
            current.add(clean)
            prefs[KEY_TYPING_APPROVED_PKGS] = current
        }
    }
    suspend fun clearTypingApprovedPackages() = editPrefs { it[KEY_TYPING_APPROVED_PKGS] = emptySet() }
    suspend fun setTrustWorkspaceCommands(enabled: Boolean) = editPrefs { it[KEY_TRUST_WORKSPACE_COMMANDS] = enabled }
    suspend fun setShizukuFreeFormShell(enabled: Boolean) = editPrefs { it[KEY_SHIZUKU_FREE_FORM] = enabled }
    suspend fun setAffectiveVoice(enabled: Boolean) = editPrefs { it[KEY_AFFECTIVE_VOICE] = enabled }
    suspend fun setThinkingMode(enabled: Boolean) = editPrefs { it[KEY_THINKING_MODE] = enabled }
    suspend fun setMood(label: String, note: String) = editPrefs {
        it[KEY_MOOD_LABEL] = label.trim()
        it[KEY_MOOD_NOTE] = note.trim()
    }

    suspend fun setUpdateAutoCheck(enabled: Boolean) = editPrefs { it[KEY_UPDATE_AUTO_CHECK] = enabled }
    suspend fun setUpdateWifiOnly(enabled: Boolean) = editPrefs { it[KEY_UPDATE_WIFI_ONLY] = enabled }
    suspend fun setUpdateSource(mode: UpdateSourceMode, githubRepo: String, customUrl: String) = editPrefs {
        it[KEY_UPDATE_SOURCE_MODE] = mode.name
        it[KEY_UPDATE_GITHUB_REPO] = githubRepo.trim().ifBlank { UpdateConfig.DEFAULT_GITHUB_REPO }
        it[KEY_UPDATE_CUSTOM_URL] = customUrl.trim()
        it[KEY_UPDATE_LAST_ETAG] = ""
    }
    suspend fun setUpdateLastCheck(checkedAtMs: Long, etag: String) = editPrefs {
        it[KEY_UPDATE_LAST_CHECK_MS] = checkedAtMs
        it[KEY_UPDATE_LAST_ETAG] = etag
    }
    suspend fun setSkippedUpdateVersionCode(versionCode: Int) = editPrefs {
        it[KEY_UPDATE_SKIPPED_CODE] = versionCode.coerceAtLeast(0)
    }
    suspend fun setUpdateSnoozeUntil(untilMs: Long) = editPrefs {
        it[KEY_UPDATE_SNOOZE_UNTIL_MS] = untilMs.coerceAtLeast(0L)
    }

    suspend fun incrementUsage() {
        val dayKey = currentDayKey()
        val weekKey = currentWeekKey()
        context.lyraDataStore.edit { p ->
            val todayCount = if (p[KEY_USAGE_DAY_KEY] == dayKey) (p[KEY_USAGE_TODAY] ?: 0) + 1 else 1
            val weekCount = if (p[KEY_USAGE_WEEK_KEY] == weekKey) (p[KEY_USAGE_WEEK] ?: 0) + 1 else 1
            p[KEY_USAGE_DAY_KEY] = dayKey
            p[KEY_USAGE_WEEK_KEY] = weekKey
            p[KEY_USAGE_TODAY] = todayCount
            p[KEY_USAGE_WEEK] = weekCount
            p[KEY_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    private fun parseModelsJson(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { key ->
                    put(key, obj.optString(key, ""))
                }
            }
        }.getOrDefault(emptyMap())
    }

    private suspend fun editPrefs(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.lyraDataStore.edit { prefs ->
            block(prefs)
            prefs[KEY_UPDATED_AT] = System.currentTimeMillis()
        }
    }

    private fun currentDayKey(): String {
        val cal = Calendar.getInstance()
        return "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
    }

    private fun currentWeekKey(): String {
        val cal = Calendar.getInstance()
        return "${cal.get(Calendar.YEAR)}-W${cal.get(Calendar.WEEK_OF_YEAR)}"
    }

    companion object {
        private val KEY_USER_NAME = stringPreferencesKey("user_name")
        private val KEY_LANGUAGE = stringPreferencesKey("language")
        private val KEY_PERSONA = stringPreferencesKey("persona")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_ACCENT_THEME = stringPreferencesKey("accent_theme")
        private val KEY_BG_STYLE = stringPreferencesKey("bg_style")
        private val KEY_CORNER_STYLE = stringPreferencesKey("corner_style")
        private val KEY_VIVID_GLOW = booleanPreferencesKey("vivid_glow_enabled")
        private val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_completed")
        private val KEY_ONBOARDING_PAGE = intPreferencesKey("onboarding_last_page")
        private val KEY_NARRATION_MUTED = booleanPreferencesKey("narration_muted")
        private val KEY_ACTIVE_PROVIDER = stringPreferencesKey("active_provider")
        private val KEY_CUSTOM_BASE_URL = stringPreferencesKey("custom_base_url")
        private val KEY_MODEL_ID = stringPreferencesKey("selected_model_id")
        private val KEY_PROVIDER_MODELS_JSON = stringPreferencesKey("provider_models_json")
        private val KEY_ENABLED_TOOL_CATEGORIES = stringSetPreferencesKey("enabled_tool_categories")
        private val KEY_VOICE_PRESET = stringPreferencesKey("voice_preset")
        private val KEY_LIVE_VOICE_MODEL = stringPreferencesKey("live_voice_model_id")
        private val KEY_LIVE_MODEL_MANUAL_OVERRIDE = booleanPreferencesKey("live_model_manual_override")
        private val KEY_VOICE_NAME = stringPreferencesKey("voice_name")
        private val KEY_VOICE_STYLE = stringPreferencesKey("voice_style")
        private val KEY_PAUSE_AFTER_SPEAK = stringPreferencesKey("pause_after_speak")
        private val KEY_WAKE_SENSITIVITY = androidx.datastore.preferences.core.floatPreferencesKey("wake_sensitivity")
        private val KEY_SPEAKING_SPEED = androidx.datastore.preferences.core.floatPreferencesKey("speaking_speed")
        private val KEY_MANUAL_MIC_MODE = booleanPreferencesKey("manual_mic_mode")
        private val KEY_WAKE_PHRASES = stringPreferencesKey("wake_phrases")
        private val KEY_OVERLAY_TIP_SHOWN = booleanPreferencesKey("overlay_tip_shown")
        private val KEY_AUTO_REMEMBER = booleanPreferencesKey("auto_remember_after_chat")
        private val KEY_PREFERRED_MUSIC_APP = stringPreferencesKey("preferred_music_app")
        private val KEY_JOURNAL_REMINDER_ENABLED = booleanPreferencesKey("journal_reminder_enabled")
        private val KEY_JOURNAL_REMINDER_TIME = stringPreferencesKey("journal_reminder_time")
        private val KEY_TOUCH_GUARD_ARMED = booleanPreferencesKey("touch_guard_armed")
        private val KEY_TOUCH_GUARD_INTRO_SEEN = booleanPreferencesKey("touch_guard_intro_seen")
        private val KEY_SCREEN_BACKEND = stringPreferencesKey("screen_backend")
        private val KEY_REALISTIC_TYPING = booleanPreferencesKey("realistic_typing_enabled")
        private val KEY_TYPING_SPEED = stringPreferencesKey("typing_speed")
        private val KEY_TYPING_FOR_CODING = booleanPreferencesKey("typing_for_coding")
        private val KEY_TYPING_PACKAGES = stringPreferencesKey("typing_packages_csv")
        private val KEY_TYPING_APPROVED_PKGS = stringSetPreferencesKey("typing_approved_packages")
        private val KEY_TRUST_WORKSPACE_COMMANDS = booleanPreferencesKey("trust_workspace_commands")
        private val KEY_SHIZUKU_FREE_FORM = booleanPreferencesKey("shizuku_free_form_shell")
        private val KEY_AFFECTIVE_VOICE = booleanPreferencesKey("affective_voice")
        private val KEY_THINKING_MODE = booleanPreferencesKey("thinking_mode")
        private val KEY_MOOD_LABEL = stringPreferencesKey("mood_label")
        private val KEY_MOOD_NOTE = stringPreferencesKey("mood_note")
        private val KEY_USAGE_TODAY = intPreferencesKey("usage_today")
        private val KEY_USAGE_WEEK = intPreferencesKey("usage_week")
        private val KEY_USAGE_DAY_KEY = stringPreferencesKey("usage_day_key")
        private val KEY_USAGE_WEEK_KEY = stringPreferencesKey("usage_week_key")
        private val KEY_UPDATE_SOURCE_MODE = stringPreferencesKey("update_source_mode")
        private val KEY_UPDATE_GITHUB_REPO = stringPreferencesKey("update_github_repo")
        private val KEY_UPDATE_CUSTOM_URL = stringPreferencesKey("update_custom_url")
        private val KEY_UPDATE_AUTO_CHECK = booleanPreferencesKey("update_auto_check")
        private val KEY_UPDATE_WIFI_ONLY = booleanPreferencesKey("update_wifi_only")
        private val KEY_UPDATE_LAST_CHECK_MS = longPreferencesKey("update_last_check_ms")
        private val KEY_UPDATE_LAST_ETAG = stringPreferencesKey("update_last_etag")
        private val KEY_UPDATE_SKIPPED_CODE = intPreferencesKey("update_skipped_version_code")
        private val KEY_UPDATE_SNOOZE_UNTIL_MS = longPreferencesKey("update_snooze_until_ms")
        private val KEY_SKILLS_EXT_V2_SEEDED = booleanPreferencesKey("skills_ext_v2_seeded")
        private val KEY_UPDATED_AT = longPreferencesKey("updated_at")
    }
}
