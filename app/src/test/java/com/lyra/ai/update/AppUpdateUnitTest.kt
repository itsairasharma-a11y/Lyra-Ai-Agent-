package com.lyra.ai.update

import com.lyra.ai.core.update.UpdateConfig
import com.lyra.ai.core.update.UpdateParserAndVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppUpdateUnitTest {

    @Test
    fun `semantic version comparison matches 1_0_0 to 1_0_9 to 1_1_0 series`() {
        assertTrue(UpdateParserAndVerifier.isUpdateNewer(100, "1.0.0", 101, "1.0.1"))
        assertTrue(UpdateParserAndVerifier.isUpdateNewer(109, "1.0.9", 110, "1.1.0"))
        assertFalse(UpdateParserAndVerifier.isUpdateNewer(110, "1.1.0", 110, "1.1.0"))
        assertFalse(UpdateParserAndVerifier.isUpdateNewer(110, "1.1.0", 109, "1.0.9"))
        assertTrue(UpdateParserAndVerifier.isUpdateNewer(110, "1.1.0", 110, "1.1.1"))
    }

    @Test
    fun `parses valid update json manifest and normalizes hex digests`() {
        val json = """
            {
              "versionCode": 113,
              "versionName": "v1.1.3",
              "channel": "debug",
              "apkName": "LYRA-AI-v1.1.3-debug.apk",
              "apkUrl": "https://github.com/itsairasharma-a11y/Lyra-Ai-Agent-/releases/download/v1.1.3/LYRA-AI-v1.1.3-debug.apk",
              "sizeBytes": 35600123,
              "sha256": "AA:BB:CC:DD:11:22",
              "signingCertSha256": "01:23:45:67:89:AB:CD:EF",
              "releaseNotes": "Fast updates added",
              "publishedAt": "2026-12-31T08:00:00Z",
              "mandatory": false
            }
        """.trimIndent()

        val manifest = UpdateParserAndVerifier.parseUpdateManifestJson(json).getOrThrow()
        assertEquals(113, manifest.versionCode)
        assertEquals("1.1.3", manifest.versionName)
        assertEquals("aabbccdd1122", manifest.sha256)
        assertEquals("0123456789abcdef", manifest.signingCertSha256)
        assertEquals(35600123L, manifest.sizeBytes)
        assertFalse(manifest.fromFallbackApi)
    }

    @Test
    fun `rejects non-https manifest apkUrl`() {
        val json = """
            {
              "versionCode": 113,
              "versionName": "1.1.3",
              "apkUrl": "http://insecure.example.com/app.apk"
            }
        """.trimIndent()

        assertTrue(UpdateParserAndVerifier.parseUpdateManifestJson(json).isFailure)
    }

    @Test
    fun `parses github releases fallback json and prefers release asset`() {
        val json = """
            {
              "tag_name": "v1.1.4",
              "published_at": "2026-12-31T09:00:00Z",
              "body": "Build (`versionCode=114`)\nDebug signing cert SHA-256: `AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99`",
              "assets": [
                {
                  "name": "LYRA-AI-v1.1.4-debug.apk",
                  "size": 30000000,
                  "browser_download_url": "https://github.com/org/repo/releases/download/v1.1.4/LYRA-AI-v1.1.4-debug.apk",
                  "url": "https://api.github.com/repos/org/repo/releases/assets/1"
                },
                {
                  "name": "LYRA-AI-v1.1.4-release.apk",
                  "size": 28000000,
                  "browser_download_url": "https://github.com/org/repo/releases/download/v1.1.4/LYRA-AI-v1.1.4-release.apk",
                  "url": "https://api.github.com/repos/org/repo/releases/assets/2"
                }
              ]
            }
        """.trimIndent()

        val manifest = UpdateParserAndVerifier.parseGithubReleaseFallbackJson(json).getOrThrow()
        assertEquals(114, manifest.versionCode)
        assertEquals("1.1.4", manifest.versionName)
        assertEquals("release", manifest.channel)
        assertEquals("aabbccddeeff00112233445566778899", manifest.signingCertSha256)
        assertTrue(manifest.fromFallbackApi)
    }

    @Test
    fun `computes exact sha256 digest and builds range header`() {
        val temp = File.createTempFile("lyra_update_test", ".bin")
        try {
            temp.writeText("hello")
            assertEquals(
                "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824",
                UpdateParserAndVerifier.computeFileSha256(temp)
            )
        } finally {
            temp.delete()
        }
        assertNull(UpdateParserAndVerifier.buildRangeHeaderValue(0L))
        assertEquals("bytes=1024-", UpdateParserAndVerifier.buildRangeHeaderValue(1024L))
    }

    @Test
    fun `validates github repo format and https urls`() {
        assertTrue(UpdateParserAndVerifier.isValidGithubRepo("itsairasharma-a11y/Lyra-Ai-Agent-"))
        assertFalse(UpdateParserAndVerifier.isValidGithubRepo("not a repo"))
        assertFalse(UpdateParserAndVerifier.isValidGithubRepo("missing-slash"))
        assertTrue(UpdateParserAndVerifier.isValidHttpsUrl("https://example.com/update.json"))
        assertFalse(UpdateParserAndVerifier.isValidHttpsUrl("http://example.com/update.json"))
    }

    @Test
    fun `enforces 24h auto-check cooldown, live busy suppression, skip, and snooze`() {
        val now = 1_000_000_000L
        val freshConfig = UpdateConfig(lastCheckAtMs = 0L)
        assertTrue(UpdateParserAndVerifier.shouldRunAutoCheck(freshConfig, now, isOnline = true, isBusyLiveOrBuild = false))
        assertFalse(UpdateParserAndVerifier.shouldRunAutoCheck(freshConfig, now, isOnline = true, isBusyLiveOrBuild = true))
        assertFalse(UpdateParserAndVerifier.shouldRunAutoCheck(freshConfig, now, isOnline = false, isBusyLiveOrBuild = false))

        val recentConfig = freshConfig.copy(lastCheckAtMs = now - 60_000L)
        assertFalse(UpdateParserAndVerifier.shouldRunAutoCheck(recentConfig, now, isOnline = true, isBusyLiveOrBuild = false))

        val oldConfig = freshConfig.copy(lastCheckAtMs = now - UpdateConfig.AUTO_CHECK_COOLDOWN_MS - 1L)
        assertTrue(UpdateParserAndVerifier.shouldRunAutoCheck(oldConfig, now, isOnline = true, isBusyLiveOrBuild = false))

        val skipped = UpdateConfig(skippedVersionCode = 115)
        assertFalse(UpdateParserAndVerifier.shouldShowBannerForVersion(skipped, 115, now))
        assertTrue(UpdateParserAndVerifier.shouldShowBannerForVersion(skipped, 116, now))

        val snoozed = UpdateConfig(snoozeUntilMs = now + 10_000L)
        assertFalse(UpdateParserAndVerifier.shouldShowBannerForVersion(snoozed, 116, now))
        assertTrue(UpdateParserAndVerifier.shouldShowBannerForVersion(snoozed, 116, now + 20_000L))
    }

    @Test
    fun `normalizes full github urls into owner_repo`() {
        assertEquals(
            "itsairasharma-a11y/Lyra-Ai-Agent-",
            UpdateParserAndVerifier.normalizeGithubRepo("https://github.com/itsairasharma-a11y/Lyra-Ai-Agent-.git/")
        )
        assertTrue(
            UpdateParserAndVerifier.isValidGithubRepo("https://github.com/itsairasharma-a11y/Lyra-Ai-Agent-")
        )
    }

    @Test
    fun `fallback release parser matches debug channel for debug builds and skips drafts in list`() {
        val releaseJson = """
            {
              "tag_name": "v1.1.7",
              "draft": false,
              "assets": [
                {
                  "name": "LYRA-AI-v1.1.7-debug.apk",
                  "size": 29000000,
                  "browser_download_url": "https://github.com/org/repo/releases/download/v1.1.7/LYRA-AI-v1.1.7-debug.apk",
                  "url": "https://api.github.com/repos/org/repo/releases/assets/101"
                },
                {
                  "name": "LYRA-AI-v1.1.7-release.apk",
                  "size": 27000000,
                  "browser_download_url": "https://github.com/org/repo/releases/download/v1.1.7/LYRA-AI-v1.1.7-release.apk",
                  "url": "https://api.github.com/repos/org/repo/releases/assets/102"
                }
              ]
            }
        """.trimIndent()

        val debugManifest = UpdateParserAndVerifier.parseGithubReleaseFallbackJson(
            rawJson = releaseJson,
            preferDebugChannel = true
        ).getOrThrow()
        assertEquals("debug", debugManifest.channel)
        assertEquals("LYRA-AI-v1.1.7-debug.apk", debugManifest.apkName)

        assertEquals(
            "https://api.github.com/repos/org/repo/releases/assets/101",
            UpdateParserAndVerifier.extractFallbackApkApiUrl(releaseJson, preferDebugChannel = true)
        )
        assertEquals(
            "https://api.github.com/repos/org/repo/releases/assets/102",
            UpdateParserAndVerifier.extractFallbackApkApiUrl(releaseJson, preferDebugChannel = false)
        )

        val listJson = """
            [
              { "tag_name": "v1.1.8", "draft": true, "assets": [{ "name": "LYRA-AI-v1.1.8-debug.apk" }] },
              $releaseJson
            ]
        """.trimIndent()
        val chosen = UpdateParserAndVerifier.parseLatestNonDraftReleaseJson(listJson)
        assertTrue(chosen != null && chosen.contains("v1.1.7"))
    }
}

