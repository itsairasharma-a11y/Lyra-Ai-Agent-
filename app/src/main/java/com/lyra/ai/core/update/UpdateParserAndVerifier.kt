package com.lyra.ai.core.update

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

/**
 * Pure Kotlin / JVM helpers for manifest parsing, version comparison,
 * source validation, SHA-256 verification, and update scheduling guards.
 * Keeping these free of Android Context makes them fast and reliable to unit-test.
 */
object UpdateParserAndVerifier {

    private val REPO_REGEX = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
    private val CERT_HEX_REGEX = Regex("([0-9A-Fa-f]{2}:){15,}[0-9A-Fa-f]{2}|[0-9A-Fa-f]{64}")

    fun normalizeHex(raw: String?): String =
        raw.orEmpty().replace(Regex("[^0-9a-fA-F]"), "").lowercase(Locale.ROOT)

    fun shortFingerprint(rawHex: String?): String {
        val clean = normalizeHex(rawHex).uppercase(Locale.ROOT)
        if (clean.length < 12) return clean.ifBlank { "unknown" }
        return "${clean.take(4)}:${clean.substring(4, 8)}…${clean.takeLast(4)}"
    }

    fun normalizeGithubRepo(raw: String): String {
        return raw.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .trim('/')
            .removeSuffix(".git")
            .trim('/')
            .trim()
    }

    fun isValidGithubRepo(repo: String): Boolean = REPO_REGEX.matches(normalizeGithubRepo(repo))

    fun isValidHttpsUrl(url: String): Boolean {
        val clean = url.trim()
        return clean.startsWith("https://", ignoreCase = true) && clean.length > 10 && !clean.contains(" ")
    }

    fun isUpdateNewer(
        installedVersionCode: Int,
        installedVersionName: String,
        candidateVersionCode: Int,
        candidateVersionName: String
    ): Boolean {
        if (candidateVersionCode > installedVersionCode) return true
        if (candidateVersionCode < installedVersionCode) return false
        return compareSemVer(candidateVersionName, installedVersionName) > 0
    }

    fun compareSemVer(a: String, b: String): Int {
        val pa = parseSemVerParts(a)
        val pb = parseSemVerParts(b)
        val max = maxOf(pa.size, pb.size)
        for (i in 0 until max) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun parseSemVerParts(raw: String): List<Int> {
        val clean = raw.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-').substringBefore('+')
        return clean.split('.').map { it.toIntOrNull() ?: 0 }
    }

    fun shouldRunAutoCheck(
        config: UpdateConfig,
        nowMs: Long,
        isOnline: Boolean,
        isBusyLiveOrBuild: Boolean
    ): Boolean {
        if (!config.autoCheckEnabled || !isOnline || isBusyLiveOrBuild) return false
        if (config.lastCheckAtMs <= 0L) return true
        return (nowMs - config.lastCheckAtMs) >= UpdateConfig.AUTO_CHECK_COOLDOWN_MS
    }

    fun shouldShowBannerForVersion(config: UpdateConfig, versionCode: Int, nowMs: Long): Boolean {
        if (versionCode <= 0) return false
        if (config.skippedVersionCode == versionCode) return false
        if (config.snoozeUntilMs > nowMs) return false
        return true
    }

    fun parseUpdateManifestJson(rawJson: String): Result<UpdateManifest> = runCatching {
        val obj = JSONObject(rawJson)
        val versionCode = obj.optInt("versionCode", 0)
        val versionName = obj.optString("versionName", "").trim().removePrefix("v")
        val apkUrl = obj.optString("apkUrl", "").trim()
        require(versionCode > 0 && versionName.isNotBlank()) { "Manifest missing versionCode or versionName" }
        require(isValidHttpsUrl(apkUrl)) { "Manifest apkUrl must be HTTPS" }

        UpdateManifest(
            versionCode = versionCode,
            versionName = versionName,
            channel = obj.optString("channel", "debug").ifBlank { "debug" },
            apkName = obj.optString("apkName", "LYRA-AI-v$versionName.apk").ifBlank { "LYRA-AI-v$versionName.apk" },
            apkUrl = apkUrl,
            sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
            sha256 = normalizeHex(obj.optString("sha256", "")),
            signingCertSha256 = normalizeHex(obj.optString("signingCertSha256", "")),
            releaseNotes = obj.optString("releaseNotes", "").trim(),
            publishedAt = obj.optString("publishedAt", "").trim(),
            mandatory = obj.optBoolean("mandatory", false),
            commitSha = obj.optString("commitSha", "").trim(),
            fromFallbackApi = false
        )
    }

    /**
     * Parses a GitHub Releases `/releases/latest` JSON object when `update.json`
     * is absent on an older release. Matches installed build channel (debug/release)
     * first to avoid false signing-key mismatches when both APKs are attached.
     */
    fun parseGithubReleaseFallbackJson(
        rawJson: String,
        installedCertHex: String = "",
        preferDebugChannel: Boolean = false
    ): Result<UpdateManifest> = runCatching {
        val obj = JSONObject(rawJson)
        val tagName = obj.optString("tag_name", "").trim()
        val body = obj.optString("body", "").trim()
        val publishedAt = obj.optString("published_at", "").trim()
        val assets = obj.optJSONArray("assets") ?: JSONArray()

        var releaseAsset: JSONObject? = null
        var debugAsset: JSONObject? = null
        var fallbackApk: JSONObject? = null
        var manifestAssetUrl: String? = null

        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name", "")
            val url = a.optString("browser_download_url", "")
            val apiUrl = a.optString("url", "")
            val hasValidUrl = isValidHttpsUrl(url) || isValidHttpsUrl(apiUrl)
            if (name.equals("update.json", ignoreCase = true) && hasValidUrl) {
                manifestAssetUrl = url.ifBlank { apiUrl }
            } else if (name.endsWith(".apk", ignoreCase = true) && hasValidUrl) {
                when {
                    name.contains("-release", ignoreCase = true) -> releaseAsset = a
                    name.contains("-debug", ignoreCase = true) -> debugAsset = a
                    fallbackApk == null -> fallbackApk = a
                }
            }
        }

        val chosen = if (preferDebugChannel) {
            debugAsset ?: fallbackApk ?: releaseAsset
        } else {
            releaseAsset ?: debugAsset ?: fallbackApk
        } ?: error("Release me koi APK asset nahi mila. (manifestUrl=${manifestAssetUrl.orEmpty()})")

        val versionName = tagName.removePrefix("v").removePrefix("V").ifBlank {
            error("Release tag_name invalid hai")
        }
        val codeFromBody = Regex("versionCode\\s*=\\s*(\\d+)", RegexOption.IGNORE_CASE)
            .find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val computedCode = codeFromBody ?: semVerToVersionCode(versionName)
        val certFromBody = CERT_HEX_REGEX.find(body)?.value?.let(::normalizeHex).orEmpty()
        val isRelease = chosen === releaseAsset

        // Prefer API asset url for private repos? Caller handles private API asset lookup using assetUrl/id.
        val apiUrl = chosen.optString("url", "").trim()
        val browserUrl = chosen.optString("browser_download_url", "").trim()

        UpdateManifest(
            versionCode = computedCode,
            versionName = versionName,
            channel = if (isRelease) "release" else "debug",
            apkName = chosen.optString("name", "LYRA-AI-v$versionName.apk"),
            apkUrl = if (installedCertHex.isNotBlank() && isValidHttpsUrl(browserUrl)) browserUrl else browserUrl.ifBlank { apiUrl },
            sizeBytes = chosen.optLong("size", 0L).coerceAtLeast(0L),
            sha256 = "",
            signingCertSha256 = certFromBody,
            releaseNotes = body.ifBlank { "LYRA AI v$versionName" },
            publishedAt = publishedAt,
            mandatory = false,
            fromFallbackApi = true
        )
    }

