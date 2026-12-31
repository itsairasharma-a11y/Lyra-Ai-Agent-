package com.lyra.ai.core.update

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import com.example.BuildConfig
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.security.ApiKeyStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Single owner for LYRA AI's in-app self-update engine.
 * Supports:
 *  - Public GitHub Releases (zero tokens in APK)
 *  - Private GitHub Repos (optional user-provided read-only PAT stored encrypted in AndroidKeyStore)
 *  - Custom HTTPS update.json manifest URLs
 *
 * Uses OkHttp streaming with ETag caching, Range resume, atomic .part -> .apk rename,
 * and 4-gate pre-install verification (size, SHA-256, package/version, signing cert match).
 */
class AppUpdateManager(
    private val context: Context,
    private val prefsRepo: PreferencesRepository,
    private val apiKeyStore: ApiKeyStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val installBridge = AndroidInstallBridge(context)
    private val notifier = UpdateNotificationHelper(context)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val updatesDir: File
        get() = File(context.cacheDir, "updates").apply { if (!exists()) mkdirs() }

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    @Volatile
    private var activeDownloadJob: Job? = null

    @Volatile
    private var activeCall: Call? = null

    @Volatile
    private var pauseRequested = false

    val installedCertSha256: String by lazy { installBridge.getInstalledCertSha256() }
    val installedCertShort: String by lazy { UpdateParserAndVerifier.shortFingerprint(installedCertSha256) }
    val installedVersionName: String get() = BuildConfig.VERSION_NAME
    val installedVersionCode: Int get() = BuildConfig.VERSION_CODE

    fun cleanupStaleCache() {
        scope.launch {
            val activeApkPath = when (val s = _state.value) {
                is UpdateUiState.ReadyToInstall -> s.apkFile.absolutePath
                is UpdateUiState.NeedsInstallPermission -> s.apkFile.absolutePath
                else -> null
            }
            val now = System.currentTimeMillis()
            updatesDir.listFiles()?.forEach { file ->
                if (file.absolutePath == activeApkPath) return@forEach
                val tooOld = (now - file.lastModified()) > 12L * 60L * 60L * 1000L
                val isCompletedOld = file.name.endsWith(".apk")
                if (isCompletedOld || tooOld) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    fun checkForUpdate(manual: Boolean, isBusyLiveOrBuild: Boolean = false) {
        if (_state.value is UpdateUiState.Checking ||
            _state.value is UpdateUiState.Downloading ||
            _state.value is UpdateUiState.Verifying
        ) return

        scope.launch {
            val config = prefsRepo.getUpdateConfig()
            val now = System.currentTimeMillis()
            val online = isNetworkAvailable()

            if (!manual) {
                if (!UpdateParserAndVerifier.shouldRunAutoCheck(config, now, online, isBusyLiveOrBuild)) {
                    return@launch
                }
            } else if (!online) {
                _state.value = UpdateUiState.Error(
                    title = "Internet offline hai",
                    message = "Update check karne ke liye Wi-Fi ya mobile data on karo.",
                    hint = UpdateErrorHint.CHECK_NETWORK,
                    retryable = true
                )
                return@launch
            }

            _state.value = UpdateUiState.Checking
            val result = fetchLatestManifest(config, manual = manual)
            result.fold(
                onSuccess = { outcome ->
                    prefsRepo.setUpdateLastCheck(now, outcome.etag ?: config.lastEtag)
                    when (outcome) {
                        is FetchOutcome.NotModified -> {
                            _state.value = if (manual) UpdateUiState.UpToDate(now) else UpdateUiState.Idle
                        }
                        is FetchOutcome.Found -> {
                            val manifest = outcome.manifest
                            val isNewer = UpdateParserAndVerifier.isUpdateNewer(
                                installedVersionCode = installedVersionCode,
                                installedVersionName = installedVersionName,
                                candidateVersionCode = manifest.versionCode,
                                candidateVersionName = manifest.versionName
                            )
                            if (!isNewer) {
                                _state.value = if (manual) UpdateUiState.UpToDate(now) else UpdateUiState.Idle
                            } else {
                                val certMatch = preflightCertMatch(manifest.signingCertSha256)
                                _state.value = UpdateUiState.Available(
                                    manifest = manifest,
                                    preflightSignatureMatch = certMatch,
                                    installedCertShort = installedCertShort,
                                    apkCertShort = UpdateParserAndVerifier.shortFingerprint(manifest.signingCertSha256)
                                )
                            }
                        }
                    }
                },
                onFailure = { err ->
                    if (!manual) {
                        _state.value = UpdateUiState.Idle
                    } else {
                        val msg = err.message.orEmpty()
                        val hint = when {
                            msg.contains("401") || msg.contains("403") || msg.contains("404") ||
                                msg.contains("private", ignoreCase = true) || msg.contains("token", ignoreCase = true) ->
                                UpdateErrorHint.CONFIGURE_SOURCE
                            msg.contains("network", ignoreCase = true) || msg.contains("timeout", ignoreCase = true) ->
                                UpdateErrorHint.CHECK_NETWORK
                            else -> UpdateErrorHint.RETRY
                        }
                        _state.value = UpdateUiState.Error(
                            title = "Update check fail hua",
                            message = msg.ifBlank { "Release info fetch nahi ho paaya. Dobara try karo." },
                            hint = hint,
                            retryable = true
                        )
                    }
                }
            )
        }
    }

    private sealed class FetchOutcome(val etag: String?) {
        class NotModified(etag: String?) : FetchOutcome(etag)
        class Found(val manifest: UpdateManifest, etag: String?) : FetchOutcome(etag)
    }

    private suspend fun fetchLatestManifest(config: UpdateConfig, manual: Boolean): Result<FetchOutcome> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = if (config.sourceMode == UpdateSourceMode.PRIVATE_GITHUB) {
                    apiKeyStore.getGithubUpdateToken().orEmpty()
                } else ""

                when (config.sourceMode) {
                    UpdateSourceMode.CUSTOM_URL -> {
                        val url = config.customManifestUrl.trim()
                        require(UpdateParserAndVerifier.isValidHttpsUrl(url)) {
                            "Custom update URL valid HTTPS hona chahiye."
                        }
                        val reqBuilder = Request.Builder().url(url).header("Accept", "application/json")
                        if (!manual && config.lastEtag.isNotBlank()) {
                            reqBuilder.header("If-None-Match", config.lastEtag)
                        }
                        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                            if (resp.code == 304) return@runCatching FetchOutcome.NotModified(resp.header("ETag"))
                            if (!resp.isSuccessful) error("Custom URL error (HTTP ${resp.code}).")
                            val body = resp.body?.string().orEmpty()
                            val manifest = UpdateParserAndVerifier.parseUpdateManifestJson(body).getOrThrow()
                            FetchOutcome.Found(manifest, resp.header("ETag"))
                        }
                    }

                    UpdateSourceMode.PUBLIC_GITHUB, UpdateSourceMode.PRIVATE_GITHUB -> {
                        val repo = config.githubRepo.trim().ifBlank { UpdateConfig.DEFAULT_GITHUB_REPO }
                        require(UpdateParserAndVerifier.isValidGithubRepo(repo)) {
                            "GitHub repo format owner/repo hona chahiye."
                        }
                        if (config.sourceMode == UpdateSourceMode.PRIVATE_GITHUB && token.isBlank()) {
                            error("Private Repo mode ke liye Settings me read-only GitHub token add karo.")
                        }

                        val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
                        val reqBuilder = Request.Builder()
                            .url(apiUrl)
                            .header("Accept", "application/vnd.github+json")
                            .header("User-Agent", "LYRA-AI-Updater/${installedVersionName}")
                        if (token.isNotBlank()) {
                            reqBuilder.header("Authorization", "Bearer $token")
                        }
                        if (!manual && config.lastEtag.isNotBlank()) {
                            reqBuilder.header("If-None-Match", config.lastEtag)
                        }

                        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                            if (resp.code == 304) return@runCatching FetchOutcome.NotModified(resp.header("ETag"))
                            when (resp.code) {
                                401 -> error("GitHub token invalid ya expired hai (HTTP 401). Naya read-only token save karo.")
                                403 -> error("GitHub API rate limit ya access denied (HTTP 403). Private repo ho toh token check karo.")
                                404 -> error("Release nahi mila (HTTP 404). Ya toh repo private hai (token add karo) ya koi Release published nahi hai.")
                            }
                            if (!resp.isSuccessful) error("GitHub API error (HTTP ${resp.code}).")

                            val releaseJson = resp.body?.string().orEmpty()
                            val etag = resp.header("ETag")
                            val preferApiAsset = token.isNotBlank()

                            // Prefer machine-readable update.json sidecar when present
                            val manifestUrl = UpdateParserAndVerifier.extractAssetUrlByName(
                                releaseJson = releaseJson,
                                assetName = "update.json",
                                preferApiUrl = preferApiAsset
                            )
                            val parsedManifest = if (manifestUrl != null) {
                                fetchManifestSidecar(manifestUrl, token, preferApiAsset)
                                    .getOrNull()
                                    ?.let { m ->
                                        if (preferApiAsset) {
                                            val assetApiUrl = UpdateParserAndVerifier.extractAssetUrlByName(
                                                releaseJson, m.apkName, preferApiUrl = true
                                            )
                                            if (assetApiUrl != null) m.copy(apkUrl = assetApiUrl) else m
                                        } else m
                                    }
                            } else null

                            val finalManifest = parsedManifest ?: run {
                                val fallback = UpdateParserAndVerifier.parseGithubReleaseFallbackJson(
                                    releaseJson,
                                    installedCertSha256
                                ).getOrThrow()
                                if (preferApiAsset) {
                                    val assetApiUrl = UpdateParserAndVerifier.extractAssetUrlByName(
                                        releaseJson, fallback.apkName, preferApiUrl = true
                                    )
                                    if (assetApiUrl != null) fallback.copy(apkUrl = assetApiUrl) else fallback
                                } else fallback
                            }
                            FetchOutcome.Found(finalManifest, etag)
                        }
                    }
                }
            }
        }

    private fun fetchManifestSidecar(url: String, token: String, apiAsset: Boolean): Result<UpdateManifest> =
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Accept", if (apiAsset) "application/octet-stream" else "application/json")
                .header("User-Agent", "LYRA-AI-Updater/${installedVersionName}")
                .apply { if (token.isNotBlank()) header("Authorization", "Bearer $token") }
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("update.json fetch failed (HTTP ${resp.code})")
                UpdateParserAndVerifier.parseUpdateManifestJson(resp.body?.string().orEmpty()).getOrThrow()
            }
        }

    fun startOrResumeDownload(manifest: UpdateManifest, bypassWifiOnly: Boolean = false) {
        if (activeDownloadJob?.isActive == true) return
        pauseRequested = false

        activeDownloadJob = scope.launch {
            val config = prefsRepo.getUpdateConfig()
            if (!isNetworkAvailable()) {
                _state.value = UpdateUiState.Error(
                    title = "Internet offline hai",
                    message = "Download shuru karne ke liye network connect karo.",
                    hint = UpdateErrorHint.CHECK_NETWORK,
                    manifest = manifest
                )
                return@launch
            }
            if (config.wifiOnly && !bypassWifiOnly && isMeteredConnection()) {
                _state.value = UpdateUiState.Error(
                    title = "Wi-Fi Only mode ON hai",
                    message = "Mobile data se download karne ke liye Wi-Fi connect karo ya Settings me 'Wi-Fi Only' off karo.",
                    hint = UpdateErrorHint.CONFIGURE_SOURCE,
                    manifest = manifest
                )
                return@launch
            }

            val requiredBytes = (if (manifest.sizeBytes > 0L) manifest.sizeBytes * 2L else 120L * 1024L * 1024L)
            if (getFreeCacheBytes() < requiredBytes) {
                _state.value = UpdateUiState.Error(
                    title = "Storage kam hai",
                    message = "Update ke liye kam se kam ${UpdateParserAndVerifier.formatBytes(requiredBytes)} free space chahiye.",
                    hint = UpdateErrorHint.NONE,
                    retryable = true,
                    manifest = manifest
                )
                return@launch
            }

            val safeFileName = manifest.apkName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "LYRA-AI-v${manifest.versionName}.apk" }
            val partFile = File(updatesDir, "$safeFileName.part")
            val finalFile = File(updatesDir, safeFileName)
            var existingBytes = if (partFile.exists()) partFile.length() else 0L

            if (manifest.sizeBytes > 0L && existingBytes >= manifest.sizeBytes) {
                existingBytes = 0L
                runCatching { partFile.delete() }
            }

            val token = if (config.sourceMode == UpdateSourceMode.PRIVATE_GITHUB) {
                apiKeyStore.getGithubUpdateToken().orEmpty()
            } else ""

            val reqBuilder = Request.Builder()
                .url(manifest.apkUrl)
                .header("User-Agent", "LYRA-AI-Updater/${installedVersionName}")
            if (token.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer $token")
                if (manifest.apkUrl.contains("api.github.com")) {
                    reqBuilder.header("Accept", "application/octet-stream")
                }
            }
            UpdateParserAndVerifier.buildRangeHeaderValue(existingBytes)?.let { range ->
                reqBuilder.header("Range", range)
            }

            val call = httpClient.newCall(reqBuilder.build())
            activeCall = call

            try {
                _state.value = UpdateUiState.Downloading(
                    manifest = manifest,
                    bytesDone = existingBytes,
                    totalBytes = manifest.sizeBytes,
                    speedBytesPerSec = 0L,
                    etaSeconds = 0L
                )

                call.execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) {
                        error("Download failed (HTTP ${resp.code}).")
                    }
                    val resumed = resp.code == 206 && existingBytes > 0L
                    if (!resumed && existingBytes > 0L) {
                        existingBytes = 0L
                        runCatching { partFile.delete() }
                    }

                    val body = resp.body ?: error("Empty download stream mila.")
                    val contentLen = body.contentLength()
                    val totalBytes = when {
                        resumed && contentLen > 0L -> existingBytes + contentLen
                        manifest.sizeBytes > 0L -> manifest.sizeBytes
                        contentLen > 0L -> contentLen
                        else -> 0L
                    }

                    var bytesDone = existingBytes
                    var lastReportTime = System.currentTimeMillis()
                    var lastReportBytes = bytesDone
                    val buffer = ByteArray(32 * 1024)

                    FileOutputStream(partFile, resumed).use { out ->
                        body.byteStream().use { input ->
                            while (true) {
                                if (pauseRequested) {
                                    _state.value = UpdateUiState.Paused(manifest, bytesDone, totalBytes)
                                    notifier.cancel()
                                    return@launch
                                }
                                val read = input.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                                bytesDone += read

                                val now = System.currentTimeMillis()
                                val dt = now - lastReportTime
                                if (dt >= 350L || (totalBytes > 0L && bytesDone >= totalBytes)) {
                                    val db = (bytesDone - lastReportBytes).coerceAtLeast(0L)
                                    val speed = if (dt > 0L) (db * 1000L) / dt else 0L
                                    val eta = if (speed > 0L && totalBytes > bytesDone) {
                                        (totalBytes - bytesDone) / speed
                                    } else 0L
                                    lastReportTime = now
                                    lastReportBytes = bytesDone
                                    _state.value = UpdateUiState.Downloading(
                                        manifest = manifest,
                                        bytesDone = bytesDone,
                                        totalBytes = totalBytes,
                                        speedBytesPerSec = speed,
                                        etaSeconds = eta
                                    )
                                    notifier.showProgress(manifest.versionName, bytesDone, totalBytes)
                                }
                            }
                        }
                    }
                }

                if (finalFile.exists()) runCatching { finalFile.delete() }
                if (!partFile.renameTo(finalFile)) {
                    error("Downloaded file finalize nahi ho paayi.")
                }

                verifyFourGates(manifest, finalFile)
            } catch (_: CancellationException) {
                if (pauseRequested) {
                    _state.value = UpdateUiState.Paused(
                        manifest,
                        if (partFile.exists()) partFile.length() else 0L,
                        manifest.sizeBytes
                    )
                }
                notifier.cancel()
            } catch (e: IOException) {
                notifier.cancel()
                if (pauseRequested) {
                    _state.value = UpdateUiState.Paused(
                        manifest,
                        if (partFile.exists()) partFile.length() else 0L,
                        manifest.sizeBytes
                    )
                } else {
                    _state.value = UpdateUiState.Error(
                        title = "Download beech me ruk gaya",
                        message = e.message ?: "Network disconnect hua — Resume karke wahin se continue karo.",
                        hint = UpdateErrorHint.CHECK_NETWORK,
                        retryable = true,
                        manifest = manifest
                    )
                }
            } catch (e: Exception) {
                notifier.cancel()
                _state.value = UpdateUiState.Error(
                    title = "Download error",
                    message = e.message ?: "Update download fail hua.",
                    hint = UpdateErrorHint.RETRY,
                    retryable = true,
                    manifest = manifest
                )
            } finally {
                activeCall = null
            }
        }
    }

    fun pauseDownload() {
        pauseRequested = true
        runCatching { activeCall?.cancel() }
    }

    fun cancelDownload(manifest: UpdateManifest) {
        pauseRequested = false
        runCatching { activeCall?.cancel() }
        activeDownloadJob?.cancel()
        notifier.cancel()
        scope.launch {
            val safeFileName = manifest.apkName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "LYRA-AI-v${manifest.versionName}.apk" }
            runCatching { File(updatesDir, "$safeFileName.part").delete() }
            runCatching { File(updatesDir, safeFileName).delete() }
            _state.value = UpdateUiState.Available(
                manifest = manifest,
                preflightSignatureMatch = preflightCertMatch(manifest.signingCertSha256),
                installedCertShort = installedCertShort,
                apkCertShort = UpdateParserAndVerifier.shortFingerprint(manifest.signingCertSha256)
            )
        }
    }

    private fun verifyFourGates(manifest: UpdateManifest, apkFile: File) {
        val done = mutableSetOf<VerificationStep>()

        // Gate 1: File Size
        _state.value = UpdateUiState.Verifying(manifest, VerificationStep.FILE_SIZE, done.toSet())
        val actualSize = apkFile.length()
        val sizeOk = actualSize > 0L && (manifest.sizeBytes <= 0L || actualSize == manifest.sizeBytes)
        if (!sizeOk) {
            runCatching { apkFile.delete() }
            notifier.cancel()
            _state.value = UpdateUiState.Error(
                title = "APK size mismatch",
                message = "Expected ${UpdateParserAndVerifier.formatBytes(manifest.sizeBytes)}, mila ${UpdateParserAndVerifier.formatBytes(actualSize)}. File corrupt lag rahi hai — delete kar di gayi.",
                hint = UpdateErrorHint.RETRY,
                manifest = manifest
            )
            return
        }
        done.add(VerificationStep.FILE_SIZE)

        // Gate 2: SHA-256 Checksum
        _state.value = UpdateUiState.Verifying(manifest, VerificationStep.SHA256, done.toSet())
        val computedSha = UpdateParserAndVerifier.computeFileSha256(apkFile)
        val expectedSha = UpdateParserAndVerifier.normalizeHex(manifest.sha256)
        val shaSkipped = expectedSha.isBlank()
        val shaOk = shaSkipped || computedSha.equals(expectedSha, ignoreCase = true)
        if (!shaOk) {
            runCatching { apkFile.delete() }
            notifier.cancel()
            _state.value = UpdateUiState.Error(
                title = "Security checksum mismatch",
                message = "Downloaded APK ka SHA-256 match nahi hua. Safety ke liye file delete kar di gayi.",
                hint = UpdateErrorHint.RETRY,
                manifest = manifest
            )
            return
        }
        done.add(VerificationStep.SHA256)

        // Gate 3: Package ID & Version
        _state.value = UpdateUiState.Verifying(manifest, VerificationStep.PACKAGE_VERSION, done.toSet())
        val apkInfo = installBridge.readApkInfo(apkFile)
        val pkgOk = apkInfo != null &&
            apkInfo.packageName == context.packageName &&
            apkInfo.versionCode.toInt() > installedVersionCode
        if (!pkgOk) {
            runCatching { apkFile.delete() }
            notifier.cancel()
            val detail = when {
                apkInfo == null -> "APK archive valid nahi hai."
                apkInfo.packageName != context.packageName ->
                    "Package ID alag hai (${apkInfo.packageName})."
                else -> "Version (${apkInfo.versionCode}) installed build ($installedVersionCode) se naya nahi hai."
            }
            _state.value = UpdateUiState.Error(
                title = "Incompatible APK",
                message = detail,
                hint = UpdateErrorHint.NONE,
                retryable = false,
                manifest = manifest
            )
            return
        }
        done.add(VerificationStep.PACKAGE_VERSION)

        // Gate 4: Signing Certificate Match (prevents "App not installed" conflicts!)
        _state.value = UpdateUiState.Verifying(manifest, VerificationStep.SIGNATURE, done.toSet())
        val apkCertHex = UpdateParserAndVerifier.normalizeHex(apkInfo?.certSha256)
        val instCertHex = UpdateParserAndVerifier.normalizeHex(installedCertSha256)
        val apkShort = UpdateParserAndVerifier.shortFingerprint(apkCertHex)
        val sigOk = instCertHex.isNotBlank() && apkCertHex.isNotBlank() && instCertHex == apkCertHex

        val report = VerificationReport(
            sizeOk = true,
            sha256Ok = !shaSkipped && shaOk,
            sha256Skipped = shaSkipped,
            packageAndVersionOk = true,
            signatureOk = sigOk,
            installedCertShort = installedCertShort,
            apkCertShort = apkShort,
            computedSha256Short = UpdateParserAndVerifier.shortFingerprint(computedSha),
            failureReason = if (!sigOk) {
                "Signing key mismatch: installed=$installedCertShort, APK=$apkShort"
            } else null
        )

        if (!sigOk) {
            runCatching { apkFile.delete() }
            notifier.cancel()
            _state.value = UpdateUiState.Error(
                title = "Different signing key detected",
                message = "Yeh APK alag keystore se sign hua hai (installed: $installedCertShort · APK: $apkShort). Direct update Android block kar dega — GitHub CI me same fixed keystore configure karo.",
                hint = UpdateErrorHint.NONE,
                retryable = false,
                manifest = manifest
            )
            return
        }

        done.add(VerificationStep.SIGNATURE)
        notifier.showReadyToInstall(manifest.versionName)
        _state.value = if (installBridge.canRequestPackageInstalls()) {
            UpdateUiState.ReadyToInstall(manifest, apkFile, report)
        } else {
            UpdateUiState.NeedsInstallPermission(manifest, apkFile, report)
        }
    }

    fun onAppResumed() {
        val current = _state.value
        if (current is UpdateUiState.NeedsInstallPermission && installBridge.canRequestPackageInstalls()) {
            _state.value = UpdateUiState.ReadyToInstall(
                manifest = current.manifest,
                apkFile = current.apkFile,
                report = current.report
            )
        }
    }

    fun openInstallPermissionSettings() = installBridge.openInstallPermissionSettings()

    fun launchInstall(apkFile: File): Result<Unit> = installBridge.launchSystemInstaller(apkFile)

    fun skipVersion(versionCode: Int) {
        scope.launch {
            prefsRepo.setSkippedUpdateVersionCode(versionCode)
            if (_state.value is UpdateUiState.Available) {
                _state.value = UpdateUiState.Idle
            }
        }
    }

    fun snoozeUpdate() {
        scope.launch {
            prefsRepo.setUpdateSnoozeUntil(System.currentTimeMillis() + UpdateConfig.SNOOZE_DURATION_MS)
        }
    }

    fun dismissError() {
        val prevManifest = (_state.value as? UpdateUiState.Error)?.manifest
        _state.value = if (prevManifest != null) {
            UpdateUiState.Available(
                manifest = prevManifest,
                preflightSignatureMatch = preflightCertMatch(prevManifest.signingCertSha256),
                installedCertShort = installedCertShort,
                apkCertShort = UpdateParserAndVerifier.shortFingerprint(prevManifest.signingCertSha256)
            )
        } else {
            UpdateUiState.Idle
        }
    }

    fun saveSourceSettings(
        mode: UpdateSourceMode,
        githubRepo: String,
        customUrl: String,
        optionalToken: String?
    ) {
        scope.launch {
            prefsRepo.setUpdateSource(mode, githubRepo, customUrl)
            if (optionalToken != null) {
                apiKeyStore.saveGithubUpdateToken(optionalToken)
            }
            checkForUpdate(manual = true)
        }
    }

    fun clearGithubToken() {
        scope.launch { apiKeyStore.saveGithubUpdateToken("") }
    }

    fun formatChatSummary(): String {
        return when (val s = _state.value) {
            is UpdateUiState.Checking -> "Abhi update check chal raha hai (current: v$installedVersionName · Build $installedVersionCode)."
            is UpdateUiState.UpToDate -> "Tum already latest version par ho — v$installedVersionName (Build $installedVersionCode)."
            is UpdateUiState.Available -> "Naya update ready hai: v${s.manifest.versionName} (Build ${s.manifest.versionCode}, ${UpdateParserAndVerifier.formatBytes(s.manifest.sizeBytes)}). Settings → App Updates ya Home banner se install kar sakte ho."
            is UpdateUiState.Downloading -> "LYRA v${s.manifest.versionName} download ho raha hai (${(s.progress * 100).toInt()}%)."
            is UpdateUiState.Paused -> "LYRA v${s.manifest.versionName} download paused hai (${(s.progress * 100).toInt()}%)."
            is UpdateUiState.Verifying -> "LYRA v${s.manifest.versionName} verify ho raha hai: ${s.step.label}"
            is UpdateUiState.NeedsInstallPermission -> "LYRA v${s.manifest.versionName} verified hai! Bas Settings → App Updates me 'Allow Install Permission' enable karo."
            is UpdateUiState.ReadyToInstall -> "LYRA v${s.manifest.versionName} verify ho chuka hai aur install ke liye bilkul ready hai!"
            is UpdateUiState.Error -> "Update check/download me dikkat aayi: ${s.message}"
            is UpdateUiState.Idle -> "Abhi installed version v$installedVersionName (Build $installedVersionCode) hai. Main naya update check kar rahi hoon!"
        }
    }

    private fun preflightCertMatch(manifestCertHex: String): Boolean? {
        val cleanManifest = UpdateParserAndVerifier.normalizeHex(manifestCertHex)
        val cleanInstalled = UpdateParserAndVerifier.normalizeHex(installedCertSha256)
        if (cleanManifest.isBlank() || cleanInstalled.isBlank()) return null
        return cleanManifest == cleanInstalled
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isMeteredConnection(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.isActiveNetworkMetered
    }

    private fun getFreeCacheBytes(): Long = runCatching {
        StatFs(updatesDir.absolutePath).availableBytes
    }.getOrDefault(0L)
}
