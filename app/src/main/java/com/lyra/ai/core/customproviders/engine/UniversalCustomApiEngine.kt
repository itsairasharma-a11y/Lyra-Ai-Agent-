package com.lyra.ai.core.customproviders.engine

import com.lyra.ai.core.customproviders.model.AuthType
import com.lyra.ai.core.customproviders.model.ConsoleLogItem
import com.lyra.ai.core.customproviders.model.CustomModelEntry
import com.lyra.ai.core.customproviders.model.CustomProviderConfig
import com.lyra.ai.core.customproviders.model.GenerationParams
import com.lyra.ai.core.customproviders.model.ModelDiscoveryOutcome
import com.lyra.ai.core.customproviders.model.PlaygroundHistoryItem
import com.lyra.ai.core.customproviders.model.ProviderHealthStatus
import com.lyra.ai.core.customproviders.model.StudioPreferences
import com.lyra.ai.core.customproviders.model.UniversalExecutionPreview
import com.lyra.ai.core.customproviders.model.UniversalStreamEvent
import com.lyra.ai.core.customproviders.model.UniversalTokenUsage
import com.lyra.ai.core.customproviders.model.UsageRecordItem
import com.lyra.ai.core.customproviders.security.EndpointSecurityValidator
import com.lyra.ai.core.customproviders.security.StudioSecretRedactor
import com.lyra.ai.core.customproviders.storage.CustomProviderRepository
import com.lyra.ai.core.llm.LlmMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

