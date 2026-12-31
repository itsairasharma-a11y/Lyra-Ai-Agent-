package com.lyra.ai.core.update

import java.io.File

enum class UpdateSourceMode(val label: String, val subtitle: String) {
    PUBLIC_GITHUB("Public Releases", "Unauthenticated public GitHub Releases (zero setup)"),
    PRIVATE_GITHUB("Private Repo", "Uses your encrypted read-only GitHub token on device"),
    CUSTOM_URL("Custom URL", "Any HTTPS update.json manifest endpoint")
}

data class UpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val channel: String,
    val apkName: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val sha256: String,
    val signingCertSha256: String,
    val releaseNotes: String,
    val publishedAt: String,
    val mandatory: Boolean = false,
    val commitSha: String = "",
    val fromFallbackApi: Boolean = false
)

enum class VerificationStep(val label: String) {
    FILE_SIZE("Checking APK file size..."),
    SHA256("Verifying SHA-256 checksum..."),
    PACKAGE_VERSION("Checking package ID & version..."),
    SIGNATURE("Matching signing certificate...")
}

data class VerificationReport(
    val sizeOk: Boolean = false,
    val sha256Ok: Boolean = false,
    val sha256Skipped: Boolean = false,
    val packageAndVersionOk: Boolean = false,
    val signatureOk: Boolean = false,
    val installedCertShort: String = "",
    val apkCertShort: String = "",
    val computedSha256Short: String = "",
    val failureReason: String? = null
) {
    val allPassed: Boolean
        get() = sizeOk && (sha256Ok || sha256Skipped) && packageAndVersionOk && signatureOk
}

enum class UpdateErrorHint {
    NONE,
    CONFIGURE_SOURCE,
    RETRY,
    CHECK_NETWORK,
    WIFI_ONLY
}

sealed class UpdateUiState {
    data object Idle : UpdateUiState()
    data object Checking : UpdateUiState()
    data class UpToDate(val checkedAtMs: Long) : UpdateUiState()
    data class Available(
        val manifest: UpdateManifest,
        val preflightSignatureMatch: Boolean? = null,
        val installedCertShort: String = "",
        val apkCertShort: String = ""
    ) : UpdateUiState()
    data class Downloading(
        val manifest: UpdateManifest,
        val bytesDone: Long,
        val totalBytes: Long,
        val speedBytesPerSec: Long,
        val etaSeconds: Long
    ) : UpdateUiState() {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesDone.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Paused(
        val manifest: UpdateManifest,
        val bytesDone: Long,
        val totalBytes: Long
    ) : UpdateUiState() {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesDone.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Verifying(
        val manifest: UpdateManifest,
        val step: VerificationStep,
        val completedSteps: Set<VerificationStep> = emptySet()
    ) : UpdateUiState()
    data class NeedsInstallPermission(
        val manifest: UpdateManifest,
        val apkFile: File,
        val report: VerificationReport
    ) : UpdateUiState()
    data class ReadyToInstall(
        val manifest: UpdateManifest,
        val apkFile: File,
        val report: VerificationReport
    ) : UpdateUiState()
    data class Error(
        val title: String,
        val message: String,
        val hint: UpdateErrorHint = UpdateErrorHint.RETRY,
        val retryable: Boolean = true,
        val manifest: UpdateManifest? = null
    ) : UpdateUiState()
}

data class UpdateConfig(
    val sourceMode: UpdateSourceMode = UpdateSourceMode.PUBLIC_GITHUB,
    val githubRepo: String = DEFAULT_GITHUB_REPO,
    val customManifestUrl: String = "",
    val autoCheckEnabled: Boolean = true,
    val wifiOnly: Boolean = false,
    val lastCheckAtMs: Long = 0L,
    val lastEtag: String = "",
    val skippedVersionCode: Int = 0,
    val snoozeUntilMs: Long = 0L
) {
    companion object {
        const val DEFAULT_GITHUB_REPO = "itsairasharma-a11y/Lyra-Ai-Agent-"
        const val AUTO_CHECK_COOLDOWN_MS = 24L * 60L * 60L * 1000L
        const val SNOOZE_DURATION_MS = 24L * 60L * 60L * 1000L
    }
}
