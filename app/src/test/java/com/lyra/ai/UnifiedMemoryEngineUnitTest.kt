package com.lyra.ai

import com.lyra.ai.core.data.UnifiedMemoryEngine
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure-JVM unit tests for LYRA Unified Memory secret guards, contradiction detection,
 * and project/persistence helpers.
 */
class UnifiedMemoryEngineUnitTest {

    @Test
    fun containsRawSecret_blocksKeysTokensAndPasswords() {
        assertTrue(UnifiedMemoryEngine.containsRawSecret("My Gemini key is AIzaSyAbCdEfGhIjKlMnOpQrStUvWxYz12345"))
        assertTrue(UnifiedMemoryEngine.containsRawSecret("token ghp_1234567890abcdef1234567890abcdef"))
        assertTrue(UnifiedMemoryEngine.containsRawSecret("password=superSecretPass123"))
        assertFalse(UnifiedMemoryEngine.containsRawSecret("Preferred language: Kotlin with Jetpack Compose"))
    }

    @Test
    fun isLikelyContradiction_detectsReplacedKeyValueFacts() {
        assertTrue(
            UnifiedMemoryEngine.isLikelyContradiction(
                "preferred language: Java",
                "preferred language: Kotlin"
            )
        )
        assertTrue(
            UnifiedMemoryEngine.isLikelyContradiction(
                "target version: 1.0.0",
                "target version: 1.0.1"
            )
        )
        assertFalse(
            UnifiedMemoryEngine.isLikelyContradiction(
                "preferred language: Kotlin",
                "preferred language: kotlin"
            )
        )
        assertFalse(
            UnifiedMemoryEngine.isLikelyContradiction(
                "User enjoys dark mode UI",
                "Build calculator APK with Gradle"
            )
        )
    }
}
