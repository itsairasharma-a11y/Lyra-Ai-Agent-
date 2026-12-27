package com.lyra.ai.core.llm

enum class LlmProviderType(
    val label: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val keyHint: String
) {
    GEMINI(
        label = "Google Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModel = "gemini-3.5-flash-lite",
        keyHint = "AIza..."
    ),
    OPENROUTER(
        label = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "openai/gpt-4o-mini",
        keyHint = "sk-or-..."
    ),
    DEEPSEEK(
        label = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-chat",
        keyHint = "sk-..."
    ),
    GROQ(
        label = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "llama-3.3-70b-versatile",
        keyHint = "gsk_..."
    ),
    OPENAI(
        label = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        keyHint = "sk-..."
    ),
    CUSTOM(
        label = "Custom endpoint",
        defaultBaseUrl = "",
        defaultModel = "",
        keyHint = "Bearer token"
    )
}
