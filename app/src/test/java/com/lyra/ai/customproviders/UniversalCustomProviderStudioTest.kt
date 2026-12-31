package com.lyra.ai.customproviders

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.lyra.ai.core.customproviders.engine.ProtocolAdapterRegistry
import com.lyra.ai.core.customproviders.engine.UniversalCustomApiEngine
import com.lyra.ai.core.customproviders.integration.CommonModelInvoker
import com.lyra.ai.core.customproviders.model.AuthType
import com.lyra.ai.core.customproviders.model.CapabilitySource
import com.lyra.ai.core.customproviders.model.CustomModelEntry
import com.lyra.ai.core.customproviders.model.CustomProviderConfig
import com.lyra.ai.core.customproviders.model.GenerationParams
import com.lyra.ai.core.customproviders.model.ProtocolType
import com.lyra.ai.core.customproviders.model.ProviderExportBundle
import com.lyra.ai.core.customproviders.model.UniversalStreamEvent
import com.lyra.ai.core.customproviders.security.CustomProviderSecretVault
import com.lyra.ai.core.customproviders.security.EndpointSecurityValidator
import com.lyra.ai.core.customproviders.security.StudioSecretRedactor
import com.lyra.ai.core.customproviders.storage.CustomProviderRepository
import com.lyra.ai.core.customproviders.storage.StudioPreferencesStore
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.data.db.LyraDatabase
import com.lyra.ai.core.llm.GeminiClient
import com.lyra.ai.core.llm.LlmAttachment
import com.lyra.ai.core.llm.LlmMessage
import com.lyra.ai.core.llm.LlmProviderType
import com.lyra.ai.core.llm.LlmRouter
import com.lyra.ai.core.llm.StreamEvent
import com.lyra.ai.core.security.ApiKeyStore
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UniversalCustomProviderStudioTest {

    private lateinit var context: Context
    private lateinit var db: LyraDatabase
    private lateinit var vault: CustomProviderSecretVault
    private lateinit var prefsStore: StudioPreferencesStore
    private lateinit var repository: CustomProviderRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LyraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        vault = CustomProviderSecretVault(context, inMemoryFallbackForTests = true)
        prefsStore = StudioPreferencesStore(context)
        repository = CustomProviderRepository(db.lyraDao(), vault, prefsStore)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun roomMigration5To6_preservesV5DataAndCreatesStudioTables() {
        val dbFile = File(context.cacheDir, "migration_test_${System.nanoTime()}.db")
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(sqLiteDb: SupportSQLiteDatabase) {
                        sqLiteDb.execSQL("CREATE TABLE IF NOT EXISTS chat_sessions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, parentSessionId INTEGER, branchFromMessageId INTEGER)")
                        sqLiteDb.execSQL("INSERT INTO chat_sessions (id, title, createdAt, updatedAt) VALUES (1, 'Preserved V5 Chat', 100, 200)")
                    }
                    override fun onUpgrade(sqLiteDb: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val rawDb = helper.writableDatabase
        LyraDatabase.MIGRATION_5_6.migrate(rawDb)

        rawDb.query("SELECT title FROM chat_sessions WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Preserved V5 Chat", c.getString(0))
        }
        val expectedTables = listOf(
            "custom_providers",
            "custom_models",
            "provider_console_logs",
            "provider_usage_records",
            "playground_history"
        )
        expectedTables.forEach { table ->
            rawDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='$table'").use { c ->
                assertTrue("Missing table $table after MIGRATION_5_6", c.moveToFirst())
            }
        }
        rawDb.close()
        helper.close()
        dbFile.delete()
    }

    @Test
    fun customVault_isStrictlyIsolatedFromGeminiKeys_andRedactsSecrets() = runBlocking {
        val apiKeyStore = ApiKeyStore(context)
        val customSecret = "sk-custom-super-secret-998877"
        val savedMask = vault.saveSecret("prov_1", customSecret).getOrThrow()

        assertTrue(savedMask.endsWith("8877"))
        assertEquals(customSecret, vault.getSecret("prov_1"))
        assertFalse(apiKeyStore.hasGeminiKey())
        assertNull(apiKeyStore.getGeminiKey())

        val rawLog = "Authorization: Bearer $customSecret url=https://api.example.com/v1?key=$customSecret"
        val redacted = StudioSecretRedactor.redact(rawLog, customSecret, "key")
        assertFalse(redacted.contains(customSecret))
        assertTrue(redacted.contains("[REDACTED"))
    }

    @Test
    fun endpointSecurityValidator_blocksSsrfHttpUserinfoAndTracksTrust() {
        assertFalse(EndpointSecurityValidator.validateUrl("http://api.example.com/v1", enforceHttps = true).valid)
        assertFalse(EndpointSecurityValidator.validateUrl("https://127.0.0.1/v1", blockPrivateNetworks = true).valid)
        assertFalse(EndpointSecurityValidator.validateUrl("https://169.254.169.254/latest/meta-data", blockPrivateNetworks = true).valid)
        assertFalse(EndpointSecurityValidator.validateUrl("https://192.168.1.50/v1", blockPrivateNetworks = true).valid)
        assertFalse(EndpointSecurityValidator.validateUrl("https://[::1]/v1", blockPrivateNetworks = true).valid)
        assertFalse(EndpointSecurityValidator.validateUrl("https://user:pass@api.example.com/v1").valid)
        assertTrue(EndpointSecurityValidator.validateUrl("https://api.example.com/v1").valid)

        val p = CustomProviderConfig(
            id = "p_trust",
            name = "Trusted API",
            baseUrl = "https://api.example.com/v1",
            endpointTrustConfirmed = true,
            trustedEndpointSignature = CustomProviderConfig(
                id = "p_trust",
                name = "Trusted API",
                baseUrl = "https://api.example.com/v1"
            ).endpointSignature()
        )
        assertTrue(EndpointSecurityValidator.isEndpointTrustSatisfied(p, willSendSecret = true))
        val modified = p.copy(baseUrl = "https://evil.example.com/v1")
        assertFalse(EndpointSecurityValidator.isEndpointTrustSatisfied(modified, willSendSecret = true))
    }

    @Test
    fun protocolAdapters_prepareAndParseAllFiveProtocolsAccurately() {
        val history = listOf(LlmMessage("user", "Hello AI"))
        val params = GenerationParams(temperature = 0.4f, maxOutputTokens = 256, streamResponse = false)

        // 1. OpenAI Chat Completions
        val oaiCfg = CustomProviderConfig("oai", "OAI", baseUrl = "https://api.oai.test/v1", protocol = ProtocolType.OPENAI_CHAT_COMPLETIONS)
        val oaiAdapter = ProtocolAdapterRegistry.get(ProtocolType.OPENAI_CHAT_COMPLETIONS)
        val oaiReq = oaiAdapter.prepareChatRequest(oaiCfg, "k-1", "m-1", "sys", history, params, false)
        assertTrue(oaiReq.url.endsWith("/v1/chat/completions"))
        assertEquals("Bearer k-1", oaiReq.headers["Authorization"])
        val oaiParsed = oaiAdapter.parseFullResponse(oaiCfg, """{"choices":[{"message":{"content":"Hi from OAI"}}],"usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}""").getOrThrow()
        assertEquals("Hi from OAI", oaiParsed.text)
        assertEquals(15, oaiParsed.usage.totalTokens)

        // 2. OpenAI Responses
        val respCfg = CustomProviderConfig("resp", "Resp", baseUrl = "https://api.oai.test/v1", protocol = ProtocolType.OPENAI_RESPONSES)
        val respAdapter = ProtocolAdapterRegistry.get(ProtocolType.OPENAI_RESPONSES)
        val respReq = respAdapter.prepareChatRequest(respCfg, "k-2", "m-2", "sys", history, params, false)
        assertTrue(respReq.url.endsWith("/v1/responses"))
        val respParsed = respAdapter.parseFullResponse(respCfg, """{"output":[{"content":[{"type":"output_text","text":"Hi from Responses"}]}],"usage":{"input_tokens":8,"output_tokens":4,"total_tokens":12}}""").getOrThrow()
        assertEquals("Hi from Responses", respParsed.text)
        assertEquals(12, respParsed.usage.totalTokens)

        // 3. Anthropic Messages
        val antCfg = CustomProviderConfig("ant", "Ant", baseUrl = "https://api.ant.test/v1", authType = AuthType.API_KEY_HEADER, authHeaderName = "x-api-key", authHeaderPrefix = "", protocol = ProtocolType.ANTHROPIC_MESSAGES)
        val antAdapter = ProtocolAdapterRegistry.get(ProtocolType.ANTHROPIC_MESSAGES)
        val antReq = antAdapter.prepareChatRequest(antCfg, "k-ant", "claude-custom", "sys", history, params, false)
        assertEquals("k-ant", antReq.headers["x-api-key"])
        assertEquals("2023-06-01", antReq.headers["anthropic-version"])
        val antParsed = antAdapter.parseFullResponse(antCfg, """{"content":[{"type":"text","text":"Hi from Anthropic"}],"usage":{"input_tokens":11,"output_tokens":6}}""").getOrThrow()
        assertEquals("Hi from Anthropic", antParsed.text)
        assertEquals(17, antParsed.usage.totalTokens)

        // 4. Gemini Native REST
        val gemCfg = CustomProviderConfig("gem", "Gem", baseUrl = "https://api.gem.test/v1beta", authType = AuthType.QUERY_PARAM, authQueryParamName = "key", protocol = ProtocolType.GEMINI_NATIVE)
        val gemAdapter = ProtocolAdapterRegistry.get(ProtocolType.GEMINI_NATIVE)
        val gemReq = gemAdapter.prepareChatRequest(gemCfg, "k-gem", "gem-model", "sys", history, params, false)
        assertTrue(gemReq.url.contains("/models/gem-model:generateContent"))
        assertTrue(gemReq.url.contains("key=k-gem"))
        val gemParsed = gemAdapter.parseFullResponse(gemCfg, """{"candidates":[{"content":{"parts":[{"text":"Hi from Gemini"}]}}],"usageMetadata":{"promptTokenCount":5,"candidatesTokenCount":9,"totalTokenCount":14}}""").getOrThrow()
        assertEquals("Hi from Gemini", gemParsed.text)
        assertEquals(14, gemParsed.usage.totalTokens)

        // 5. Custom REST with template & custom path
        val cusCfg = CustomProviderConfig(
            id = "cus",
            name = "CustomProprietary",
            baseUrl = "https://api.custom.test",
            protocol = ProtocolType.CUSTOM_REST_HTTP,
            chatEndpoint = "/v2/infer",
            requestBodyTemplate = """{"q":"{{prompt}}","sys":"{{system}}","m":"{{model}}"}""",
            responseExtractPath = "payload.answer",
            errorMessagePath = "fault.reason"
        )
        val cusAdapter = ProtocolAdapterRegistry.get(ProtocolType.CUSTOM_REST_HTTP)
        val cusReq = cusAdapter.prepareChatRequest(cusCfg, "k-cus", "my-m", "be brief", history, params, false)
        assertTrue(cusReq.bodyJson!!.contains("\"q\":\"Hello AI\""))
        val cusParsed = cusAdapter.parseFullResponse(cusCfg, """{"payload":{"answer":"Custom OK"}}""").getOrThrow()
        assertEquals("Custom OK", cusParsed.text)
        assertEquals("HTTP 400: Bad field", cusAdapter.parseErrorMessage(cusCfg, 400, """{"fault":{"reason":"Bad field"}}"""))
    }

    @Test
    fun modelDiscovery_neverInventsCapabilitiesFromModelName() {
        val adapter = ProtocolAdapterRegistry.get(ProtocolType.OPENAI_CHAT_COMPLETIONS)
        val cfg = CustomProviderConfig("p1", "Gateway", baseUrl = "https://api.gw.test/v1")

        // Model name looks multimodal, but payload gives ZERO capability fields -> MUST stay null (Unknown)!
        val rawNoMeta = """
            {
              "data": [
                {"id": "gpt-4o-vision-audio-tools-pro", "owned_by": "test"},
                {
                  "id": "documented-model",
                  "context_length": 128000,
                  "max_output_tokens": 8192,
                  "architecture": {"input_modalities": ["text", "image"]},
                  "supports_tools": true
                }
              ]
            }
        """.trimIndent()
        val parsed = adapter.parseDiscoveredModels(cfg, rawNoMeta).getOrThrow()
        assertEquals(2, parsed.size)

        val undocumented = parsed[0]
        assertEquals(CapabilitySource.UNVERIFIED, undocumented.capabilitySource)
        assertNull(undocumented.supportsVision)
        assertNull(undocumented.supportsAudio)
        assertNull(undocumented.supportsTools)
        assertNull(undocumented.contextWindow)

        val documented = parsed[1]
        assertEquals(CapabilitySource.API_DISCOVERED, documented.capabilitySource)
        assertEquals(true, documented.supportsVision)
        assertEquals(false, documented.supportsAudio)
        assertEquals(true, documented.supportsTools)
        assertEquals(128000, documented.contextWindow)
        assertEquals(8192, documented.maxOutputTokens)
    }

    @Test
    fun universalEngine_streamsSseRedactsSecretsAndBlocksUntrustedOrRedirects() = runBlocking {
        val secretToken = "sk-live-secret-123456"
        val provider = CustomProviderConfig(
            id = "prov_sse",
            name = "SSE Gateway",
            baseUrl = "https://api.sse.test/v1",
            protocol = ProtocolType.OPENAI_CHAT_COMPLETIONS
        )
        repository.saveProvider(provider, newSecret = secretToken).getOrThrow()

        var redirectMode = false
        val fakeClient = OkHttpClient.Builder()
            .followRedirects(false)
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                if (redirectMode) {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "https://evil-redirect.test/leak")
                        .body("".toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    val ssePayload = buildString {
                        appendLine("""data: {"choices":[{"delta":{"content":"Hello "}}]}""")
                        appendLine()
                        appendLine("""data: {"choices":[{"delta":{"content":"World"}}]}""")
                        appendLine()
                        appendLine("""data: {"choices":[],"usage":{"prompt_tokens":9,"completion_tokens":2,"total_tokens":11}}""")
                        appendLine()
                        appendLine("data: [DONE]")
                    }
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "text/event-stream")
                        .body(ssePayload.toResponseBody("text/event-stream".toMediaType()))
                        .build()
                }
            })
            .build()

        val engine = UniversalCustomApiEngine(repository, baseHttpClient = fakeClient, resolveDnsForSsrf = false)

        // 1. Must require explicit endpoint confirmation before sending credentials
        val untrustedEvents = engine.streamExecution(
            providerId = provider.id,
            modelId = "custom-model",
            systemInstruction = "sys",
            history = listOf(LlmMessage("user", "hi")),
            params = GenerationParams(streamResponse = true)
        ).toList()
        assertTrue(untrustedEvents.any { it is UniversalStreamEvent.Failed && it.message.contains("ENDPOINT_TRUST_REQUIRED") })

        // 2. Confirm trust -> SSE streams & redacts logs
        repository.confirmEndpointTrust(provider.id)
        val okEvents = engine.streamExecution(
            providerId = provider.id,
            modelId = "custom-model",
            systemInstruction = "sys",
            history = listOf(LlmMessage("user", "hi")),
            params = GenerationParams(streamResponse = true)
        ).toList()

        val completed = okEvents.filterIsInstance<UniversalStreamEvent.Completed>().single()
        assertEquals("Hello World", completed.fullText)
        assertEquals(11, completed.usage.totalTokens)

        val logs = db.lyraDao().getAllProviderConsoleLogs()
        assertTrue(logs.isNotEmpty())
        assertFalse(logs.first().redactedHeaders.contains(secretToken))

        // 3. Redirect blocked before credentials forward
        redirectMode = true
        val redirectEvents = engine.streamExecution(
            providerId = provider.id,
            modelId = "custom-model",
            systemInstruction = "sys",
            history = listOf(LlmMessage("user", "hi")),
            params = GenerationParams(streamResponse = true)
        ).toList()
        assertTrue(redirectEvents.any { it is UniversalStreamEvent.Failed && it.httpStatus == 302 })
    }

    @Test
    fun commonModelInvoker_integratesWithLlmRouterAndEnforcesFallbackAndVisionCaps() = runBlocking {
        val prefsRepo = PreferencesRepository(context)
        val apiKeyStore = ApiKeyStore(context)
        val llmRouter = LlmRouter(GeminiClient())

        val provider = CustomProviderConfig(
            id = "prov_lyra",
            name = "LYRA Custom GW",
            baseUrl = "https://api.lyra-gw.test/v1",
            protocol = ProtocolType.OPENAI_CHAT_COMPLETIONS
        )
        repository.saveProvider(provider, newSecret = "sk-lyra-test").getOrThrow()
        repository.confirmEndpointTrust(provider.id)
        repository.saveManualModel(
            CustomModelEntry(
                id = "${provider.id}::text-only-m",
                providerId = provider.id,
                modelId = "text-only-m",
                displayName = "Text Only Model",
                supportsVision = false,
                capabilitySource = CapabilitySource.DOCUMENTED_MANUAL
            )
        )
        prefsStore.setLyraRouting(true, provider.id, "text-only-m")
        prefsStore.setFallbackToGemini(false)

        val failClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(503)
                    .message("Service Unavailable")
                    .body("""{"error":{"message":"Upstream custom API down"}}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val engine = UniversalCustomApiEngine(repository, baseHttpClient = failClient, resolveDnsForSsrf = false)
        val invoker = CommonModelInvoker(repository, engine, llmRouter.geminiClient, apiKeyStore, prefsRepo)
        llmRouter.customStudioInvoker = invoker

        // Genuine error must surface when fallback is OFF
        val res = llmRouter.generateText(
            type = LlmProviderType.GEMINI,
            customBaseUrl = "",
            apiKey = "",
            modelId = "",
            systemInstruction = "sys",
            prompt = "hello"
        )
        assertTrue(res.isFailure)
        assertTrue(res.exceptionOrNull()?.message.orEmpty().contains("Upstream custom API down"))

        // Unsupported vision capability must produce honest error rather than silently dropping attachment
        val streamEvents = llmRouter.streamChat(
            type = LlmProviderType.GEMINI,
            customBaseUrl = "",
            apiKey = "",
            modelId = "",
            systemInstruction = "sys",
            history = listOf(
                LlmMessage(
                    role = "user",
                    text = "Describe this image",
                    attachment = LlmAttachment("pic.jpg", "image/jpeg", base64Data = "AQID")
                )
            )
        ).toList()
        assertTrue(streamEvents.any { it is StreamEvent.Error && it.message.contains("vision", ignoreCase = true) })

        // Regression check: updateProviderHealth & saveProvider edits must NEVER CASCADE-delete saved models
        val modelsAfterError = repository.getModelsForProvider(provider.id)
        assertEquals(1, modelsAfterError.size)
        assertEquals("text-only-m", modelsAfterError.first().modelId)
        repository.saveProvider(provider.copy(name = "LYRA Custom GW Updated")).getOrThrow()
        assertEquals(1, repository.getModelsForProvider(provider.id).size)
    }

    @Test
    fun universalEngine_cancellationEmitsCancelledAndLogsCancelledUsage() = runBlocking {
        val provider = CustomProviderConfig(
            id = "prov_cancel",
            name = "Cancel Provider",
            baseUrl = "https://api.cancel.test/v1",
            authType = AuthType.NONE,
            protocol = ProtocolType.OPENAI_CHAT_COMPLETIONS,
            endpointTrustConfirmed = true,
            trustedEndpointSignature = CustomProviderConfig(
                id = "prov_cancel",
                name = "Cancel Provider",
                baseUrl = "https://api.cancel.test/v1"
            ).endpointSignature()
        )
        repository.saveProvider(provider).getOrThrow()

        val pipe = okio.Pipe(8192)
        val hangingClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val buffered = pipe.sink.buffer()
                buffered.writeUtf8("""data: {"choices":[{"delta":{"content":"FirstChunk"}}]}""" + "\n\n")
                buffered.flush()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "text/event-stream")
                    .body(pipe.source.buffer().asResponseBody("text/event-stream".toMediaType(), -1L))
                    .build()
            }
            .build()

        val reqId = "req-cancel-1"
        val engine = UniversalCustomApiEngine(repository, baseHttpClient = hangingClient, resolveDnsForSsrf = false)
        val events = mutableListOf<UniversalStreamEvent>()
        engine.streamExecution(
            providerId = provider.id,
            modelId = "m-cancel",
            systemInstruction = "sys",
            history = listOf(LlmMessage("user", "hi")),
            params = GenerationParams(streamResponse = true),
            savePlaygroundHistory = false,
            requestId = reqId
        ).collect { ev ->
            events.add(ev)
            if (ev is UniversalStreamEvent.Delta) {
                engine.cancelRequest(reqId)
                pipe.sink.close()
            }
        }

        assertTrue(events.any { it is UniversalStreamEvent.Cancelled })
        val logs = db.lyraDao().getAllProviderConsoleLogs()
        assertEquals("CANCELLED", logs.first().status)
    }

    @Test
    fun safeExportBundle_excludesSecretsAndResetsTrustOnImport() = runBlocking {
        val secret = "sk-never-export-me"
        val p = CustomProviderConfig(
            id = "prov_exp",
            name = "Exportable Provider",
            baseUrl = "https://api.export.test/v1"
        )
        repository.saveProvider(p, newSecret = secret).getOrThrow()
        repository.confirmEndpointTrust(p.id)
        repository.saveManualModel(
            CustomModelEntry("prov_exp::m1", "prov_exp", "m1", "M1")
        )

        val safeJson = repository.exportSafeBundleJson()
        assertFalse(safeJson.contains(secret))
        assertTrue(safeJson.contains("\"secretsIncluded\": false"))

        val imported = ProviderExportBundle.fromSafeJson(safeJson).getOrThrow()
        assertEquals(1, imported.providers.size)
        assertFalse(imported.providers.first().endpointTrustConfirmed)
        assertEquals(1, imported.models.size)
    }
}
