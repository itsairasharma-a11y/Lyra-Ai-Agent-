package com.lyra.ai.core.config

import com.example.BuildConfig

/**
 * Central feature flags. Any feature not fully implemented in the current phase
 * remains false so it is hidden from the UI (never shown as a dead button).
 */
object FeatureFlags {
    // Phase 1A — Enabled
    const val ENABLE_GEMINI_CHAT = true
    const val ENABLE_YAADEIN_MEMORY = true
    const val ENABLE_SETTINGS_BACKUP = true
    const val ENABLE_VOICE_ENGINE_BRAIN = true

    // Phase 1B — Enabled
    const val ENABLE_TOOL_ENGINE = true
    const val ENABLE_TERMUX = true
    const val ENABLE_SHIZUKU = true
    const val ENABLE_OPENAI_COMPAT_PROVIDERS = true

    // Phase 2 — Enabled (Sherpa removed; replaced by instant pre-warmed Gemini Live + Unified Brain)
    const val ENABLE_LIVE_VOICE = true
    const val ENABLE_UNIFIED_FAST_LIVE = true
    const val ENABLE_WAKE_WORD = false
    const val ENABLE_RAINBOW_OVERLAY = true

    // Phase 3 — Enabled
    const val ENABLE_SCAN_CAMERA = true
    const val ENABLE_MUSIC = true
    const val ENABLE_JOURNAL = true
    const val ENABLE_WEATHER = false
    const val ENABLE_BROWSER = true
    const val ENABLE_NOTIFICATIONS_SCREEN = true
    const val ENABLE_TOUCH_GUARD = true

    // Phase 4 — Enabled
    const val ENABLE_ACCESSIBILITY = true
    const val ENABLE_REALISTIC_TYPING = true
    const val ENABLE_AGENTIC_MODE = true

    // Phase 5 — Enabled
    const val ENABLE_CODING_ASSISTANT = true

    // Direct GitHub / sideloaded self-update system (turn false for Play Store flavor)
    const val ENABLE_IN_APP_UPDATES = true

    val APP_VERSION_NAME: String
        get() = BuildConfig.VERSION_NAME

    val APP_VERSION_CODE: Int
        get() = BuildConfig.VERSION_CODE
}
