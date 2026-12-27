package com.lyra.ai.core.termux

/**
 * Structured Termux Tool Discovery registry.
 * Scans real executables, paths, versions, and Android SDK environment variables
 * inside Termux. Never assumes a previously cached tool is still installed.
 */
data class DiscoveredTool(
    val name: String,
    val installed: Boolean,
    val path: String = "",
    val version: String = "",
    val category: String = "general"
)

data class ToolDiscoveryReport(
    val scannedAtMs: Long = System.currentTimeMillis(),
    val tools: Map<String, DiscoveredTool> = emptyMap(),
    val androidHome: String = "",
    val javaHome: String = "",
    val termuxPrefix: String = "",
    val rawError: String? = null
) {
    fun has(name: String): Boolean = tools[name.lowercase()]?.installed == true

    fun missingFrom(required: Collection<String>): List<String> =
        required.filter { !has(it) }.distinct()

    fun summaryLine(): String {
        val ok = tools.values.filter { it.installed }.map { it.name }.sorted()
        val missing = tools.values.filter { !it.installed }.map { it.name }.sorted()
        return buildString {
            append("Installed (${ok.size}): ${ok.joinToString(", ").ifEmpty { "none" }}")
            if (missing.isNotEmpty()) append(" | Missing (${missing.size}): ${missing.joinToString(", ")}")
            if (androidHome.isNotBlank()) append(" | SDK=$androidHome")
        }
    }

    fun installHintFor(missing: Collection<String>): String {
        val pkgs = missing.mapNotNull { PKG_MAP[it.lowercase()] }.distinct()
        return if (pkgs.isEmpty()) "" else "pkg update && pkg install -y ${pkgs.joinToString(" ")}"
    }

    companion object {
        private val PKG_MAP = mapOf(
            "git" to "git",
            "java" to "openjdk-17",
            "javac" to "openjdk-17",
            "gradle" to "gradle",
            "python3" to "python",
            "node" to "nodejs-lts",
            "npm" to "nodejs-lts",
            "clang" to "clang",
            "make" to "make",
            "cmake" to "cmake",
            "aapt2" to "aapt2",
            "d8" to "dx",
            "curl" to "curl",
            "jq" to "jq",
            "zip" to "zip",
            "unzip" to "unzip"
        )
    }
}

object TermuxToolDiscovery {
    private val TRACKED_TOOLS: List<Pair<String, String>> = listOf(
        "bash" to "shell",
        "sh" to "shell",
        "git" to "vcs",
        "java" to "jvm",
        "javac" to "jvm",
        "gradle" to "build",
        "aapt2" to "android",
        "d8" to "android",
        "sdkmanager" to "android",
        "python3" to "runtime",
        "node" to "runtime",
        "npm" to "runtime",
        "clang" to "native",
        "make" to "native",
        "cmake" to "native",
        "curl" to "net",
        "jq" to "util",
        "unzip" to "util",
        "zip" to "util"
    )

    val CATEGORY_BY_NAME: Map<String, String> = TRACKED_TOOLS.toMap()

    /**
     * POSIX-safe probe script executed inside Termux via RUN_COMMAND.
     * Emits deterministic `TOOL|name|installed|path|version` and `ENV|KEY|VAL` lines.
     */
    fun buildProbeCommand(): String {
        val names = TRACKED_TOOLS.joinToString(" ") { it.first }
        return buildString {
            append("""echo "ENV|PREFIX|${'$'}PREFIX"; """)
            append("""echo "ENV|JAVA_HOME|${'$'}JAVA_HOME"; """)
            append("""echo "ENV|ANDROID_HOME|${'$'}{ANDROID_HOME:-${'$'}ANDROID_SDK_ROOT}"; """)
            append("for t in $names; do ")
            append("""p=$(command -v "${'$'}t" 2>/dev/null || true); """)
            append("""if [ -n "${'$'}p" ]; then """)
            append("""v=""; """)
            append("""case "${'$'}t" in """)
            append("""java|javac) v=$("${'$'}p" -version 2>&1 | head -n1 | tr '|' ' ');; """)
            append("""gradle) v=$("${'$'}p" -v 2>/dev/null | grep -m1 '^Gradle ' | tr '|' ' ');; """)
            append("""aapt2) v=$("${'$'}p" version 2>&1 | head -n1 | tr '|' ' ');; """)
            append("""d8) v=$("${'$'}p" --version 2>&1 | head -n1 | tr '|' ' ');; """)
            append("""git|python3|node|npm|clang|make|cmake|curl|jq|bash|unzip|zip) v=$("${'$'}p" --version 2>&1 | head -n1 | tr '|' ' ');; """)
            append("""sh) v="posix-sh";; """)
            append("""sdkmanager) v=$("${'$'}p" --version 2>&1 | head -n1 | tr '|' ' ');; """)
            append("esac; ")
            append("""echo "TOOL|${'$'}t|1|${'$'}p|${'$'}v"; """)
            append("else ")
            append("""echo "TOOL|${'$'}t|0||"; """)
            append("fi; done")
        }
    }

    /**
     * Pure-JVM parser for [buildProbeCommand] output.
     */
    fun parseOutput(stdout: String, scannedAtMs: Long = System.currentTimeMillis()): ToolDiscoveryReport {
        val tools = linkedMapOf<String, DiscoveredTool>()
        var androidHome = ""
        var javaHome = ""
        var prefix = ""

        stdout.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { line ->
                val parts = line.split('|')
                when (parts.getOrNull(0)) {
                    "ENV" -> {
                        val key = parts.getOrNull(1).orEmpty()
                        val value = parts.drop(2).joinToString("|").trim()
                        when (key) {
                            "ANDROID_HOME" -> androidHome = value
                            "JAVA_HOME" -> javaHome = value
                            "PREFIX" -> prefix = value
                        }
                    }
                    "TOOL" -> {
                        val name = parts.getOrNull(1).orEmpty().lowercase()
                        if (name.isNotEmpty()) {
                            val installed = parts.getOrNull(2) == "1"
                            val path = parts.getOrNull(3).orEmpty().trim()
                            val version = parts.drop(4).joinToString("|").trim().take(80)
                            tools[name] = DiscoveredTool(
                                name = name,
                                installed = installed,
                                path = path,
                                version = version,
                                category = CATEGORY_BY_NAME[name] ?: "general"
                            )
                        }
                    }
                }
            }

        return ToolDiscoveryReport(
            scannedAtMs = scannedAtMs,
            tools = tools,
            androidHome = androidHome,
            javaHome = javaHome,
            termuxPrefix = prefix
        )
    }

    /**
     * Suggests required tools for a given user request/project type so pre-flight checks
     * run automatically before executing builds.
     */
    fun requiredToolsForGoal(goal: String): List<String> {
        val lower = goal.lowercase()
        return when {
            listOf("apk", "android", "gradle", "kotlin", "compose").any { it in lower } ->
                listOf("bash", "java", "gradle")
            listOf("python", "pip", "flask", "fastapi", "django", ".py").any { it in lower } ->
                listOf("bash", "python3")
            listOf("node", "npm", "react", "vite", "next", "express", "javascript", "typescript").any { it in lower } ->
                listOf("bash", "node", "npm")
            listOf("c++", "clang", "cmake", "native").any { it in lower } ->
                listOf("bash", "clang", "make")
            else -> listOf("bash")
        }
    }
}
