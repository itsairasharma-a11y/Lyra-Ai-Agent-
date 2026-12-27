package com.lyra.ai.core.wakeword

import android.content.Context
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

enum class WakeModelSource {
    ASSETS,
    FILES_DIR,
    MISSING
}

data class WakeModelFileInfo(
    val name: String,
    val present: Boolean,
    val sizeBytes: Long = 0L,
    val sha256Short: String = ""
)

data class WakeModelInspection(
    val source: WakeModelSource,
    val allRequiredPresent: Boolean,
    val encoderFile: String? = null,
    val decoderFile: String? = null,
    val joinerFile: String? = null,
    val tokensFile: String? = null,
    val bpeFile: String? = null,
    val keywordsFile: String? = null,
    val missing: List<String> = emptyList(),
    val files: List<WakeModelFileInfo> = emptyList(),
    val totalSizeBytes: Long = 0L
) {
    fun summaryLabel(): String = when {
        allRequiredPresent && source == WakeModelSource.ASSETS ->
            "Bundled assets/kws (${formatBytes(totalSizeBytes)})"
        allRequiredPresent && source == WakeModelSource.FILES_DIR ->
            "Local filesDir/kws (${formatBytes(totalSizeBytes)})"
        else -> "Missing: ${missing.joinToString(", ")}"
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1_048_576L -> String.format("%.1f MB", bytes / 1_048_576.0)
        bytes >= 1024L -> "${bytes / 1024L} KB"
        else -> "$bytes B"
    }
}

/**
 * Validates Sherpa-ONNX GigaSpeech Zipformer 3.3M INT8 KWS model files in either:
 * 1) `app/src/main/assets/kws/` (bundled by GitHub Actions CI build), or
 * 2) `context.filesDir/kws/` (extracted/provisioned in app-private storage, zero storage permission).
 *
 * Copies asset files into `filesDir/kws/` atomically when needed by native loaders and
 * exposes SHA-256 verification helpers for diagnostics & integrity checks.
 */
object WakeModelManager {

    const val MODEL_DIR_NAME = "kws"
    const val DEFAULT_KEYWORDS = "HEY LYRA\nHELLO LYRA\nWAKE UP LYRA\nLYRA"

    fun localModelDir(context: Context): File = File(context.filesDir, MODEL_DIR_NAME)

    fun inspect(context: Context): WakeModelInspection {
        val localDir = localModelDir(context)
        val localFiles = localDir.takeIf { it.isDirectory }
            ?.listFiles()
            ?.filter { it.isFile && it.length() > 0L }
            ?.associateBy { it.name }
            .orEmpty()

        val assetNames = runCatching { context.assets.list(MODEL_DIR_NAME)?.toList().orEmpty() }
            .getOrDefault(emptyList())

        val assetInspection = inspectNames(
            source = WakeModelSource.ASSETS,
            names = assetNames,
            sizeProvider = { name ->
                runCatching { context.assets.open("$MODEL_DIR_NAME/$name").use { streamSize(it) } }
                    .getOrDefault(0L)
            }
        )
        if (assetInspection.allRequiredPresent) return assetInspection

        val localInspection = inspectNames(
            source = WakeModelSource.FILES_DIR,
            names = localFiles.keys.toList(),
            sizeProvider = { name -> localFiles[name]?.length() ?: 0L },
            shaProvider = { name ->
                localFiles[name]?.let { f -> runCatching { sha256Hex(f).take(12) }.getOrDefault("") }.orEmpty()
            }
        )
        if (localInspection.allRequiredPresent) return localInspection

        return if (localFiles.isNotEmpty()) localInspection else assetInspection.copy(source = WakeModelSource.MISSING)
    }

