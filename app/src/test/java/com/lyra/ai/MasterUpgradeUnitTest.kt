package com.lyra.ai

import com.lyra.ai.core.coding.DevDiagnosticsEngine
import com.lyra.ai.core.coding.DevJobManager
import com.lyra.ai.core.coding.DevJobStatus
import com.lyra.ai.core.coding.DevMode
import com.lyra.ai.core.coding.DiagnosticCategory
import com.lyra.ai.core.coding.SecretRedactor
import com.lyra.ai.core.shizuku.ShizukuBridge
import com.lyra.ai.core.termux.TermuxToolDiscovery
import com.lyra.ai.core.tools.TaskDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Pure-JVM unit tests for LYRA Master Upgrade core engines.
 * Covers secret redaction, Termux tool discovery, self-diagnostics,
 * persistent job recovery, Shizuku UID 2000 separation, and parallel chat routing.
 */
class MasterUpgradeUnitTest {

    @Test
    fun secretRedactor_masksKeysTokensAndPasswords() {
        val raw = "curl -H 'Authorization: Bearer superSecretBearer123' " +
            "https://example.com?key=AIzaSyAbCdEfGhIjKlMnOpQrStUvWxYz12345 " +
            "GITHUB_TOKEN=ghp_1234567890abcdef1234567890abcdef password=mySuperPassword99"
        val clean = SecretRedactor.redact(raw)

        assertFalse(clean.contains("AIzaSyAbCdEfGhIjKlMnOpQrStUvWxYz12345"))
        assertFalse(clean.contains("ghp_1234567890abcdef1234567890abcdef"))
        assertFalse(clean.contains("superSecretBearer123"))
        assertFalse(clean.contains("mySuperPassword99"))
        assertTrue(clean.contains("[REDACTED_GOOGLE_KEY]"))
        assertTrue(clean.contains("[REDACTED_GH_TOKEN]"))
        assertTrue(clean.contains("[REDACTED_TOKEN]"))
    }

    @Test
    fun termuxToolDiscovery_parsesEnvPathsAndVersions() {
        val stdout = """
            ENV|PREFIX|/data/data/com.termux/files/usr
            ENV|JAVA_HOME|/data/data/com.termux/files/usr/lib/jvm/java-17-openjdk
            ENV|ANDROID_HOME|/data/data/com.termux/files/home/android-sdk
            TOOL|bash|1|/data/data/com.termux/files/usr/bin/bash|GNU bash, version 5.2.26
            TOOL|java|1|/data/data/com.termux/files/usr/bin/java|openjdk version "17.0.10"
            TOOL|gradle|0||
            TOOL|git|1|/data/data/com.termux/files/usr/bin/git|git version 2.44.0
        """.trimIndent()

        val report = TermuxToolDiscovery.parseOutput(stdout)
        assertTrue(report.has("bash"))
        assertTrue(report.has("java"))
        assertTrue(report.has("git"))
        assertFalse(report.has("gradle"))
        assertEquals("/data/data/com.termux/files/home/android-sdk", report.androidHome)
        assertEquals(listOf("gradle"), report.missingFrom(listOf("bash", "java", "gradle")))
        assertTrue(report.installHintFor(listOf("gradle")).contains("pkg install -y gradle"))
    }

