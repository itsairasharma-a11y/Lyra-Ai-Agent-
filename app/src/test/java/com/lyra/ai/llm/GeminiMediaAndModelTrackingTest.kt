package com.lyra.ai.llm

import com.lyra.ai.core.data.db.ChatMessageEntity
import com.lyra.ai.core.llm.GeminiMediaClient
import com.lyra.ai.core.llm.GeminiMediaClient.Companion.VideoPollOutcome
import com.lyra.ai.core.llm.StreamEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GeminiMediaAndModelTrackingTest {

    @Test
    fun parseGeneratedImageResponse_handlesInlineDataAndSkipsThoughtParts() {
        val body = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "thought": true,
                        "inlineData": {
                          "mimeType": "image/png",
                          "data": "VEhPVUdIVF9JTUFHRQ=="
                        }
                      },
                      {
                        "text": "Yeh rahi aapki sunset image."
                      },
                      {
                        "inlineData": {
                          "mimeType": "image/jpeg",
                          "data": "UkVBTF9JTUFHRQ=="
                        }
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = GeminiMediaClient.parseGeneratedImageResponse(body)
        assertNotNull(parsed)
        assertEquals("UkVBTF9JTUFHRQ==", parsed?.base64)
        assertEquals("image/jpeg", parsed?.mimeType)
        assertEquals("Yeh rahi aapki sunset image.", parsed?.caption)
    }

    @Test
    fun parseGeneratedImageResponse_handlesSnakeCaseInlineData() {
        val body = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      {
                        "inline_data": {
                          "mime_type": "image/webp",
                          "data": "V0VCUF9EQVRB"
                        }
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = GeminiMediaClient.parseGeneratedImageResponse(body)
        assertNotNull(parsed)
        assertEquals("V0VCUF9EQVRB", parsed?.base64)
        assertEquals("image/webp", parsed?.mimeType)
        assertEquals("", parsed?.caption)
    }

    @Test
    fun parseImagenPredictResponse_extractsBytesAndMime() {
        val body = """
            {
              "predictions": [
                {
                  "bytesBase64Encoded": "SU1BR0VOX0JZVEVT",
                  "mimeType": "image/png"
                }
              ]
            }
        """.trimIndent()

        val parsed = GeminiMediaClient.parseImagenPredictResponse(body)
        assertNotNull(parsed)
        assertEquals("SU1BR0VOX0JZVEVT", parsed?.base64)
        assertEquals("image/png", parsed?.mimeType)
    }

    @Test
    fun parseVideoOperationName_extractsOperationId() {
        val body = """{ "name": "models/veo-3.1-generate-001/operations/abc123" }"""
        assertEquals(
            "models/veo-3.1-generate-001/operations/abc123",
            GeminiMediaClient.parseVideoOperationName(body)
        )
        assertNull(GeminiMediaClient.parseVideoOperationName("""{ "done": false }"""))
    }

    @Test
    fun parseVideoOperationPoll_handlesPendingFailedAndCompletedFormats() {
        val pending = GeminiMediaClient.parseVideoOperationPoll("""{ "done": false }""")
        assertTrue(pending is VideoPollOutcome.Pending)

        val failed = GeminiMediaClient.parseVideoOperationPoll(
            """{ "done": true, "error": { "message": "Quota exceeded" } }"""
        )
        assertTrue(failed is VideoPollOutcome.Failed)
        assertEquals("Quota exceeded", (failed as VideoPollOutcome.Failed).message)

        val completedSamplesUri = GeminiMediaClient.parseVideoOperationPoll(
            """
            {
              "done": true,
              "response": {
                "generateVideoResponse": {
                  "generatedSamples": [
                    {
                      "video": {
                        "uri": "https://generativelanguage.googleapis.com/v1beta/files/vid1:download?alt=media",
                        "mimeType": "video/mp4"
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent()
        )
        assertTrue(completedSamplesUri is VideoPollOutcome.CompletedUri)
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/files/vid1:download?alt=media",
            (completedSamplesUri as VideoPollOutcome.CompletedUri).uri
        )

        val completedGeneratedVideos = GeminiMediaClient.parseVideoOperationPoll(
            """
            {
              "done": true,
              "response": {
                "generatedVideos": [
                  {
                    "video": {
                      "bytesBase64Encoded": "VklERU9fQllURVM=",
                      "mimeType": "video/mp4"
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )
        assertTrue(completedGeneratedVideos is VideoPollOutcome.CompletedBytes)
        assertEquals(
            "VklERU9fQllURVM=",
            (completedGeneratedVideos as VideoPollOutcome.CompletedBytes).base64
        )

        val completedPredictions = GeminiMediaClient.parseVideoOperationPoll(
            """
            {
              "done": true,
              "response": {
                "predictions": [
                  {
                    "bytesBase64Encoded": "UFJFRF9WSUQ=",
                    "mimeType": "video/mp4"
                  }
                ]
              }
            }
            """.trimIndent()
        )
        assertTrue(completedPredictions is VideoPollOutcome.CompletedBytes)
        assertEquals(
            "UFJFRF9WSUQ=",
            (completedPredictions as VideoPollOutcome.CompletedBytes).base64
        )
    }

    @Test
    fun isSafeGoogleApisUri_validatesHttpsAndExactGoogleApisDomain() {
        assertTrue(
            GeminiMediaClient.isSafeGoogleApisUri(
                "https://generativelanguage.googleapis.com/v1beta/files/123:download?alt=media"
            )
        )
        assertTrue(GeminiMediaClient.isSafeGoogleApisUri("https://googleapis.com/v1/file"))
        assertFalse(
            GeminiMediaClient.isSafeGoogleApisUri(
                "http://generativelanguage.googleapis.com/v1beta/files/123"
            )
        )
        assertFalse(
            GeminiMediaClient.isSafeGoogleApisUri(
                "https://googleapis.com.evil.com/steal"
            )
        )
        assertFalse(GeminiMediaClient.isSafeGoogleApisUri("https://evil-googleapis.com/steal"))
        assertFalse(GeminiMediaClient.isSafeGoogleApisUri(""))
    }

    @Test
    fun buildImageCandidateModels_prioritizesGeminiOverImagenForReferenceEdit() {
        val discovered = listOf(
            "imagen-4.0-generate-001",
            "gemini-2.5-flash-image"
        )
        val forEdit = GeminiMediaClient.buildImageCandidateModels(
            discovered = discovered,
            hasReferenceImage = true
        )
        val firstImagenIdx = forEdit.indexOfFirst { it.startsWith("imagen-") }
        val lastGeminiIdx = forEdit.indexOfLast { it.startsWith("gemini-") }
        assertTrue(firstImagenIdx > lastGeminiIdx)
    }

    @Test
    fun buildVideoCandidateModels_prioritizesVeo31Stable() {
        val discovered = listOf(
            "veo-2.0-generate-001",
            "veo-3.1-fast-generate-preview",
            "veo-3.1-generate-001"
        )
        val ordered = GeminiMediaClient.buildVideoCandidateModels(discovered)
        assertEquals("veo-3.1-generate-001", ordered.first())
    }

    @Test
    fun chatMessageEntity_and_modelSelectedEvent_preserveModelLabel() {
        val defaultMsg = ChatMessageEntity(sessionId = 1L, role = "user", content = "Hi")
        assertNull(defaultMsg.modelUsed)

        val modelMsg = ChatMessageEntity(
            sessionId = 1L,
            role = "model",
            content = "Hello!",
            modelUsed = "gemini-2.5-flash"
        )
        assertEquals("gemini-2.5-flash", modelMsg.modelUsed)

        val event = StreamEvent.ModelSelected("Live · gemini-live-2.5")
        assertEquals("Live · gemini-live-2.5", event.modelId)
    }

    @Test
    fun chatMediaIntentDetector_routesNaturalHinglishAndEnglishRequestsAndSkipsAppsOrQuestions() {
        val detector = com.lyra.ai.core.llm.ChatMediaIntentDetector
        val image = com.lyra.ai.core.llm.MediaIntent.IMAGE
        val video = com.lyra.ai.core.llm.MediaIntent.VIDEO
        val none = com.lyra.ai.core.llm.MediaIntent.NONE

        assertEquals(image, detector.detect("ek photo banao app ka logo ki"))
        assertEquals(image, detector.detect("photo banao logo lyra ai app ka"))
        assertEquals(image, detector.detect("create a futuristic city image"))
        assertEquals(image, detector.detect("draw a cute cat"))
        assertEquals(image, detector.detect("is photo ko anime style me badlo", hasImageAttachment = true))

        assertEquals(video, detector.detect("video banao"))
        assertEquals(video, detector.detect("ek rocket launch ka video banao"))
        assertEquals(video, detector.detect("animate this photo", hasImageAttachment = true))

        // Informational & coding requests must stay in normal chat / dev builder
        assertEquals(none, detector.detect("image kaise banate hain?"))
        assertEquals(none, detector.detect("logo generator app banao"))
        assertEquals(none, detector.detect("photo editor website banao"))
        assertEquals(none, detector.detect("aaj weather kaisa hai?"))
    }

    @Test
    fun taskDispatcher_doesNotHijackImageOrVideoRequestsAsBuildJobs() {
        assertFalse(com.lyra.ai.core.tools.TaskDispatcher.looksLikeActionRequest("ek photo banao app ka logo ki"))
        assertFalse(com.lyra.ai.core.tools.TaskDispatcher.looksLikeActionRequest("sunset video banao"))
        assertTrue(com.lyra.ai.core.tools.TaskDispatcher.looksLikeActionRequest("logo generator app banao"))
    }

    @Test
    fun parseMediaModelsPage_checksSupportedMethodsAndSkipsRetiredModels() {
        val body = """
            {
              "models": [
                {
                  "name": "models/imagen-3.0-generate-002",
                  "supportedGenerationMethods": ["predict"]
                },
                {
                  "name": "models/veo-2.0-generate-001",
                  "supportedGenerationMethods": ["predictLongRunning"]
                },
                {
                  "name": "models/imagen-4.0-generate-001",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/imagen-4.0-fast-generate-001",
                  "supportedGenerationMethods": ["predict"]
                },
                {
                  "name": "models/gemini-nano-banana-3",
                  "supportedGenerationMethods": ["generateContent"]
                },
                {
                  "name": "models/veo-3.1-generate-001",
                  "supportedGenerationMethods": ["predictLongRunning"]
                },
                {
                  "name": "models/veo-3.1-bad-method",
                  "supportedGenerationMethods": ["generateContent"]
                }
              ]
            }
        """.trimIndent()

        val page = GeminiMediaClient.parseMediaModelsPage(body)
        assertFalse("imagen-3.0-generate-002" in page.imageModels)
        assertFalse("imagen-4.0-generate-001" in page.imageModels) // lacks predict
        assertTrue("imagen-4.0-fast-generate-001" in page.imageModels)
        assertTrue("gemini-nano-banana-3" in page.imageModels)

        assertFalse("veo-2.0-generate-001" in page.videoModels)
        assertFalse("veo-3.1-bad-method" in page.videoModels) // lacks predictLongRunning
        assertTrue("veo-3.1-generate-001" in page.videoModels)
    }

    @Test
    fun summarizeMediaErrors_surfacesQuotaAndBillingBefore404() {
        val summary = GeminiMediaClient.summarizeMediaErrors(
            kind = "Image",
            errors = listOf(
                "gemini-2.5-flash-image" to "Rate limit / quota hit (429). Billing ya quota check karo.",
                "imagen-4.0-generate-001" to "models/imagen-4.0-generate-001 is not found (404)"
            )
        )
        assertTrue(summary.contains("gemini-2.5-flash-image"))
        assertTrue(summary.contains("429"))
        assertFalse(summary.contains("imagen-4.0-generate-001"))
    }

    @Test
    fun mediaGenerationRouter_prefersLocalImageProviderWhenRegistered() = kotlinx.coroutines.test.runTest {
        val cloudImage = object : com.lyra.ai.core.llm.ImageGenerationProvider {
            override val id = "cloud"
            override val displayLabel = "Cloud"
            override val isAvailable = true
            override suspend fun generateImage(
                apiKey: String,
                prompt: String,
                referenceImageBase64: String?,
                referenceImageMime: String?,
                onStatus: (String) -> Unit
            ) = Result.success(
                com.lyra.ai.core.llm.GeneratedImageResult(byteArrayOf(1), "image/png", "cloud", "cloud-model")
            )
        }
        val localImage = object : com.lyra.ai.core.llm.ImageGenerationProvider {
            override val id = "local_sd"
            override val displayLabel = "Local SD"
            override val isAvailable = true
            override suspend fun generateImage(
                apiKey: String,
                prompt: String,
                referenceImageBase64: String?,
                referenceImageMime: String?,
                onStatus: (String) -> Unit
            ) = Result.success(
                com.lyra.ai.core.llm.GeneratedImageResult(byteArrayOf(2), "image/png", "local", "local-sd-model")
            )
        }
        val dummyVideo = object : com.lyra.ai.core.llm.VideoGenerationProvider {
            override val id = "cloud_vid"
            override val displayLabel = "Cloud Vid"
            override val isAvailable = true
            override suspend fun generateVideo(
                apiKey: String,
                prompt: String,
                referenceImageBase64: String?,
                referenceImageMime: String?,
                onStatus: (String) -> Unit
            ) = Result.failure<com.lyra.ai.core.llm.GeneratedVideoResult>(IllegalStateException("none"))
        }

        val router = com.lyra.ai.core.llm.MediaGenerationRouter(cloudImage, dummyVideo)
        assertFalse(router.hasLocalImageProvider())
        assertEquals("cloud-model", router.generateImage("k", "cat").getOrThrow().modelUsed)

        router.registerLocalImageProvider(localImage)
        assertTrue(router.hasLocalImageProvider())
        assertEquals("Local SD", router.activeImageProviderLabel())
        assertEquals("local-sd-model", router.generateImage("", "cat").getOrThrow().modelUsed)
    }

    @Test
    fun chatMediaIntentDetector_ignoresPromptsTargetingExternalAiApps() {
        val detector = com.lyra.ai.core.llm.ChatMediaIntentDetector
        assertEquals(
            com.lyra.ai.core.llm.MediaIntent.NONE,
            detector.detect("tum chatgpt me LYRA AI ka ak logo image banao")
        )
        assertEquals(
            com.lyra.ai.core.llm.MediaIntent.NONE,
            detector.detect("gemini app par ek mountain photo banao")
        )
        assertEquals(
            com.lyra.ai.core.llm.MediaIntent.NONE,
            detector.detect("flow ai me cinematic dragon video banao")
        )
        assertEquals(
            com.lyra.ai.core.llm.MediaIntent.IMAGE,
            detector.detect("LYRA AI ka ak logo image banao")
        )
    }

    @Test
    fun geminiClient_streamChat_recoversFrom404ViaFallbackAndLazyModelDiscovery() = kotlinx.coroutines.test.runTest {
        com.lyra.ai.core.llm.GeminiClient.clearCooldowns()
        com.lyra.ai.core.llm.GeminiClient.cachedAccountModelIds = emptyList()
        com.lyra.ai.core.llm.GeminiClient.lastVerifiedChatModelId = null

        val seenUrls = mutableListOf<String>()
        val client = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                seenUrls += url
                when {
                    url.contains("/models?pageSize=") -> okhttp3.Response.Builder()
                        .request(req).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                        .body(
                            with(okhttp3.ResponseBody.Companion) {
                                """
                                {
                                  "models": [
                                    {
                                      "name": "models/gemini-2.5-flash",
                                      "displayName": "Gemini 2.5 Flash",
                                      "supportedGenerationMethods": ["generateContent"]
                                    }
                                  ]
                                }
                                """.trimIndent().toResponseBody(
                                    with(okhttp3.MediaType.Companion) { "application/json".toMediaType() }
                                )
                            }
                        )
                        .build()

                    url.contains("/models/gemini-2.5-flash:streamGenerateContent") -> {
                        val sse = "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Sab theek hai!\"}]}}]}\n\n"
                        okhttp3.Response.Builder()
                            .request(req).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                            .body(
                                with(okhttp3.ResponseBody.Companion) {
                                    sse.toResponseBody(
                                        with(okhttp3.MediaType.Companion) { "text/event-stream".toMediaType() }
                                    )
                                }
                            )
                            .build()
                    }

                    else -> okhttp3.Response.Builder()
                        .request(req).protocol(okhttp3.Protocol.HTTP_1_1).code(404).message("Not Found")
                        .body(
                            with(okhttp3.ResponseBody.Companion) {
                                """{"error":{"message":"Model not found"}}""".toResponseBody(
                                    with(okhttp3.MediaType.Companion) { "application/json".toMediaType() }
                                )
                            }
                        )
                        .build()
                }
            }
            .build()

        val gemini = com.lyra.ai.core.llm.GeminiClient(okHttpClient = client)
        val events = mutableListOf<StreamEvent>()
        gemini.streamChat(
            apiKey = "AIzaTestKey123",
            modelId = "gemini-3.5-flash-lite",
            systemInstruction = "Help concisely",
            history = listOf(com.lyra.ai.core.llm.LlmMessage("user", "tum kya kar rahe ho"))
        ).collect { events += it }

        val selected = events.filterIsInstance<StreamEvent.ModelSelected>().map { it.modelId }
        val text = events.filterIsInstance<StreamEvent.Delta>().joinToString("") { it.text }
        assertEquals(listOf("gemini-2.5-flash"), selected)
        assertEquals("Sab theek hai!", text)
        assertTrue(events.last() is StreamEvent.Done)
        assertTrue(seenUrls.any { it.contains("gemini-3.5-flash-lite") })
        assertTrue(seenUrls.any { it.contains("/models?pageSize=") })
        com.lyra.ai.core.llm.GeminiClient.clearCooldowns()
    }
}