    fun extractAssetUrlByName(releaseJson: String, assetName: String, preferApiUrl: Boolean): String? {
        return runCatching {
            val assets = JSONObject(releaseJson).optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                if (a.optString("name", "").equals(assetName, ignoreCase = true)) {
                    val key = if (preferApiUrl) "url" else "browser_download_url"
                    return a.optString(key, "").takeIf { isValidHttpsUrl(it) }
                }
            }
            null
        }.getOrNull()
    }

    fun extractFallbackApkApiUrl(releaseJson: String, preferDebugChannel: Boolean): String? {
        return runCatching {
            val assets = JSONObject(releaseJson).optJSONArray("assets") ?: return null
            var debugUrl: String? = null
            var releaseUrl: String? = null
            var otherUrl: String? = null
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val name = a.optString("name", "")
                if (!name.endsWith(".apk", ignoreCase = true)) continue
                val apiUrl = a.optString("url", "").takeIf { isValidHttpsUrl(it) } ?: continue
                when {
                    name.contains("-debug", ignoreCase = true) -> debugUrl = apiUrl
                    name.contains("-release", ignoreCase = true) -> releaseUrl = apiUrl
                    otherUrl == null -> otherUrl = apiUrl
                }
            }
            if (preferDebugChannel) debugUrl ?: otherUrl ?: releaseUrl
            else releaseUrl ?: debugUrl ?: otherUrl
        }.getOrNull()
    }

    fun parseLatestNonDraftReleaseJson(rawListJson: String): String? {
        return runCatching {
            val arr = JSONArray(rawListJson)
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                if (r.optBoolean("draft", false)) continue
                val assets = r.optJSONArray("assets") ?: continue
                val hasApk = (0 until assets.length()).any { idx ->
                    assets.optJSONObject(idx)?.optString("name", "")?.endsWith(".apk", ignoreCase = true) == true
                }
                if (hasApk) return r.toString()
            }
            null
        }.getOrNull()
    }

    fun semVerToVersionCode(versionName: String): Int {
        val parts = parseSemVerParts(versionName)
        val major = parts.getOrElse(0) { 1 }
        val minor = parts.getOrElse(1) { 0 }.coerceIn(0, 99)
        val patch = parts.getOrElse(2) { 0 }.coerceIn(0, 99)
        return major * 100 + minor * 10 + patch
    }

    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        return when {
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatEta(seconds: Long): String {
        if (seconds <= 0L) return ""
        return when {
            seconds < 60L -> "${seconds}s bacha hai"
            else -> "${seconds / 60}m ${seconds % 60}s bacha hai"
        }
    }

    fun buildRangeHeaderValue(existingBytes: Long): String? =
        if (existingBytes > 0L) "bytes=$existingBytes-" else null
}
