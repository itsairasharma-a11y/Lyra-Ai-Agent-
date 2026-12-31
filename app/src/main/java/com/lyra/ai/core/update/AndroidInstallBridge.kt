package com.lyra.ai.core.update

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest

/**
 * Android OS bridge for reading signing certificates, checking unknown-source
 * install permission, and launching the system installer via scoped FileProvider.
 */
class AndroidInstallBridge(private val context: Context) {

    fun getInstalledCertSha256(): String {
        return runCatching {
            val pm = context.packageManager
            val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
                extractCertBytes(info) ?: run {
                    @Suppress("DEPRECATION")
                    val legacy = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                    extractLegacyCertBytes(legacy)
                }
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                extractLegacyCertBytes(info)
            } ?: return ""
            sha256Hex(certBytes)
        }.getOrDefault("")
    }

    data class ApkArchiveInfo(
        val packageName: String,
        val versionCode: Long,
        val versionName: String,
        val certSha256: String
    )

    fun readApkInfo(apkFile: File): ApkArchiveInfo? {
        return runCatching {
            val pm = context.packageManager
            val primaryFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            val info = readArchivePackageInfo(pm, apkFile.absolutePath, primaryFlags) ?: return null

            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }

            // On some Android 12-16 ROMs, getPackageArchiveInfo with GET_SIGNING_CERTIFICATES
            // returns null signingInfo; fall back to GET_SIGNATURES so valid updates aren't rejected.
            val certBytes = extractCertBytes(info) ?: run {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    @Suppress("DEPRECATION")
                    val legacyInfo = readArchivePackageInfo(
                        pm,
                        apkFile.absolutePath,
                        PackageManager.GET_SIGNATURES
                    )
                    legacyInfo?.let(::extractLegacyCertBytes)
                } else {
                    extractLegacyCertBytes(info)
                }
            }

            ApkArchiveInfo(
                packageName = info.packageName.orEmpty(),
                versionCode = versionCode,
                versionName = info.versionName.orEmpty(),
                certSha256 = certBytes?.let(::sha256Hex).orEmpty()
            )
        }.getOrNull()
    }

    private fun readArchivePackageInfo(pm: PackageManager, path: String, flags: Int): PackageInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(path, flags)
        }
    }

    private fun extractCertBytes(info: PackageInfo): ByteArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return extractLegacyCertBytes(info)
        val signingInfo = info.signingInfo ?: return null
        val sigs = if (signingInfo.hasMultipleSigners()) {
            signingInfo.apkContentsSigners
        } else {
            signingInfo.signingCertificateHistory
        }
        return sigs?.firstOrNull()?.toByteArray()
    }

    private fun extractLegacyCertBytes(info: PackageInfo): ByteArray? {
        @Suppress("DEPRECATION")
        return info.signatures?.firstOrNull()?.toByteArray()
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings() {
        val primary = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val launched = runCatching { context.startActivity(primary) }.isSuccess
        if (!launched) {
            val fallback = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(fallback) }
        }
    }

    fun launchSystemInstaller(apkFile: File): Result<Unit> = runCatching {
        require(apkFile.exists() && apkFile.length() > 0L) {
            "Verified APK file nahi mili. Dobara download karo."
        }
        require(canRequestPackageInstalls()) {
            "Install unknown apps permission OFF hai. Pehle permission allow karo."
        }
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            clipData = ClipData.newRawUri("LYRA APK Update", contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // Grant temporary read permission explicitly to resolved installer packages for OEM reliability
        val resolved = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            }
        }.getOrDefault(emptyList())
        resolved.forEach { ri ->
            runCatching {
                context.grantUriPermission(
                    ri.activityInfo.packageName,
                    contentUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            error("Device par APK package installer app nahi mili.")
        }
    }

    fun openUrlInBrowser(url: String): Result<Unit> = runCatching {
        require(UpdateParserAndVerifier.isValidHttpsUrl(url)) {
            "Invalid download link."
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url.trim()))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
