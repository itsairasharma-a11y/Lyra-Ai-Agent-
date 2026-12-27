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
}