    @Test
    fun devDiagnostics_classifiesRealBuildAndBridgeFailures() {
        val extApps = DevDiagnosticsEngine.diagnose("Error: allow-external-apps=true is not enabled", exitCode = 1)
        assertEquals(DiagnosticCategory.TERMUX_EXTERNAL_APPS, extApps.category)
        assertFalse(extApps.safeToAutoFix)

        val javaMismatch = DevDiagnosticsEngine.diagnose("Unsupported class file major version 65", exitCode = 1)
        assertEquals(DiagnosticCategory.JAVA_GRADLE_MISMATCH, javaMismatch.category)
        assertTrue(javaMismatch.boundedRetryAllowed)

        val sdkMissing = DevDiagnosticsEngine.diagnose("SDK location not found. Define ANDROID_HOME.", exitCode = 1)
        assertEquals(DiagnosticCategory.ANDROID_SDK_MISSING, sdkMissing.category)

        val missingTool = DevDiagnosticsEngine.diagnose("bash: gradle: command not found", exitCode = 127)
        assertEquals(DiagnosticCategory.MISSING_TOOL, missingTool.category)
        assertTrue(missingTool.rootCause.contains("gradle"))

        val diskFull = DevDiagnosticsEngine.diagnose("java.io.IOException: No space left on device", exitCode = 1)
        assertEquals(DiagnosticCategory.DISK_FULL, diskFull.category)

        val loop = DevDiagnosticsEngine.diagnose(
            errorText = "BUILD FAILED",
            exitCode = 1,
            previousAttemptsForError = DevDiagnosticsEngine.MAX_AUTO_RETRIES_PER_CATEGORY
        )
        assertEquals(DiagnosticCategory.STUCK_LOOP, loop.category)
        assertFalse(loop.boundedRetryAllowed)
    }

    @Test
    fun devJobManager_persistsAndRecoversRunningJobsOnRestart() {
        val tmpDir = Files.createTempDirectory("lyra_jobs_test").toFile()
        val storeFile = File(tmpDir, "jobs.json")
        try {
            val mgr1 = DevJobManager(storeFile)
            val job1 = mgr1.createJob("Build Calculator APK", "calculator", DevMode.BUILD, totalUnits = 4)
            mgr1.setStatus(job1.id, DevJobStatus.RUNNING)
            mgr1.updateJob(job1.id) { it.copy(completedUnits = 2, currentCommand = "gradle assembleDebug --key=AIzaSySecretKeyValue1234567890") }
            mgr1.appendLog(job1.id, "Compiling MainActivity.kt with token=ghp_1234567890abcdef1234567890abcdef")

            // Confirm real progress math & secret redaction before reload
            val live = mgr1.jobs.value.first()
            assertEquals(50, live.progressPercent())
            assertFalse(live.outputTail.contains("ghp_"))
            assertFalse(live.currentCommand.contains("AIzaSy"))

            // Simulate process death + restart
            val mgr2 = DevJobManager(storeFile)
            val recovered = mgr2.jobs.value.firstOrNull { it.id == job1.id }
            assertNotNull(recovered)
            assertEquals(DevJobStatus.INTERRUPTED_RECOVERABLE.name, recovered!!.status)
            assertEquals(2, recovered.completedUnits)

            // Dependency gating check
            val job2 = mgr2.createJob("Run Tests", "calculator", DevMode.BUILD, dependsOn = listOf(job1.id))
            assertFalse(mgr2.canStart(job2.id))
            mgr2.setStatus(job1.id, DevJobStatus.DONE)
            assertTrue(mgr2.canStart(job2.id))
            assertEquals(100, mgr2.jobs.value.first { it.id == job1.id }.progressPercent())
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun shizukuGuard_enforcesUid2000SeparationFromTermux() {
        val reason = ShizukuBridge.checkBlockedCommand("/data/data/com.termux/files/usr/bin/java -version")
        assertNotNull(reason)
        assertTrue(reason!!.contains("UID 2000"))

        val allowed = ShizukuBridge.checkBlockedCommand("dumpsys battery")
        assertNull(allowed)
    }

    @Test
    fun taskDispatcher_keepsMidBuildQuestionsInConversationEngine() {
        assertFalse(TaskDispatcher.looksLikeActionRequest("Which files are you creating?"))
        assertFalse(TaskDispatcher.looksLikeActionRequest("which files are you creating"))
        assertFalse(TaskDispatcher.looksLikeActionRequest("Kaunsi file bana rahe ho?"))
        assertFalse(TaskDispatcher.looksLikeActionRequest("status batao"))
        assertFalse(TaskDispatcher.looksLikeActionRequest("what error happened?"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("Create a Calculator APK"))
        assertTrue(TaskDispatcher.looksLikeActionRequest("run command echo LYRA_TEST"))
    }
}
