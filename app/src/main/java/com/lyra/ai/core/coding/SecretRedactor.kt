package com.lyra.ai.core.coding

/**
 * Redacts API keys, tokens, passwords, and bearer credentials from terminal commands,
 * stdout/stderr output, and persisted job/Room logs so secrets are never written to disk
 * or echoed back into UI logs.
 */
object SecretRedactor {
    private val patterns: List<Pair<Regex, String>> = listOf(
        // Google / Gemini API keys
        Regex("""AIza[0-9A-Za-z\-_]{20,}""") to "[REDACTED_GOOGLE_KEY]",
        // GitHub classic & fine-grained PATs
        Regex("""gh[pousr]_[0-9A-Za-z]{20,}""") to "[REDACTED_GH_TOKEN]",
        Regex("""github_pat_[0-9A-Za-z_]{20,}""") to "[REDACTED_GH_PAT]",
        // OpenAI / Anthropic / generic sk- tokens
        Regex("""sk-[0-9A-Za-z\-_]{20,}""") to "[REDACTED_API_KEY]",
        // Authorization Bearer headers
        Regex("""(?i)(Authorization\s*:\s*Bearer\s+)[^\s'"]+""") to "$1[REDACTED_TOKEN]",
        // Common CLI flags / env assignments carrying secrets
        Regex("""(?i)((?:api[_-]?key|gemini[_-]?key|access[_-]?token|auth[_-]?token|client[_-]?secret|password|passwd|secret)\s*[=:]\s*['"]?)[^\s'"]{6,}""") to "$1[REDACTED]"
    )

    fun redact(input: String): String {
        if (input.isEmpty()) return input
        var out = input
        for ((regex, replacement) in patterns) {
            out = regex.replace(out, replacement)
        }
        return out
    }
}