    /**
     * Pure JVM-testable inspection helper.
     */
    internal fun inspectNames(
        source: WakeModelSource,
        names: List<String>,
        sizeProvider: (String) -> Long = { 1L },
        shaProvider: (String) -> String = { "" }
    ): WakeModelInspection {
        val encoder = names.firstOrNull { it.startsWith("encoder") && it.endsWith(".onnx") && sizeProvider(it) > 0L }
        val decoder = names.firstOrNull { it.startsWith("decoder") && it.endsWith(".onnx") && sizeProvider(it) > 0L }
        val joiner = names.firstOrNull { it.startsWith("joiner") && it.endsWith(".onnx") && sizeProvider(it) > 0L }
        val tokens = names.firstOrNull { it == "tokens.txt" && sizeProvider(it) > 0L }
        val bpe = names.firstOrNull { it == "bpe.model" && sizeProvider(it) > 0L }
        val keywords = names.firstOrNull { it == "keywords.txt" && sizeProvider(it) > 0L }

        val missing = buildList {
            if (encoder == null) add("encoder*.onnx")
            if (decoder == null) add("decoder*.onnx")
            if (joiner == null) add("joiner*.onnx")
            if (tokens == null) add("tokens.txt")
            if (keywords == null) add("keywords.txt")
        }

        val tracked = listOfNotNull(encoder, decoder, joiner, tokens, bpe, keywords).distinct()
        val fileInfos = tracked.map { name ->
            WakeModelFileInfo(
                name = name,
                present = true,
                sizeBytes = sizeProvider(name),
                sha256Short = shaProvider(name)
            )
        }
        val total = fileInfos.sumOf { it.sizeBytes }
        return WakeModelInspection(
            source = source,
            allRequiredPresent = missing.isEmpty(),
            encoderFile = encoder,
            decoderFile = decoder,
            joinerFile = joiner,
            tokensFile = tokens,
            bpeFile = bpe,
            keywordsFile = keywords,
            missing = missing,
            files = fileInfos,
            totalSizeBytes = total
        )
    }

    /**
     * Ensures asset-bundled KWS model files are copied into `filesDir/kws` atomically
     * so native libraries can open real filesystem paths directly.
     */
    fun ensureLocalCopyFromAssets(context: Context, inspection: WakeModelInspection): Result<File> = runCatching {
        val dir = localModelDir(context)
        if (!dir.exists() && !dir.mkdirs()) {
            error("filesDir/kws create nahi ho saka.")
        }
        if (inspection.source == WakeModelSource.FILES_DIR && inspection.allRequiredPresent) {
            return@runCatching dir
        }
        require(inspection.source == WakeModelSource.ASSETS && inspection.allRequiredPresent) {
            "Model assets missing: ${inspection.missing.joinToString(", ")}"
        }
        for (fileInfo in inspection.files) {
            val target = File(dir, fileInfo.name)
            if (target.exists() && target.length() > 0L) continue
            val tmp = File(dir, "${fileInfo.name}.tmp")
            context.assets.open("$MODEL_DIR_NAME/${fileInfo.name}").use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
        dir
    }

    fun writeCustomKeywordsFile(context: Context, rawPhrases: String, existingKeywordsFile: File?): File {
        val dir = localModelDir(context).apply { mkdirs() }
        val target = File(dir, "keywords.txt")
        val cleaned = rawPhrases
            .split(',', '\n')
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .distinct()
        if (cleaned.isEmpty()) {
            return existingKeywordsFile ?: target
        }
        // Only write direct token format when user supplies space-separated token lines;
        // otherwise preserve the bundled token-encoded keywords.txt to avoid breaking KWS.
        val hasEncodedLines = cleaned.any { line -> line.contains('@') || line.contains('▁') }
        if (hasEncodedLines) {
            val tmp = File(dir, "keywords.txt.tmp")
            tmp.writeText(cleaned.joinToString("\n") + "\n", Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            return target
        }
        return existingKeywordsFile ?: target
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyFileSha256(file: File, expectedSha256Hex: String): Boolean {
        if (!file.exists() || !file.isFile || file.length() == 0L) return false
        val actual = runCatching { sha256Hex(file) }.getOrNull() ?: return false
        return actual.equals(expectedSha256Hex.trim(), ignoreCase = true)
    }

    private fun streamSize(input: InputStream): Long {
        val buf = ByteArray(4096)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
        }
        return total
    }
}
