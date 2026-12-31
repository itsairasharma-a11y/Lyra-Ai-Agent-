package com.lyra.ai.voice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.lyra.ai.core.brain.LyraUnifiedBrain
import com.lyra.ai.core.data.PauseAfterSpeak
import com.lyra.ai.core.voice.EnergyGate
import com.lyra.ai.core.voice.GeminiLiveClient
import com.lyra.ai.core.voice.LyraTtsManager
import com.lyra.ai.core.voice.VoiceDiagnosticsLog
import com.lyra.ai.core.voice.VoiceLogLevel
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
    fun `unified brain shares identical memory and dev context between chat and live`() {
        val memory = "=== LONG-TERM MEMORY ===\n- Likes concise Hinglish replies"
        val dev = "Active project: calc-app (building 60%)"
        val textPrompt = LyraUnifiedBrain.composeSystemPrompt(
            persona = "You are LYRA.",
            languageInstruction = "Reply in Hinglish.",
            presetPrompt = "Be crisp.",
            userName = "Ankush",
            liveDevContext = dev,
            unifiedMemoryContext = memory,
            forVoice = false
        )
        val voicePrompt = LyraUnifiedBrain.composeSystemPrompt(
            persona = "You are LYRA.",
            languageInstruction = "Reply in Hinglish.",
            presetPrompt = "Be crisp.",
            userName = "Ankush",
            liveDevContext = dev,
            unifiedMemoryContext = memory,
            forVoice = true
        )
        assertTrue(textPrompt.contains("UNIFIED BRAIN"))
        assertTrue(voicePrompt.contains("UNIFIED BRAIN"))
        assertTrue(textPrompt.contains(memory))
        assertTrue(voicePrompt.contains(memory))
        assertTrue(textPrompt.contains(dev))
        assertTrue(voicePrompt.contains(dev))
        assertTrue(voicePrompt.contains("FAST VOICE MODE"))
        assertFalse(textPrompt.contains("FAST VOICE MODE"))
    }

    @Test
    fun `gemini live setup includes affective dialog, input transcription, resumption, remember_fact, and manual VAD`() {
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
        val fnDecls = setupJson.getJSONArray("tools").getJSONObject(0).getJSONArray("functionDeclarations")
        val fnNames = (0 until fnDecls.length()).map { fnDecls.getJSONObject(it).getString("name") }
        assertTrue("remember_fact" in fnNames)
        assertTrue("dispatch_tasks" in fnNames)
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

        val prioritySorted = GeminiLiveClient.sortLiveModels(
            listOf("gemini-4-live", "gemini-3.1-flash-live-preview", "gemini-3.8-live", "gemini-live-1")
        )
        assertEquals(
            listOf("gemini-live-1", "gemini-3.8-live", "gemini-3.1-flash-live-preview", "gemini-4-live"),
            prioritySorted
        )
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

    @Test
    fun `audioStreamEnd message matches Gemini Live realtimeInput schema`() {
        val client = GeminiLiveClient()
        val msg = client.buildAudioStreamEndMessage()
        assertTrue(msg.has("realtimeInput"))
        assertTrue(msg.getJSONObject("realtimeInput").getBoolean("audioStreamEnd"))
    }

    @Test
    fun `gemini-live-1 is in menu, fallbacks, and sorts ahead of gemini-3_8-live`() {
        val menuIds = GeminiLiveClient.LIVE_VOICE_MODELS.map { it.id }
        assertTrue("gemini-live-1" in menuIds)

        val candidates = GeminiLiveClient.buildLiveCandidateModels(
            preferredModelId = GeminiLiveClient.AUTO_LIVE_MODEL,
            discovered = emptyList()
        )
        assertTrue("gemini-live-1" in candidates)

        val sorted = GeminiLiveClient.sortLiveModels(listOf("gemini-3.8-live", "gemini-live-1"))
        assertEquals("gemini-live-1", sorted.first())
    }

    @Test
    fun `affective unsupported tracker survives clearCachedLiveModel and resets on clearCapabilityCache`() {
        GeminiLiveClient.clearCapabilityCache()
        GeminiLiveClient.clearCachedLiveModel()
        assertFalse(GeminiLiveClient.isAffectiveUnsupported("gemini-live-1"))
        GeminiLiveClient.markAffectiveUnsupported("Gemini-Live-1")
        assertTrue(GeminiLiveClient.isAffectiveUnsupported("gemini-live-1"))
        // Switching/clearing verified model must preserve learned capability rejection
        GeminiLiveClient.clearCachedLiveModel()
        assertTrue(GeminiLiveClient.isAffectiveUnsupported("gemini-live-1"))
        // Explicit capability reset clears it
        GeminiLiveClient.clearCapabilityCache()
        assertFalse(GeminiLiveClient.isAffectiveUnsupported("gemini-live-1"))
    }

    @Test
    fun `narration cache key isolates language and preferred model`() {
        val base = com.lyra.ai.core.voice.LiveNarrationPlayer.buildCacheKey(
            preferredModelId = "gemini-live-1",
            language = com.lyra.ai.core.data.LyraLanguage.HINGLISH,
            voiceName = "Aoede",
            style = com.lyra.ai.core.data.VoiceStylePreset.SOFT,
            speakingSpeed = 1.0f,
            affectiveVoice = true,
            text = "Namaste"
        )
        val diffLang = com.lyra.ai.core.voice.LiveNarrationPlayer.buildCacheKey(
            preferredModelId = "gemini-live-1",
            language = com.lyra.ai.core.data.LyraLanguage.HINDI,
            voiceName = "Aoede",
            style = com.lyra.ai.core.data.VoiceStylePreset.SOFT,
            speakingSpeed = 1.0f,
            affectiveVoice = true,
            text = "Namaste"
        )
        val diffModel = com.lyra.ai.core.voice.LiveNarrationPlayer.buildCacheKey(
            preferredModelId = "gemini-3.8-live",
            language = com.lyra.ai.core.data.LyraLanguage.HINGLISH,
            voiceName = "Aoede",
            style = com.lyra.ai.core.data.VoiceStylePreset.SOFT,
            speakingSpeed = 1.0f,
            affectiveVoice = true,
            text = "Namaste"
        )
        assertFalse(base == diffLang)
        assertFalse(base == diffModel)
    }

    @Test
    fun `audio source fallback cycles VOICE_COMM to VOICE_REC to MIC then null`() {
        val comm = android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION
        val rec = android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION
        val mic = android.media.MediaRecorder.AudioSource.MIC

        assertEquals(rec, com.lyra.ai.core.voice.AudioStreamManager.nextAudioSourceFallback(comm))
        assertEquals(mic, com.lyra.ai.core.voice.AudioStreamManager.nextAudioSourceFallback(rec))
        assertEquals(null, com.lyra.ai.core.voice.AudioStreamManager.nextAudioSourceFallback(mic))

        assertEquals("VOICE_COMM", com.lyra.ai.core.voice.AudioStreamManager.audioSourceLabel(comm))
        assertEquals("VOICE_REC", com.lyra.ai.core.voice.AudioStreamManager.audioSourceLabel(rec))
        assertEquals("MIC", com.lyra.ai.core.voice.AudioStreamManager.audioSourceLabel(mic))
    }

    @Test
    fun `software echo ducking engages only without hardware AEC during echo tail below barge-in threshold`() {
        assertFalse(
            com.lyra.ai.core.voice.AudioStreamManager.shouldDuckForEcho(
                aecEnabled = true,
                sinceModelAudioMs = 50L,
                inputAmp = 0.02f,
                playbackAmp = 0.4f
            )
        )
        assertTrue(
            com.lyra.ai.core.voice.AudioStreamManager.shouldDuckForEcho(
                aecEnabled = false,
                sinceModelAudioMs = 50L,
                inputAmp = 0.06f,
                playbackAmp = 0.35f
            )
        )
        // Loud user barge-in passes straight through untouched
        assertFalse(
            com.lyra.ai.core.voice.AudioStreamManager.shouldDuckForEcho(
                aecEnabled = false,
                sinceModelAudioMs = 50L,
                inputAmp = 0.28f,
                playbackAmp = 0.35f
            )
        )
        // Outside echo tail never ducks
        assertFalse(
            com.lyra.ai.core.voice.AudioStreamManager.shouldDuckForEcho(
                aecEnabled = false,
                sinceModelAudioMs = 500L,
                inputAmp = 0.02f,
                playbackAmp = 0.35f
            )
        )

        val pcm = shortArrayOf(1000, -1000, 10_000, -10_000)
        com.lyra.ai.core.voice.AudioStreamManager.attenuatePcm16InPlace(pcm, pcm.size, 0.2f)
        assertEquals(200.toShort(), pcm[0])
        assertEquals((-200).toShort(), pcm[1])
        assertEquals(2000.toShort(), pcm[2])
        assertEquals((-2000).toShort(), pcm[3])
    }

    @Test
    fun `gemini live setup includes tuned VAD sensitivity and prefix padding with fallback toggle`() {
        val client = GeminiLiveClient()
        val tunedVad = client.buildSetupMessage(
            modelId = "gemini-4-live",
            voiceName = "Aoede",
            pauseAfterSpeak = PauseAfterSpeak.AUTO,
            systemInstruction = "Be helpful.",
            affectiveVoice = true,
            includeAffectiveField = false,
            includeTunedVadFields = true
        ).getJSONObject("setup")
            .getJSONObject("realtimeInputConfig")
            .getJSONObject("automaticActivityDetection")

        assertFalse(tunedVad.getBoolean("disabled"))
        assertEquals("START_SENSITIVITY_HIGH", tunedVad.getString("startOfSpeechSensitivity"))
        assertEquals("END_SENSITIVITY_HIGH", tunedVad.getString("endOfSpeechSensitivity"))
        assertEquals(240, tunedVad.getInt("prefixPaddingMs"))
        assertEquals(700, tunedVad.getInt("silenceDurationMs"))

        val fallbackVad = client.buildSetupMessage(
            modelId = "gemini-4-live",
            voiceName = "Aoede",
            pauseAfterSpeak = PauseAfterSpeak.AUTO,
            systemInstruction = "Be helpful.",
            affectiveVoice = true,
            includeAffectiveField = false,
            includeTunedVadFields = false
        ).getJSONObject("setup")
            .getJSONObject("realtimeInputConfig")
            .getJSONObject("automaticActivityDetection")

        assertFalse(fallbackVad.has("startOfSpeechSensitivity"))
        assertFalse(fallbackVad.has("endOfSpeechSensitivity"))
        assertFalse(fallbackVad.has("prefixPaddingMs"))
        assertEquals(700, fallbackVad.getInt("silenceDurationMs"))
    }

    @Test
    fun `tuned VAD unsupported cache survives clearCachedLiveModel and clears on clearCapabilityCache`() {
        GeminiLiveClient.clearCapabilityCache()
        GeminiLiveClient.clearCachedLiveModel()
        assertFalse(GeminiLiveClient.isTunedVadUnsupported("gemini-4-live"))
        GeminiLiveClient.markTunedVadUnsupported("Gemini-4-Live")
        assertTrue(GeminiLiveClient.isTunedVadUnsupported("gemini-4-live"))
        assertTrue("gemini-4-live" in GeminiLiveClient.getUnsupportedTunedVadModels())
        GeminiLiveClient.clearCachedLiveModel()
        assertTrue(GeminiLiveClient.isTunedVadUnsupported("gemini-4-live"))
        GeminiLiveClient.clearCapabilityCache()
        assertFalse(GeminiLiveClient.isTunedVadUnsupported("gemini-4-live"))
    }

    @Test
    fun `audio source mode and flatline detector helpers behave accurately`() {
        val comm = android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION
        val rec = android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION
        val mic = android.media.MediaRecorder.AudioSource.MIC

        assertTrue(com.lyra.ai.core.voice.AudioStreamManager.shouldUseCommunicationMode(comm))
        assertFalse(com.lyra.ai.core.voice.AudioStreamManager.shouldUseCommunicationMode(rec))
        assertFalse(com.lyra.ai.core.voice.AudioStreamManager.shouldUseCommunicationMode(mic))

        assertFalse(com.lyra.ai.core.voice.AudioStreamManager.isFlatlineZero(rms = 0.0f, consecutiveZeroFrames = 89, thresholdFrames = 90))
        assertTrue(com.lyra.ai.core.voice.AudioStreamManager.isFlatlineZero(rms = 0.0f, consecutiveZeroFrames = 90, thresholdFrames = 90))
        assertFalse(com.lyra.ai.core.voice.AudioStreamManager.isFlatlineZero(rms = 0.01f, consecutiveZeroFrames = 120, thresholdFrames = 90))
    }

    @Test
    fun `voice presets map to recommended live models and respect manual override`() {
        assertEquals("gemini-3.1-flash-live-preview", com.lyra.ai.core.data.VoicePreset.SWIFT.recommendedLiveModel)
        assertEquals("gemini-live-1", com.lyra.ai.core.data.VoicePreset.SOUL.recommendedLiveModel)
        assertEquals("gemini-3.8-live", com.lyra.ai.core.data.VoicePreset.MIND.recommendedLiveModel)

        val autoPrefs = com.lyra.ai.core.data.UserPrefs(
            voicePreset = com.lyra.ai.core.data.VoicePreset.SWIFT,
            liveVoiceModelId = "gemini-4-live",
            liveModelManualOverride = false
        )
        assertEquals("gemini-3.1-flash-live-preview", autoPrefs.effectiveLiveModelId())

        val overridePrefs = autoPrefs.copy(liveModelManualOverride = true)
        assertEquals("gemini-4-live", overridePrefs.effectiveLiveModelId())
    }

    @Test
    fun `buildLiveCandidateModels excludes failed models case-insensitively`() {
        val candidates = GeminiLiveClient.buildLiveCandidateModels(
            preferredModelId = "gemini-4-live",
            discovered = listOf("gemini-live-1", "gemini-3.8-live", "gemini-3.1-flash-live-preview"),
            cachedWorkingModelId = "gemini-4-live",
            excludedModels = setOf("GEMINI-4-LIVE", "gemini-3.8-live")
        )
        assertFalse(candidates.any { it.equals("gemini-4-live", ignoreCase = true) })
        assertFalse(candidates.any { it.equals("gemini-3.8-live", ignoreCase = true) })
        assertEquals("gemini-live-1", candidates.first())
    }

    @Test
    fun `shouldSkipAlternateApiVersion skips only timeouts and default live model is gemini-live-1`() {
        assertEquals("gemini-live-1", GeminiLiveClient.DEFAULT_LIVE_MODEL)
        assertTrue(GeminiLiveClient.shouldSkipAlternateApiVersion("Handshake timeout (gemini-3.8-live @ v1beta)"))
        assertTrue(GeminiLiveClient.shouldSkipAlternateApiVersion("Connection timed out"))
        assertFalse(GeminiLiveClient.shouldSkipAlternateApiVersion("Selected live model available nahi hai (404)"))
        assertFalse(GeminiLiveClient.shouldSkipAlternateApiVersion("WS 1008: Model not found"))
    }

    @Test
    fun `lastKnownGoodModelId survives clearCachedLiveModel and resets on clearCapabilityCache`() {
        GeminiLiveClient.clearCapabilityCache()
        GeminiLiveClient.lastVerifiedModelId = "gemini-live-1"
        GeminiLiveClient.lastKnownGoodModelId = "gemini-live-1"

        GeminiLiveClient.clearCachedLiveModel()
        assertEquals(null, GeminiLiveClient.lastVerifiedModelId)
        assertEquals("gemini-live-1", GeminiLiveClient.lastKnownGoodModelId)

        GeminiLiveClient.clearCapabilityCache()
        assertEquals(null, GeminiLiveClient.lastKnownGoodModelId)
    }

    @Test
    fun `silent model watchdog rotates only after sustained loud speech with no reply`() {
        assertFalse(
            com.lyra.ai.core.voice.LyraLiveService.shouldRotateSilentModel(
                loudSpeechFrames = 0,
                firstLoudSpeechMs = 0L,
                nowMs = 15_000L
            )
        )
        assertFalse(
            com.lyra.ai.core.voice.LyraLiveService.shouldRotateSilentModel(
                loudSpeechFrames = 24,
                firstLoudSpeechMs = 1_000L,
                nowMs = 15_000L
            )
        )
        assertFalse(
            com.lyra.ai.core.voice.LyraLiveService.shouldRotateSilentModel(
                loudSpeechFrames = 30,
                firstLoudSpeechMs = 1_000L,
                nowMs = 8_000L
            )
        )
        assertTrue(
            com.lyra.ai.core.voice.LyraLiveService.shouldRotateSilentModel(
                loudSpeechFrames = 25,
                firstLoudSpeechMs = 1_000L,
                nowMs = 10_000L
            )
        )
    }
}


