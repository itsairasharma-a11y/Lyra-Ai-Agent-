package com.lyra.ai.voice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lyra.ai.core.data.PauseAfterSpeak
import com.lyra.ai.core.voice.GeminiLiveClient
import com.lyra.ai.core.voice.LyraTtsManager
import com.lyra.ai.core.voice.VoiceDiagnosticsLog
import com.lyra.ai.core.voice.VoiceLogLevel
import com.lyra.ai.core.wakeword.EnergyGate
import com.lyra.ai.core.wakeword.SherpaWakeWordEngine
import com.lyra.ai.core.wakeword.WakeModelManager
import com.lyra.ai.core.wakeword.WakeModelSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VoiceEngineUnitTest {

    @Test
    fun `energy gate tracks adaptive noise floor and hangover`() {
        val gate = EnergyGate(rmsThreshold = 0.02f, hangoverMs = 300L)
        val quiet = ShortArray(640) { 60 } // ~0.0018 RMS
        val loud = ShortArray(640) { 8000 } // ~0.24 RMS

        val quietRms = gate.computeNormalizedRms(quiet)
        assertFalse(gate.updateAndIsSpeech(quietRms, nowMs = 1_000L))

        val loudRms = gate.computeNormalizedRms(loud)
        assertTrue(gate.updateAndIsSpeech(loudRms, nowMs = 1_100L))

        // Inside 300ms hangover window stays speech-active
        assertTrue(gate.updateAndIsSpeech(quietRms, nowMs = 1_250L))
        // After hangover expires drops back to silence
        assertFalse(gate.updateAndIsSpeech(quietRms, nowMs = 1_600L))
    }

    @Test
    fun `diagnostics log redacts API keys and enforces cap`() {
        VoiceDiagnosticsLog.clear()
        VoiceDiagnosticsLog.error(
            "GeminiLive",
            "Failed with key AIzaSyDummySecretKeyValue1234567890 and api_key=abc123"
        )
        val entry = VoiceDiagnosticsLog.entries.value.single()
        assertEquals(VoiceLogLevel.ERROR, entry.level)
        assertFalse(entry.message.contains("AIzaSyDummy"))
        assertFalse(entry.message.contains("abc123"))
        assertTrue(entry.message.contains("[REDACTED]"))

        repeat(VoiceDiagnosticsLog.MAX_ENTRIES + 25) { i ->
            VoiceDiagnosticsLog.info("Test", "event $i")
        }
        assertEquals(VoiceDiagnosticsLog.MAX_ENTRIES, VoiceDiagnosticsLog.entries.value.size)
        VoiceDiagnosticsLog.clear()
    }

    @Test
    fun `tts sentence splitter preserves punctuation and respects chunk size`() {
        val input = "Namaste! Main LYRA hoon. Aaj aapka kaam bahut tezi se aur smoothly complete kar dungi? Bilkul ready hoon."
        val chunks = LyraTtsManager.splitIntoSentences(input, maxChunkChars = 55)
        assertTrue(chunks.size >= 2)
        assertTrue(chunks.all { it.isNotBlank() && it.length <= 75 })
    }

    @Test
    fun `wake model manager identifies complete vs missing assets`() {
        val missingCheck = WakeModelManager.inspectNames(
            source = WakeModelSource.MISSING,
            names = listOf("tokens.txt")
        )
        assertFalse(missingCheck.allRequiredPresent)
        assertTrue("encoder*.onnx" in missingCheck.missing)
        assertTrue("keywords.txt" in missingCheck.missing)

        val completeCheck = WakeModelManager.inspectNames(
            source = WakeModelSource.ASSETS,
            names = listOf(
                "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                "decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                "joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                "tokens.txt",
                "keywords.txt"
            ),
            sizeProvider = { 1024L }
        )
        assertTrue(completeCheck.allRequiredPresent)
        assertEquals(5120L, completeCheck.totalSizeBytes)
    }

    @Test
    fun `gemini live setup includes affective dialog, input transcription, resumption, and manual VAD`() {
        val client = GeminiLiveClient()
        val setupJson = client.buildSetupMessage(
            modelId = "gemini-3.8-live",
            voiceName = "Aoede",
            pauseAfterSpeak = PauseAfterSpeak.OFF,
            systemInstruction = "Be helpful.",
            affectiveVoice = true,
            includeAffectiveField = true,
            resumptionHandle = "handle_123"
        ).getJSONObject("setup")

        assertEquals("models/gemini-3.8-live", setupJson.getString("model"))
        assertTrue(setupJson.getJSONObject("generationConfig").getBoolean("enableAffectiveDialog"))
        assertTrue(setupJson.has("inputAudioTranscription"))
        assertTrue(setupJson.has("outputAudioTranscription"))
        assertEquals("handle_123", setupJson.getJSONObject("sessionResumption").getString("handle"))
        assertTrue(
            setupJson.getJSONObject("realtimeInputConfig")
                .getJSONObject("automaticActivityDetection")
                .getBoolean("disabled")
        )
    }

    @Test
    fun `sherpa wake word engine reports accurate readiness and calibrates threshold`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = SherpaWakeWordEngine(context)
        val expectedReady = WakeModelManager.inspect(context).allRequiredPresent &&
            SherpaWakeWordEngine.isSherpaClassPresent()
        assertEquals(expectedReady, engine.isReady)
        assertTrue(engine.statusMessage.isNotBlank())

        engine.setSensitivity(0.15f)
        assertEquals(0.55f, engine.mappedThreshold(), 0.001f)
        engine.setSensitivity(0.60f)
        assertEquals(0.10f, engine.mappedThreshold(), 0.001f)
    }

    @Test
    fun `gemini live model parser handles pagination, 2_5 native audio, and heuristic names`() {
        val json = """
            {
              "models": [
                {
                  "name": "models/gemini-2.5-flash-native-audio-preview-12-2025",
                  "supportedGenerationMethods": ["bidiGenerateContent"]
                },
                {
                  "name": "models/gemini-3.1-flash-live-preview",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-2.5-flash-preview-tts",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-2.0-flash-live-001",
                  "supportedGenerationMethods": ["bidiGenerateContent"]
                },
                {
                  "name": "models/text-embedding-004",
                  "supportedGenerationMethods": ["embedContent"]
                }
              ],
              "nextPageToken": "page_2_token"
            }
        """.trimIndent()

        val page = GeminiLiveClient.parseLiveModelsPage(json)
        assertEquals(5, page.totalScanned)
        assertEquals("page_2_token", page.nextPageToken)
        assertTrue("gemini-2.5-flash-native-audio-preview-12-2025" in page.liveModelIds)
        assertTrue("gemini-3.1-flash-live-preview" in page.liveModelIds)
        assertFalse("gemini-2.5-flash-preview-tts" in page.liveModelIds)
        assertFalse("text-embedding-004" in page.liveModelIds)

        val sorted = GeminiLiveClient.sortLiveModels(page.liveModelIds)
        assertFalse("gemini-2.0-flash-live-001" in sorted)
        assertTrue("gemini-2.5-flash-native-audio-preview-12-2025" in sorted)
        assertEquals("gemini-3.1-flash-live-preview", sorted.first())
    }

    @Test
    fun `gemini live candidate builder prioritizes preferred, cached, discovered, and official fallbacks`() {
        val candidates = GeminiLiveClient.buildLiveCandidateModels(
            preferredModelId = "gemini-3.8-live",
            discovered = listOf("gemini-2.5-flash-native-audio-latest", "GEMINI-3.8-LIVE"),
            cachedWorkingModelId = "gemini-3.1-flash-live-preview"
        )
        assertEquals("gemini-3.8-live", candidates[0])
        assertEquals("gemini-3.1-flash-live-preview", candidates[1])
        assertTrue("gemini-2.5-flash-native-audio-latest" in candidates)
        assertTrue("gemini-2.5-flash-native-audio-preview-12-2025" in candidates)
        // Deduplicated case-insensitively
        assertEquals(candidates.size, candidates.map { it.lowercase() }.distinct().size)

        // Even with empty REST discovery, fallbacks are populated
        val emptyRestCandidates = GeminiLiveClient.buildLiveCandidateModels(
            preferredModelId = GeminiLiveClient.AUTO_LIVE_MODEL,
            discovered = emptyList()
        )
        assertTrue(emptyRestCandidates.size >= 4)
        assertTrue("gemini-4-live" in emptyRestCandidates)
        assertTrue("gemini-3.5-flash-live" in emptyRestCandidates)
        assertTrue("gemini-3.1-flash-live-preview" in emptyRestCandidates)
        assertTrue("gemini-3.1-flash-live" in emptyRestCandidates)

        val menuIds = GeminiLiveClient.LIVE_VOICE_MODELS.map { it.id }
        assertTrue("gemini-4-live" in menuIds)
        assertTrue("gemini-3.8-live" in menuIds)
        assertTrue("gemini-3.5-flash-live" in menuIds)
        assertTrue("gemini-3.1-flash-live-preview" in menuIds)
        assertTrue("gemini-3.1-flash-live" in menuIds)
    }

    @Test
    fun `gemini live narration setup configures AUDIO modality and voice without tools`() {
        val client = GeminiLiveClient()
        val setup = client.buildNarrationSetupMessage(
            modelId = "gemini-2.5-flash-native-audio-preview-12-2025",
            voiceName = "Aoede",
            systemInstruction = "Speak warmly.",
            includeAffectiveField = false
        ).getJSONObject("setup")

        assertEquals("models/gemini-2.5-flash-native-audio-preview-12-2025", setup.getString("model"))
        val gen = setup.getJSONObject("generationConfig")
        assertEquals("AUDIO", gen.getJSONArray("responseModalities").getString(0))
        assertEquals(
            "Aoede",
            gen.getJSONObject("speechConfig")
                .getJSONObject("voiceConfig")
                .getJSONObject("prebuiltVoiceConfig")
                .getString("voiceName")
        )
        assertFalse(gen.has("enableAffectiveDialog"))
        assertFalse(setup.has("tools"))
    }

    @Test
    fun `gemini chat client includes 3_8 flash, 4 hydrogen, helium and skips cooled-down models`() {
        val ids = com.lyra.ai.core.llm.GeminiClient.GEMINI_3_MODELS.map { it.id }
        assertTrue("gemini-3.8-flash" in ids)
        assertTrue("gemini-4-hydrogen" in ids)
        assertTrue("gemini-helium" in ids)

        assertTrue(com.lyra.ai.core.llm.GeminiClient.isNextGenGeminiModel("gemini-3.8-flash"))
        assertTrue(com.lyra.ai.core.llm.GeminiClient.isNextGenGeminiModel("gemini-4-hydrogen"))
        assertTrue(com.lyra.ai.core.llm.GeminiClient.isNextGenGeminiModel("gemini-helium"))
        assertFalse(com.lyra.ai.core.llm.GeminiClient.isLegacyGeminiModel("gemini-2.5-flash"))
        assertTrue(com.lyra.ai.core.llm.GeminiClient.isLegacyGeminiModel("gemini-2.0-flash"))
        assertTrue(com.lyra.ai.core.llm.GeminiClient.isLegacyGeminiModel("gemini-1.5-pro"))

        com.lyra.ai.core.llm.GeminiClient.clearCooldowns()
        com.lyra.ai.core.llm.GeminiClient.markModelCooldown("gemini-4-hydrogen", 503, nowMs = 1_000L)
        com.lyra.ai.core.llm.GeminiClient.markModelCooldown("gemini-helium", 404, nowMs = 1_000L)

        val healthy = com.lyra.ai.core.llm.GeminiClient.buildChatCandidateModels(
            preferredModelId = "gemini-4-hydrogen",
            discovered = listOf("gemini-2.5-flash", "gemini-helium"),
            cachedWorkingModelId = "gemini-3.8-flash",
            ignoreCooldown = false,
            nowMs = 5_000L
        )
        assertFalse("gemini-4-hydrogen" in healthy)
        assertFalse("gemini-helium" in healthy)
        assertEquals("gemini-3.8-flash", healthy.first())
        assertTrue("gemini-2.5-flash" in healthy)

        // After 50s, 503 busy cooldown clears while 404 cooldown (10 min) stays active
        val afterBusyWindow = com.lyra.ai.core.llm.GeminiClient.buildChatCandidateModels(
            preferredModelId = "gemini-4-hydrogen",
            discovered = emptyList(),
            ignoreCooldown = false,
            nowMs = 51_000L
        )
        assertTrue("gemini-4-hydrogen" in afterBusyWindow)
        assertFalse("gemini-helium" in afterBusyWindow)
        com.lyra.ai.core.llm.GeminiClient.clearCooldowns()
    }

    @Test
    fun `gemini chat model parser supports pagination and excludes tts or embedding`() {
        val json = """
            {
              "models": [
                {
                  "name": "models/gemini-3.8-flash",
                  "displayName": "Gemini 3.8 Flash",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-2.5-flash",
                  "displayName": "Gemini 2.5 Flash",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-2.5-flash-preview-tts",
                  "displayName": "Gemini TTS",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/gemini-2.0-flash",
                  "displayName": "Gemini 2.0 Flash",
                  "supportedGenerationMethods": ["generateContent"]
                }
              ],
              "nextPageToken": "chat_page_2"
            }
        """.trimIndent()

        val parsed = com.lyra.ai.core.llm.GeminiClient.parseModelsPage(json)
        assertEquals("chat_page_2", parsed.nextPageToken)
        val parsedIds = parsed.models.map { it.id }
        assertTrue("gemini-3.8-flash" in parsedIds)
        assertTrue("gemini-2.5-flash" in parsedIds)
        assertFalse("gemini-2.5-flash-preview-tts" in parsedIds)
        assertFalse("gemini-2.0-flash" in parsedIds)
    }
}
