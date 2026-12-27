package com.lyra.ai.core.shizuku

import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.system.exitProcess

/**
 * Runs inside Shizuku's privileged shell process via UserService (AIDL).
 * Only executes strictly validated fixed-template commands from ShizukuBridge.
 */
class ShizukuShellService : IShizukuShellService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun execCommand(command: String): String {
        return try {
            val process = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            val finished = process.waitFor(COMMAND_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return "EXIT=-2\nShizuku command timeout (${COMMAND_TIMEOUT_SECONDS}s)"
            }
            val stdout = readCapped(process.inputStream)
            val stderr = readCapped(process.errorStream)
            val exitCode = process.exitValue()
            if (exitCode == 0) {
                "EXIT=0\n${stdout.trim()}"
            } else {
                "EXIT=$exitCode\n${stderr.ifBlank { stdout }.trim()}"
            }
        } catch (e: Exception) {
            "EXIT=-1\n${e.message ?: "Shell execution error"}"
        }
    }

    private fun readCapped(stream: java.io.InputStream): String {
        val buf = CharArray(2048)
        val sb = StringBuilder()
        BufferedReader(InputStreamReader(stream)).use { reader ->
            while (sb.length < MAX_OUTPUT_CHARS) {
                val n = reader.read(buf, 0, minOf(buf.size, MAX_OUTPUT_CHARS - sb.length))
                if (n <= 0) break
                sb.append(buf, 0, n)
            }
        }
        return sb.toString()
    }

    companion object {
        private const val MAX_OUTPUT_CHARS = 20 * 1024
        private const val COMMAND_TIMEOUT_SECONDS = 20L
    }
}