class UniversalCustomApiEngine(
    private val repository: CustomProviderRepository,
    baseHttpClient: OkHttpClient? = null,
    private val resolveDnsForSsrf: Boolean = true
) {
    private val activeCalls = ConcurrentHashMap<String, Call>()

    private val client: OkHttpClient = baseHttpClient ?: OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun buildPreview(
        config: CustomProviderConfig,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        params: GenerationParams,
        stream: Boolean
    ): UniversalExecutionPreview {
        val adapter = ProtocolAdapterRegistry.get(config.protocol)
        val hasVaultSecret = repository.vault.hasSecret(config.id)
        val dummySecret = if (hasVaultSecret && config.authType != AuthType.NONE) "••••••••" else null
        val prepared = adapter.prepareChatRequest(
            config = config,
            secret = dummySecret,
            modelId = modelId,
            systemInstruction = systemInstruction,
            history = history,
            params = params,
            stream = stream && config.supportsStreamingOverride && config.protocol.supportsSseStreaming
        )
        return UniversalExecutionPreview(
            method = prepared.method,
            redactedUrl = StudioSecretRedactor.redact(prepared.url, dummySecret, config.authQueryParamName),
            redactedHeaders = StudioSecretRedactor.redactHeaders(prepared.headers, dummySecret),
            redactedBody = StudioSecretRedactor.redact(prepared.bodyJson.orEmpty(), dummySecret, config.authQueryParamName),
            protocolLabel = config.protocol.label
        )
    }

    fun cancelRequest(requestId: String) {
        activeCalls.remove(requestId)?.cancel()
    }

    fun emergencyStopAll() {
        val snapshot = activeCalls.keys.toList()
        snapshot.forEach { key ->
            activeCalls.remove(key)?.cancel()
        }
    }

    fun streamExecution(
        providerId: String,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        params: GenerationParams,
        savePlaygroundHistory: Boolean = false,
        requestId: String = UUID.randomUUID().toString().take(12)
    ): Flow<UniversalStreamEvent> = callbackFlow {
        val startMs = System.currentTimeMillis()
        var currentCall: Call? = null
        val partialBuilder = StringBuilder()

        val job = launch(Dispatchers.IO) {
            val prefs = repository.prefsStore.getSnapshot()
            val config = repository.getProvider(providerId)
            if (config == null) {
                trySend(UniversalStreamEvent.Failed("Provider nahi mila ($providerId)."))
                close()
                return@launch
            }
            if (!config.enabled) {
                trySend(UniversalStreamEvent.Failed("${config.name} abhi disabled hai."))
                close()
                return@launch
            }
            val secret = repository.vault.getSecret(config.id)
            val willSendSecret = config.authType != AuthType.NONE && !secret.isNullOrBlank()
            if (config.authType != AuthType.NONE && secret.isNullOrBlank()) {
                val msg = "${config.name} ke liye API key save nahi hai."
                recordFailure(requestId, config, modelId, null, 0L, msg, "", "", "{}")
                trySend(UniversalStreamEvent.Failed(msg))
                close()
                return@launch
            }
            if (!EndpointSecurityValidator.isEndpointTrustSatisfied(config, willSendSecret)) {
                val msg = "ENDPOINT_TRUST_REQUIRED: ${config.name} ke naye/modified endpoint par key bhejne se pehle Trust Confirmation zaroori hai."
                trySend(UniversalStreamEvent.Failed(msg))
                close()
                return@launch
            }

            val configCheck = EndpointSecurityValidator.validateProviderConfig(
                config = config,
                enforceHttps = prefs.enforceHttpsOnly,
                blockPrivateNetworks = prefs.blockPrivateNetworks
            )
            if (!configCheck.valid) {
                recordFailure(requestId, config, modelId, null, 0L, configCheck.reason, config.baseUrl, "", "{}")
                trySend(UniversalStreamEvent.Failed(configCheck.reason))
                close()
                return@launch
            }

            val effectiveModel = modelId.trim()
            val modelMeta = repository.getModel(config.id, effectiveModel)
            val canStream = params.streamResponse &&
                config.supportsStreamingOverride &&
                config.protocol.supportsSseStreaming &&
                (modelMeta?.supportsStreaming != false)

            val adapter = ProtocolAdapterRegistry.get(config.protocol)
            val prepared = adapter.prepareChatRequest(
                config = config,
                secret = secret,
                modelId = effectiveModel,
                systemInstruction = systemInstruction,
                history = history,
                params = params,
                stream = canStream
            )

            val urlCheck = EndpointSecurityValidator.validateUrl(
                rawUrl = prepared.url,
                enforceHttps = prefs.enforceHttpsOnly,
                blockPrivateNetworks = prefs.blockPrivateNetworks,
                resolveDns = resolveDnsForSsrf
            )
            if (!urlCheck.valid) {
                recordFailure(requestId, config, effectiveModel, null, 0L, urlCheck.reason, prepared.url, prepared.bodyJson.orEmpty(), "{}")
                trySend(UniversalStreamEvent.Failed(urlCheck.reason))
                close()
                return@launch
            }

            val redactedUrl = StudioSecretRedactor.redact(prepared.url, secret, config.authQueryParamName)
            val redactedHeadersMap = StudioSecretRedactor.redactHeaders(prepared.headers, secret)
            val redactedHeadersJson = JSONObject(redactedHeadersMap).toString(2)
            val redactedBody = StudioSecretRedactor.redact(prepared.bodyJson.orEmpty(), secret, config.authQueryParamName)

            val preview = UniversalExecutionPreview(
                method = prepared.method,
                redactedUrl = redactedUrl,
                redactedHeaders = redactedHeadersMap,
                redactedBody = redactedBody,
                protocolLabel = config.protocol.label
            )
            trySend(UniversalStreamEvent.Started(preview))

            val perRequestClient = client.newBuilder()
                .callTimeout(config.timeoutSec.toLong(), TimeUnit.SECONDS)
                .readTimeout(config.timeoutSec.toLong(), TimeUnit.SECONDS)
                .build()

            val okRequest = buildOkHttpRequest(prepared)
            val attemptsAllowed = 1 + config.maxRetries.coerceIn(0, 4)
            var attempt = 0
            var completed = false

            while (attempt < attemptsAllowed && !completed) {
                attempt++
                val call = perRequestClient.newCall(okRequest)
                currentCall = call
                activeCalls[requestId] = call

                try {
                    val response = executeCallSuspend(call)
                    response.use { resp ->
                        val code = resp.code
                        if (code in 300..399) {
                            val loc = resp.header("Location").orEmpty()
                            val msg = "Redirect ($code -> ${StudioSecretRedactor.redact(loc, secret)}) blocked: API credentials cross-host redirects par forward nahi kiye jaate."
                            val latency = System.currentTimeMillis() - startMs
                            recordFailure(requestId, config, effectiveModel, code, latency, msg, redactedUrl, redactedBody, redactedHeadersJson)
                            trySend(UniversalStreamEvent.Failed(msg, code, latency))
                            completed = true
                            return@use
                        }

                        if (!resp.isSuccessful) {
                            val rawErr = resp.body?.string().orEmpty()
                            val redactedErrBody = StudioSecretRedactor.redact(rawErr, secret, config.authQueryParamName)
                            val retryable = (code == 429 || code >= 500) && attempt < attemptsAllowed
                            if (retryable) {
                                val retryAfterSec = resp.header("Retry-After")?.toLongOrNull()?.coerceIn(1L, 4L)
                                val backoffMs = retryAfterSec?.times(1000L) ?: (650L * attempt)
                                delay(backoffMs)
                                return@use
                            }
                            val parsedMsg = adapter.parseErrorMessage(config, code, redactedErrBody)
                            val latency = System.currentTimeMillis() - startMs
                            repository.updateProviderHealth(config.id, ProviderHealthStatus.ERROR, latency, parsedMsg)
                            recordFailure(
                                requestId, config, effectiveModel, code, latency,
                                parsedMsg, redactedUrl, redactedBody, redactedHeadersJson, redactedErrBody
                            )
                            if (savePlaygroundHistory) {
                                recordPlayground(
                                    config, effectiveModel, systemInstruction, history,
                                    parsedMsg, params, code, latency, 0, isError = true
                                )
                            }
                            trySend(UniversalStreamEvent.Failed(parsedMsg, code, latency, redactedErrBody))
                            completed = true
                            return@use
                        }

                        val contentType = resp.header("Content-Type").orEmpty()
                        val isEventStream = prepared.expectSseStream && contentType.contains("text/event-stream", ignoreCase = true)

                        if (isEventStream) {
                            val body = resp.body ?: error("Empty SSE stream body")
                            val source = body.source()
                            var currentEvent: String? = null
                            var latestUsage = UniversalTokenUsage()
                            val rawChunksLog = StringBuilder()

                            while (!source.exhausted()) {
                                if (call.isCanceled()) throw IOException("Canceled")
                                val line = source.readUtf8Line() ?: break
                                if (call.isCanceled()) throw IOException("Canceled")
                                if (line.isBlank()) {
                                    currentEvent = null
                                    continue
                                }
                                if (line.startsWith("event:", ignoreCase = true)) {
                                    currentEvent = line.substringAfter(':').trim()
                                    continue
                                }
                                if (line.startsWith("data:", ignoreCase = true)) {
                                    val data = line.substringAfter(':').trim()
                                    if (rawChunksLog.length < 4000) {
                                        rawChunksLog.appendLine(StudioSecretRedactor.redact(data, secret, config.authQueryParamName))
                                    }
                                    val parsed = adapter.parseStreamDataLine(config, currentEvent, data)
                                    if (parsed.errorMessage != null) {
                                        val latency = System.currentTimeMillis() - startMs
                                        val cleanErr = StudioSecretRedactor.redact(parsed.errorMessage, secret, config.authQueryParamName)
                                        repository.updateProviderHealth(config.id, ProviderHealthStatus.ERROR, latency, cleanErr)
                                        recordFailure(requestId, config, effectiveModel, code, latency, cleanErr, redactedUrl, redactedBody, redactedHeadersJson, rawChunksLog.toString())
                                        trySend(UniversalStreamEvent.Failed(cleanErr, code, latency, rawChunksLog.toString()))
                                        completed = true
                                        break
                                    }
                                    if (parsed.deltaText.isNotEmpty()) {
                                        partialBuilder.append(parsed.deltaText)
                                        trySend(UniversalStreamEvent.Delta(parsed.deltaText))
                                    }
                                    if (parsed.usage != null) {
                                        latestUsage = parsed.usage
                                        trySend(UniversalStreamEvent.UsageUpdate(latestUsage))
                                    }
                                    if (parsed.done) break
                                }
                            }
                            if (call.isCanceled()) throw IOException("Canceled")

                            if (!completed) {
                                val latency = System.currentTimeMillis() - startMs
                                val fullText = partialBuilder.toString()
                                val finalUsage = normalizeUsage(latestUsage, systemInstruction, history, fullText)
                                val cost = estimateCost(modelMeta, finalUsage)
                                repository.updateProviderHealth(config.id, ProviderHealthStatus.CONNECTED, latency, "")
                                repository.recordConsoleLog(
                                    ConsoleLogItem(
                                        requestId = requestId,
                                        providerId = config.id,
                                        providerName = config.name,
                                        modelId = effectiveModel,
                                        protocol = config.protocol.label,
                                        httpMethod = prepared.method,
                                        redactedUrl = redactedUrl,
                                        redactedHeaders = redactedHeadersJson,
                                        redactedRequestBody = redactedBody,
                                        redactedResponseBody = rawChunksLog.toString().take(4000),
                                        httpStatus = code,
                                        status = "SUCCESS",
                                        latencyMs = latency,
                                        promptTokens = finalUsage.promptTokens,
                                        completionTokens = finalUsage.completionTokens,
                                        totalTokens = finalUsage.totalTokens,
                                        errorDetail = ""
                                    )
                                )
                                repository.recordUsage(
                                    UsageRecordItem(
                                        providerId = config.id,
                                        providerName = config.name,
                                        modelId = effectiveModel,
                                        success = true,
                                        promptTokens = finalUsage.promptTokens,
                                        completionTokens = finalUsage.completionTokens,
                                        totalTokens = finalUsage.totalTokens,
                                        estimatedCostUsd = cost,
                                        latencyMs = latency
                                    )
                                )
                                if (savePlaygroundHistory) {
                                    recordPlayground(
                                        config, effectiveModel, systemInstruction, history,
                                        fullText, params, code, latency, finalUsage.totalTokens, isError = false
                                    )
                                }
                                trySend(UniversalStreamEvent.Completed(fullText, code, latency, finalUsage, rawChunksLog.toString().take(4000)))
                                completed = true
                            }
                        } else {
                            val rawBody = resp.body?.string().orEmpty()
                            val redactedResp = StudioSecretRedactor.redact(rawBody, secret, config.authQueryParamName)
                            val parsedRes = adapter.parseFullResponse(config, rawBody)
                            val latency = System.currentTimeMillis() - startMs
                            parsedRes.fold(
                                onSuccess = { ok ->
                                    val finalUsage = normalizeUsage(ok.usage, systemInstruction, history, ok.text)
                                    val cost = estimateCost(modelMeta, finalUsage)
                                    partialBuilder.append(ok.text)
                                    repository.updateProviderHealth(config.id, ProviderHealthStatus.CONNECTED, latency, "")
                                    repository.recordConsoleLog(
                                        ConsoleLogItem(
                                            requestId = requestId,
                                            providerId = config.id,
                                            providerName = config.name,
                                            modelId = effectiveModel,
                                            protocol = config.protocol.label,
                                            httpMethod = prepared.method,
                                            redactedUrl = redactedUrl,
                                            redactedHeaders = redactedHeadersJson,
                                            redactedRequestBody = redactedBody,
                                            redactedResponseBody = redactedResp.take(5000),
                                            httpStatus = code,
                                            status = "SUCCESS",
                                            latencyMs = latency,
                                            promptTokens = finalUsage.promptTokens,
                                            completionTokens = finalUsage.completionTokens,
                                            totalTokens = finalUsage.totalTokens,
                                            errorDetail = ""
                                        )
                                    )
                                    repository.recordUsage(
                                        UsageRecordItem(
                                            providerId = config.id,
                                            providerName = config.name,
                                            modelId = effectiveModel,
                                            success = true,
                                            promptTokens = finalUsage.promptTokens,
                                            completionTokens = finalUsage.completionTokens,
                                            totalTokens = finalUsage.totalTokens,
                                            estimatedCostUsd = cost,
                                            latencyMs = latency
                                        )
                                    )
                                    if (savePlaygroundHistory) {
                                        recordPlayground(
                                            config, effectiveModel, systemInstruction, history,
                                            ok.text, params, code, latency, finalUsage.totalTokens, isError = false
                                        )
                                    }
                                    trySend(UniversalStreamEvent.Delta(ok.text))
                                    trySend(UniversalStreamEvent.UsageUpdate(finalUsage))
                                    trySend(UniversalStreamEvent.Completed(ok.text, code, latency, finalUsage, redactedResp.take(5000)))
                                    completed = true
                                },
                                onFailure = { parseErr ->
                                    val msg = parseErr.message ?: "Response parsing failed."
                                    repository.updateProviderHealth(config.id, ProviderHealthStatus.ERROR, latency, msg)
                                    recordFailure(requestId, config, effectiveModel, code, latency, msg, redactedUrl, redactedBody, redactedHeadersJson, redactedResp)
                                    if (savePlaygroundHistory) {
                                        recordPlayground(
                                            config, effectiveModel, systemInstruction, history,
                                            msg, params, code, latency, 0, isError = true
                                        )
                                    }
                                    trySend(UniversalStreamEvent.Failed(msg, code, latency, redactedResp))
                                    completed = true
                                }
                            )
                        }
                    }
                } catch (ce: CancellationException) {
                    val latency = System.currentTimeMillis() - startMs
                    recordCancelled(requestId, config, effectiveModel, latency, redactedUrl, redactedBody, redactedHeadersJson, partialBuilder.toString())
                    trySend(UniversalStreamEvent.Cancelled(latency, partialBuilder.toString()))
                    throw ce
                } catch (ioe: IOException) {
                    val latency = System.currentTimeMillis() - startMs
                    if (call.isCanceled()) {
                        recordCancelled(requestId, config, effectiveModel, latency, redactedUrl, redactedBody, redactedHeadersJson, partialBuilder.toString())
                        trySend(UniversalStreamEvent.Cancelled(latency, partialBuilder.toString()))
                        completed = true
                    } else if (attempt < attemptsAllowed && partialBuilder.isEmpty()) {
                        delay(650L * attempt)
                    } else {
                        val msg = StudioSecretRedactor.redact(ioe.message ?: "Network connection error", secret, config.authQueryParamName)
                        repository.updateProviderHealth(config.id, ProviderHealthStatus.ERROR, latency, msg)
                        recordFailure(requestId, config, effectiveModel, null, latency, msg, redactedUrl, redactedBody, redactedHeadersJson)
                        trySend(UniversalStreamEvent.Failed(msg, null, latency))
                        completed = true
                    }
                } finally {
                    activeCalls.remove(requestId)
                }
            }
            close()
        }

        awaitClose {
            currentCall?.cancel()
            activeCalls.remove(requestId)
            job.cancel()
        }
    }.flowOn(Dispatchers.IO)

    suspend fun generateOnce(
        providerId: String,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        params: GenerationParams = GenerationParams(streamResponse = false)
    ): Result<ParsedCompletionResult> {
        var finalText: String? = null
        var finalUsage = UniversalTokenUsage()
        var errorMsg: String? = null

        streamExecution(
            providerId = providerId,
            modelId = modelId,
            systemInstruction = systemInstruction,
            history = history,
            params = params.copy(streamResponse = false),
            savePlaygroundHistory = false
        ).collect { ev ->
            when (ev) {
                is UniversalStreamEvent.Completed -> {
                    finalText = ev.fullText
                    finalUsage = ev.usage
                }
                is UniversalStreamEvent.Failed -> errorMsg = ev.message
                is UniversalStreamEvent.Cancelled -> errorMsg = "Request cancelled."
                else -> Unit
            }
        }

        return if (errorMsg != null) {
            Result.failure(IllegalStateException(errorMsg))
        } else {
            Result.success(ParsedCompletionResult(finalText.orEmpty(), finalUsage))
        }
    }

    suspend fun discoverModels(providerId: String): ModelDiscoveryOutcome = withContext(Dispatchers.IO) {
        val prefs = repository.prefsStore.getSnapshot()
        val config = repository.getProvider(providerId)
            ?: return@withContext ModelDiscoveryOutcome(false, message = "Provider nahi mila.")
        val secret = repository.vault.getSecret(config.id)
        val willSendSecret = config.authType != AuthType.NONE && !secret.isNullOrBlank()
        if (!EndpointSecurityValidator.isEndpointTrustSatisfied(config, willSendSecret)) {
            return@withContext ModelDiscoveryOutcome(
                false,
                message = "ENDPOINT_TRUST_REQUIRED: Model sync se pehle endpoint trust confirm karo."
            )
        }
        val adapter = ProtocolAdapterRegistry.get(config.protocol)
        val prepared = adapter.prepareModelsDiscoveryRequest(config, secret)
            ?: return@withContext ModelDiscoveryOutcome(false, message = "Is provider me Models Endpoint configure nahi hai. Manual model add karo.")

        val urlCheck = EndpointSecurityValidator.validateUrl(
            prepared.url,
            enforceHttps = prefs.enforceHttpsOnly,
            blockPrivateNetworks = prefs.blockPrivateNetworks,
            resolveDns = resolveDnsForSsrf
        )
        if (!urlCheck.valid) {
            return@withContext ModelDiscoveryOutcome(false, message = urlCheck.reason)
        }

        val startMs = System.currentTimeMillis()
        val call = client.newBuilder()
            .callTimeout(config.timeoutSec.toLong(), TimeUnit.SECONDS)
            .build()
            .newCall(buildOkHttpRequest(prepared))

        return@withContext try {
            executeCallSuspend(call).use { resp ->
                val latency = System.currentTimeMillis() - startMs
                val raw = resp.body?.string().orEmpty()
                val redactedBody = StudioSecretRedactor.redact(raw, secret, config.authQueryParamName)
                if (resp.code in 300..399) {
                    return@use ModelDiscoveryOutcome(false, message = "Redirect blocked (${resp.code}).", httpStatus = resp.code, latencyMs = latency)
                }
                if (!resp.isSuccessful) {
                    val errMsg = adapter.parseErrorMessage(config, resp.code, redactedBody)
                    repository.updateProviderHealth(config.id, ProviderHealthStatus.ERROR, latency, errMsg)
                    return@use ModelDiscoveryOutcome(false, message = errMsg, httpStatus = resp.code, latencyMs = latency)
                }
                adapter.parseDiscoveredModels(config, raw).fold(
                    onSuccess = { models ->
                        repository.upsertDiscoveredModels(config.id, models)
                        repository.updateProviderHealth(config.id, ProviderHealthStatus.CONNECTED, latency, "")
                        ModelDiscoveryOutcome(
                            ok = true,
                            models = models,
                            message = if (models.isEmpty()) "Endpoint responded (200) par models list empty thi." else "${models.size} models sync ho gaye.",
                            httpStatus = resp.code,
                            latencyMs = latency
                        )
                    },
                    onFailure = { err ->
                        ModelDiscoveryOutcome(false, message = err.message ?: "Model JSON parse fail.", httpStatus = resp.code, latencyMs = latency)
                    }
                )
            }
        } catch (t: Throwable) {
            val latency = System.currentTimeMillis() - startMs
            val clean = StudioSecretRedactor.redact(t.message ?: "Discovery failed", secret, config.authQueryParamName)
            repository.updateProviderHealth(config.id, ProviderHealthStatus.ERROR, latency, clean)
            ModelDiscoveryOutcome(false, message = clean, latencyMs = latency)
        }
    }

    suspend fun testModelAvailability(providerId: String, modelId: String): Result<Long> {
        val startMs = System.currentTimeMillis()
        val res = generateOnce(
            providerId = providerId,
            modelId = modelId,
            systemInstruction = "Respond briefly.",
            history = listOf(LlmMessage("user", "Reply with OK.")),
            params = GenerationParams(temperature = 0f, maxOutputTokens = 12, streamResponse = false)
        )
        val latency = System.currentTimeMillis() - startMs
        return res.fold(
            onSuccess = {
                repository.updateModelAvailability(providerId, modelId, available = true, latencyMs = latency)
                Result.success(latency)
            },
            onFailure = { err ->
                repository.updateModelAvailability(providerId, modelId, available = false, latencyMs = latency)
                Result.failure(err)
            }
        )
    }

    private fun buildOkHttpRequest(prepared: PreparedHttpRequest): Request {
        val builder = Request.Builder().url(prepared.url)
        prepared.headers.forEach { (k, v) -> builder.header(k, v) }
        val body = prepared.bodyJson?.toRequestBody("application/json; charset=utf-8".toMediaType())
        when (prepared.method.uppercase()) {
            "GET" -> builder.get()
            "DELETE" -> if (body != null) builder.delete(body) else builder.delete()
            "PUT" -> builder.put(body ?: "".toRequestBody("application/json".toMediaType()))
            "PATCH" -> builder.patch(body ?: "".toRequestBody("application/json".toMediaType()))
            else -> builder.post(body ?: "{}".toRequestBody("application/json".toMediaType()))
        }
        return builder.build()
    }

    private suspend fun executeCallSuspend(call: Call): okhttp3.Response =
        suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            try {
                val response = call.execute()
                if (cont.isActive) cont.resume(response)
                else response.close()
            } catch (t: Throwable) {
                if (cont.isActive) {
                    cont.resumeWith(Result.failure(t))
                }
            }
        }

    private fun normalizeUsage(
        apiUsage: UniversalTokenUsage,
        systemInstruction: String,
        history: List<LlmMessage>,
        outputText: String
    ): UniversalTokenUsage {
        if (apiUsage.exactFromApi && apiUsage.totalTokens > 0) return apiUsage
        val promptChars = systemInstruction.length + history.sumOf { it.text.length }
        val estPrompt = (promptChars / 4).coerceAtLeast(1)
        val estComp = (outputText.length / 4).coerceAtLeast(0)
        return UniversalTokenUsage(
            promptTokens = apiUsage.promptTokens.takeIf { it > 0 } ?: estPrompt,
            completionTokens = apiUsage.completionTokens.takeIf { it > 0 } ?: estComp,
            totalTokens = (apiUsage.promptTokens.takeIf { it > 0 } ?: estPrompt) +
                (apiUsage.completionTokens.takeIf { it > 0 } ?: estComp),
            exactFromApi = false
        )
    }

    private fun estimateCost(model: CustomModelEntry?, usage: UniversalTokenUsage): Double? {
        val inRate = model?.inputCostPer1MUsd ?: return null
        val outRate = model.outputCostPer1MUsd ?: return null
        return ((usage.promptTokens * inRate) + (usage.completionTokens * outRate)) / 1_000_000.0
    }

    private suspend fun recordFailure(
        requestId: String,
        config: CustomProviderConfig,
        modelId: String,
        httpStatus: Int?,
        latencyMs: Long,
        errorMsg: String,
        redactedUrl: String,
        redactedBody: String,
        redactedHeaders: String,
        redactedResp: String = ""
    ) {
        repository.recordConsoleLog(
            ConsoleLogItem(
                requestId = requestId,
                providerId = config.id,
                providerName = config.name,
                modelId = modelId,
                protocol = config.protocol.label,
                httpMethod = config.httpMethod,
                redactedUrl = redactedUrl,
                redactedHeaders = redactedHeaders,
                redactedRequestBody = redactedBody,
                redactedResponseBody = redactedResp.take(4000),
                httpStatus = httpStatus,
                status = "ERROR",
                latencyMs = latencyMs,
                promptTokens = 0,
                completionTokens = 0,
                totalTokens = 0,
                errorDetail = errorMsg
            )
        )
        repository.recordUsage(
            UsageRecordItem(
                providerId = config.id,
                providerName = config.name,
                modelId = modelId,
                success = false,
                cancelled = false,
                promptTokens = 0,
                completionTokens = 0,
                totalTokens = 0,
                estimatedCostUsd = null,
                latencyMs = latencyMs
            )
        )
    }

    private suspend fun recordCancelled(
        requestId: String,
        config: CustomProviderConfig,
        modelId: String,
        latencyMs: Long,
        redactedUrl: String,
        redactedBody: String,
        redactedHeaders: String,
        partialText: String
    ) {
        runCatching {
            repository.recordConsoleLog(
                ConsoleLogItem(
                    requestId = requestId,
                    providerId = config.id,
                    providerName = config.name,
                    modelId = modelId,
                    protocol = config.protocol.label,
                    httpMethod = config.httpMethod,
                    redactedUrl = redactedUrl,
                    redactedHeaders = redactedHeaders,
                    redactedRequestBody = redactedBody,
                    redactedResponseBody = partialText.take(2000),
                    httpStatus = null,
                    status = "CANCELLED",
                    latencyMs = latencyMs,
                    promptTokens = 0,
                    completionTokens = 0,
                    totalTokens = 0,
                    errorDetail = "Request cancelled by user."
                )
            )
            repository.recordUsage(
                UsageRecordItem(
                    providerId = config.id,
                    providerName = config.name,
                    modelId = modelId,
                    success = false,
                    cancelled = true,
                    promptTokens = 0,
                    completionTokens = 0,
                    totalTokens = 0,
                    estimatedCostUsd = null,
                    latencyMs = latencyMs
                )
            )
        }
    }

    private suspend fun recordPlayground(
        config: CustomProviderConfig,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        responseText: String,
        params: GenerationParams,
        httpStatus: Int?,
        latencyMs: Long,
        totalTokens: Int,
        isError: Boolean
    ) {
        val lastPrompt = history.lastOrNull { it.role == "user" }?.text.orEmpty()
        val paramsJson = JSONObject().apply {
            params.temperature?.let { put("temperature", it) }
            params.topP?.let { put("topP", it) }
            params.maxOutputTokens?.let { put("maxOutputTokens", it) }
            put("stream", params.streamResponse)
        }.toString()
        repository.recordPlaygroundRun(
            PlaygroundHistoryItem(
                providerId = config.id,
                providerName = config.name,
                modelId = modelId,
                systemInstruction = systemInstruction,
                prompt = lastPrompt,
                responseText = responseText,
                paramsJson = paramsJson,
                httpStatus = httpStatus,
                latencyMs = latencyMs,
                totalTokens = totalTokens,
                isError = isError
            )
        )
    }
}
