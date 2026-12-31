package com.lyra.ai.core.skills.security

import com.lyra.ai.core.skills.model.ISkillPackageParser
import com.lyra.ai.core.skills.model.SkillApiSpec
import com.lyra.ai.core.skills.model.SkillManifest
import com.lyra.ai.core.skills.model.SkillRuntimeType
import com.lyra.ai.core.skills.model.SkillSourceType
import com.lyra.ai.core.skills.model.StagedSkillPackage
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Component #4: Skill Package Parser.
 * - Extracts ZIP archives safely with strict canonical ZipSlip confinement, entry count limits,
 *   uncompressed byte limits, and compression-ratio zip-bomb protection.
 * - Parses and validates JSON manifests (`lyra-skill.json` / `skill.json`) AND YAML/Markdown
 *   `SKILL.md` skills, as well as standalone `.py`, `.js`, `.sh` packages with accompanying metadata.
 * - Rejects malformed manifests cleanly without silent coercion.
 */
class SkillPackageParser : ISkillPackageParser {

    override fun extractZipSafely(zipFile: File, destDir: File): Result<Pair<Int, Long>> = runCatching {
        require(zipFile.exists() && zipFile.isFile) { "ZIP file मौजूद नहीं hai." }
        if (destDir.exists()) destDir.deleteRecursively()
        destDir.mkdirs()

        val canonicalDest = destDir.canonicalFile
        val canonicalPrefix = canonicalDest.path + File.separator
        val zipSize = zipFile.length().coerceAtLeast(1L)

        var fileCount = 0
        var totalBytes = 0L
        val buffer = ByteArray(8192)

        ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val rawName = entry.name.replace('\\', '/')
                if (rawName.contains("..") || rawName.startsWith("/") || rawName.contains("\u0000")) {
                    error("Blocked unsafe ZIP entry path (path traversal): $rawName")
                }

                val targetFile = File(canonicalDest, rawName)
                val canonicalTarget = targetFile.canonicalFile
                if (canonicalTarget.path != canonicalDest.path && !canonicalTarget.path.startsWith(canonicalPrefix)) {
                    error("Blocked ZipSlip escape outside target directory: $rawName")
                }

                if (entry.isDirectory) {
                    canonicalTarget.mkdirs()
                    zis.closeEntry()
                    continue
                }

                fileCount++
                if (fileCount > MAX_ZIP_ENTRIES) {
                    error("ZIP archive exceeds max file count ($MAX_ZIP_ENTRIES).")
                }

                canonicalTarget.parentFile?.mkdirs()
                FileOutputStream(canonicalTarget).use { fos ->
                    while (true) {
                        val read = zis.read(buffer)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > MAX_UNCOMPRESSED_BYTES) {
                            error("ZIP archive exceeds max uncompressed size (${MAX_UNCOMPRESSED_BYTES / (1024 * 1024)} MB).")
                        }
                        if (zipSize > 1024L && totalBytes > zipSize * MAX_EXPANSION_RATIO && totalBytes > 2L * 1024L * 1024L) {
                            error("Suspicious ZIP expansion ratio detected (possible zip bomb).")
                        }
                        fos.write(buffer, 0, read)
                    }
                }
                zis.closeEntry()
            }
        }

        if (fileCount == 0) error("ZIP package empty hai — koi valid skill files nahi mili.")
        unwrapSingleRootFolderIfPresent(canonicalDest)
        fileCount to totalBytes
    }

    /**
     * GitHub zipballs place everything inside one `<owner>-<repo>-<sha>/` folder.
     * Flatten one outer wrapper folder cleanly when it contains the actual manifest.
     */
    private fun unwrapSingleRootFolderIfPresent(rootDir: File) {
        val children = rootDir.listFiles()?.filterNot { it.name.startsWith(".") } ?: return
        if (children.size == 1 && children[0].isDirectory) {
            val inner = children[0]
            val hasTopManifest = File(rootDir, "lyra-skill.json").exists() ||
                File(rootDir, "skill.json").exists() ||
                File(rootDir, "SKILL.md").exists()
            val hasInnerSkillFile = inner.walkTopDown().any {
                it.isFile && it.name in setOf("lyra-skill.json", "skill.json", "SKILL.md", "README.md")
            }
            if (!hasTopManifest && hasInnerSkillFile) {
                inner.listFiles()?.forEach { child ->
                    val dest = File(rootDir, child.name)
                    if (!child.renameTo(dest)) {
                        child.copyRecursively(dest, overwrite = true)
                        child.deleteRecursively()
                    }
                }
                inner.deleteRecursively()
            }
        }
    }

    override fun parseAndValidateDirectory(
        dir: File,
        sourceType: SkillSourceType,
        sourceLocation: String
    ): Result<StagedSkillPackage> = runCatching {
        require(dir.exists() && dir.isDirectory) { "Staging directory invalid hai." }

        val jsonManifestFile = listOf("lyra-skill.json", "skill.json", "manifest.json")
            .map { File(dir, it) }
            .firstOrNull { it.exists() && it.isFile }
            ?: dir.walkTopDown().maxDepth(5)
                .filter { it.isFile && it.name in setOf("lyra-skill.json", "skill.json") }
                .minByOrNull { it.relativeTo(dir).path.count { ch -> ch == '/' || ch == '\\' } }

        val skillMdFile = listOf("SKILL.md", "skill.md")
            .map { File(dir, it) }
            .firstOrNull { it.exists() && it.isFile }
            ?: dir.walkTopDown().maxDepth(5)
                .filter { it.isFile && it.name.equals("SKILL.md", ignoreCase = true) }
                .minByOrNull { it.relativeTo(dir).path.count { ch -> ch == '/' || ch == '\\' } }

        val readmeFallback = listOf("README.md", "readme.md", "Readme.md")
            .map { File(dir, it) }
            .firstOrNull { it.exists() && it.isFile }

        val manifestRaw: String
        val parsedManifest: SkillManifest

        when {
            jsonManifestFile != null -> {
                manifestRaw = jsonManifestFile.readText(Charsets.UTF_8)
                val baseDir = jsonManifestFile.parentFile ?: dir
                val parsed = parseManifestJson(manifestRaw).getOrThrow()
                val enriched = if (parsed.repositoryUrl.isBlank() && sourceLocation.startsWith("http")) {
                    parsed.copy(repositoryUrl = sourceLocation)
                } else parsed
                parsedManifest = resolveRelativeEntryPoint(enriched, dir, baseDir)
            }
            skillMdFile != null -> {
                manifestRaw = skillMdFile.readText(Charsets.UTF_8)
                val baseDir = skillMdFile.parentFile ?: dir
                val fallbackId = inferIdFromSource(sourceLocation, baseDir.name)
                val parsed = parseSkillMarkdown(manifestRaw, fallbackId, sourceLocation).getOrThrow()
                parsedManifest = resolveRelativeEntryPoint(parsed, dir, baseDir)
            }
            readmeFallback != null -> {
                val readmeText = readmeFallback.readText(Charsets.UTF_8)
                manifestRaw = readmeText
                val fallbackId = inferIdFromSource(sourceLocation, dir.name)
                val parsed = parseSkillMarkdown(readmeText, fallbackId, sourceLocation).getOrThrow()
                parsedManifest = parsed.copy(entryPoint = readmeFallback.name)
            }
            else -> {
                error("Valid skill package nahi mila: root me 'lyra-skill.json', 'skill.json', ya 'SKILL.md' required hai.")
            }
        }

        val validationErrors = validateManifest(parsedManifest)
        if (validationErrors.isNotEmpty()) {
            error("Manifest validation fail: ${validationErrors.joinToString("; ")}")
        }

        // Confirm non-API/non-native entryPoint exists inside package
        if (parsedManifest.runtimeType != SkillRuntimeType.API && parsedManifest.runtimeType != SkillRuntimeType.NATIVE) {
            val entryFile = resolveConfinedFile(dir, parsedManifest.entryPoint)
            require(entryFile.exists() && entryFile.isFile) {
                "Entry point file package me missing hai: ${parsedManifest.entryPoint}"
            }
        }

        val files = dir.walkTopDown().filter { it.isFile }.toList()
        val totalBytes = files.sumOf { it.length() }
        val sha256 = computeSha256OfFiles(dir, files)

        StagedSkillPackage(
            manifest = parsedManifest,
            sourceType = sourceType,
            sourceLocation = sourceLocation,
            stagingDirPath = dir.absolutePath,
            packageSha256 = sha256,
            fileCount = files.size,
            totalBytes = totalBytes,
            zipSlipChecked = true,
            manifestRaw = manifestRaw
        )
    }

    private fun resolveRelativeEntryPoint(manifest: SkillManifest, rootDir: File, manifestDir: File): SkillManifest {
        if (manifestDir.canonicalPath == rootDir.canonicalPath) return manifest
        val relBase = manifestDir.relativeTo(rootDir).path.replace('\\', '/')
        val ep = manifest.entryPoint.trim().removePrefix("./")
        val combined = if (ep.startsWith("$relBase/")) ep else "$relBase/$ep"
        return manifest.copy(entryPoint = combined)
    }

    override fun parseManifestJson(rawJson: String): Result<SkillManifest> = runCatching {
        val trimmed = rawJson.trim()
        require(trimmed.startsWith("{")) { "Manifest valid JSON object nahi hai." }
        val obj = JSONObject(trimmed)

        val id = normalizeSkillId(obj.optString("id", ""))
        val name = obj.optString("name", "").trim()
        val description = obj.optString("description", "").trim()
        val version = obj.optString("version", "").trim().ifBlank { "1.0.0" }
        val author = obj.optString("author", "").trim().ifBlank { "Unknown" }
        val repoUrl = obj.optString("repositoryUrl", obj.optString("repository", "")).trim()
        val runtimeStr = obj.optString("runtimeType", obj.optString("runtime", "")).trim()
        val runtime = parseRuntimeType(runtimeStr)
            ?: error("Unsupported or missing runtimeType: '$runtimeStr'. Use instruction, native, javascript, python, shell, or api.")

        val entryPoint = obj.optString("entryPoint", obj.optString("entry", "")).trim().let {
            if (it.isBlank() && runtime == SkillRuntimeType.INSTRUCTION) "SKILL.md"
            else if (it.isBlank() && (runtime == SkillRuntimeType.API || runtime == SkillRuntimeType.NATIVE)) "api"
            else it
        }

        val deps = jsonStringList(obj.optJSONArray("dependencies"))
        val perms = jsonStringList(obj.optJSONArray("requiredPermissions"))
        val minReqs = jsonStringList(obj.optJSONArray("minRuntimeRequirements"))
        val tags = jsonStringList(obj.optJSONArray("tags"))
        val minSdk = obj.optInt("supportedAndroidMinSdk", obj.optInt("minAndroidSdk", 24))
        val maxSdk = obj.optInt("supportedAndroidMaxSdk", obj.optInt("maxAndroidSdk", 99))
        val sha256 = obj.optString("integritySha256", obj.optString("sha256", "")).trim().lowercase(Locale.ROOT)
        val nativeTool = obj.optString("nativeToolName", "").trim()

        val apiSpecObj = obj.optJSONObject("apiSpec")
        val apiSpec = apiSpecObj?.let { api ->
            val hdrObj = api.optJSONObject("headers")
            val headers = buildMap {
                hdrObj?.keys()?.forEach { k -> put(k, hdrObj.optString(k, "")) }
            }
            SkillApiSpec(
                method = api.optString("method", "GET").uppercase(Locale.ROOT),
                url = api.optString("url", "").trim(),
                headers = headers,
                bodyTemplate = api.optString("bodyTemplate", ""),
                allowedDomains = jsonStringList(api.optJSONArray("allowedDomains")),
                timeoutMs = api.optLong("timeoutMs", 15_000L).coerceIn(2_000L, 60_000L)
            )
        }

        SkillManifest(
            id = id,
            name = name,
            description = description,
            version = version,
            author = author,
            repositoryUrl = repoUrl,
            entryPoint = entryPoint,
            runtimeType = runtime,
            dependencies = deps,
            requiredPermissions = perms,
            supportedAndroidMinSdk = minSdk,
            supportedAndroidMaxSdk = maxSdk,
            minRuntimeRequirements = minReqs,
            integritySha256 = sha256,
            tags = tags,
            apiSpec = apiSpec,
            nativeToolName = nativeTool
        )
    }

    override fun parseSkillMarkdown(rawMd: String, fallbackId: String, sourceLocation: String): Result<SkillManifest> = runCatching {
        val text = rawMd.trim()
        require(text.isNotEmpty()) { "SKILL.md empty hai." }

        val frontmatter = mutableMapOf<String, String>()
        var body = text
        if (text.startsWith("---")) {
            val endIdx = text.indexOf("\n---", startIndex = 3)
            if (endIdx > 3) {
                val fmBlock = text.substring(3, endIdx).trim()
                body = text.substring(endIdx + 4).trim()
                fmBlock.lines().forEach { line ->
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val k = line.substring(0, colon).trim().lowercase(Locale.ROOT)
                        val v = line.substring(colon + 1).trim().trim('"', '\'')
                        if (k.isNotEmpty()) frontmatter[k] = v
                    }
                }
            }
        }

        val headingTitle = body.lines().firstOrNull { it.trim().startsWith("# ") }
            ?.trim()?.removePrefix("# ")?.trim().orEmpty()

        val rawName = frontmatter["name"].orEmpty().ifBlank { headingTitle }
            .ifBlank { fallbackId.replace('-', ' ').replaceFirstChar { it.uppercase() } }
        val id = normalizeSkillId(frontmatter["id"].orEmpty().ifBlank { rawName }.ifBlank { fallbackId })
        val firstPara = body.lines()
            .filter { it.isNotBlank() && !it.trim().startsWith("#") && !it.trim().startsWith("```") }
            .take(2)
            .joinToString(" ")
            .take(220)
        val desc = frontmatter["description"].orEmpty().ifBlank { firstPara }
            .ifBlank { "SKILL.md instruction package" }

        val version = frontmatter["version"].orEmpty().ifBlank { "1.0.0" }
        val author = frontmatter["author"].orEmpty().ifBlank { "Community" }
        val runtime = parseRuntimeType(frontmatter["runtime"].orEmpty().ifBlank { frontmatter["runtimetype"].orEmpty() })
            ?: SkillRuntimeType.INSTRUCTION
        val entry = frontmatter["entrypoint"].orEmpty().ifBlank { frontmatter["entry"].orEmpty() }
            .ifBlank { "SKILL.md" }
        val deps = splitCsvList(frontmatter["dependencies"].orEmpty())
        val perms = splitCsvList(frontmatter["permissions"].orEmpty().ifBlank { frontmatter["requiredpermissions"].orEmpty() })
        val minReqs = splitCsvList(frontmatter["minruntimerequirements"].orEmpty().ifBlank { frontmatter["requirements"].orEmpty() })
        val tags = splitCsvList(frontmatter["tags"].orEmpty())

        SkillManifest(
            id = id,
            name = rawName,
            description = desc,
            version = version,
            author = author,
            repositoryUrl = frontmatter["repository"].orEmpty().ifBlank { sourceLocation },
            entryPoint = entry,
            runtimeType = runtime,
            dependencies = deps,
            requiredPermissions = perms,
            supportedAndroidMinSdk = frontmatter["minsdk"]?.toIntOrNull() ?: 24,
            supportedAndroidMaxSdk = frontmatter["maxsdk"]?.toIntOrNull() ?: 99,
            minRuntimeRequirements = minReqs,
            integritySha256 = frontmatter["sha256"].orEmpty(),
            tags = tags
        )
    }

    override fun validateManifest(manifest: SkillManifest): List<String> {
        val errors = mutableListOf<String>()
        if (!Regex("""^[a-z0-9][a-z0-9._-]{1,63}$""").matches(manifest.id)) {
            errors.add("Skill ID invalid hai ('${manifest.id}'); lowercase letters, digits, '.', '_', '-' (2-64 chars) use karo.")
        }
        if (manifest.name.isBlank() || manifest.name.length > 80) {
            errors.add("Skill name blank nahi ho sakta (max 80 chars).")
        }
        if (manifest.description.isBlank()) {
            errors.add("Skill description required hai.")
        }
        if (manifest.version.isBlank() || !Regex("""^[A-Za-z0-9._+-]{1,32}$""").matches(manifest.version)) {
            errors.add("Skill version invalid hai: '${manifest.version}'.")
        }
        if (manifest.entryPoint.isBlank() || manifest.entryPoint.contains("..")) {
            errors.add("Invalid entryPoint: '${manifest.entryPoint}'.")
        }
        if (manifest.supportedAndroidMinSdk < 21 || manifest.supportedAndroidMinSdk > manifest.supportedAndroidMaxSdk) {
            errors.add("Invalid Android SDK range (${manifest.supportedAndroidMinSdk}..${manifest.supportedAndroidMaxSdk}).")
        }
        if (manifest.integritySha256.isNotBlank() && !Regex("""^[0-9a-f]{64}$""").matches(manifest.integritySha256)) {
            errors.add("integritySha256 valid 64-char hex SHA-256 nahi hai.")
        }
        if (manifest.runtimeType == SkillRuntimeType.API) {
            val api = manifest.apiSpec
            if (api == null || !api.url.startsWith("https://", ignoreCase = true)) {
                errors.add("API skill ke liye HTTPS url wala apiSpec required hai.")
            }
        }
        return errors
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "").trim()
                if (s.isNotEmpty()) add(s)
            }
        }
    }

    private fun splitCsvList(raw: String): List<String> =
        raw.trim('[', ']', ' ')
            .split(',', ';')
            .map { it.trim().trim('"', '\'') }
            .filter { it.isNotEmpty() }

    private fun parseRuntimeType(raw: String): SkillRuntimeType? = when (raw.trim().lowercase(Locale.ROOT)) {
        "instruction", "skill.md", "md", "markdown" -> SkillRuntimeType.INSTRUCTION
        "native", "android" -> SkillRuntimeType.NATIVE
        "javascript", "js", "node" -> SkillRuntimeType.JAVASCRIPT
        "python", "py", "python3" -> SkillRuntimeType.PYTHON
        "shell", "sh", "bash", "termux" -> SkillRuntimeType.SHELL
        "api", "http", "https", "rest" -> SkillRuntimeType.API
        else -> null
    }

    private fun inferIdFromSource(source: String, dirName: String): String {
        val tail = source.trim().trimEnd('/').substringAfterLast('/').removeSuffix(".git").removeSuffix(".zip")
        return normalizeSkillId(tail.ifBlank { dirName }.ifBlank { "custom-skill" })
    }

    companion object {
        const val MAX_ZIP_ENTRIES = 256
        const val MAX_UNCOMPRESSED_BYTES = 50L * 1024L * 1024L
        const val MAX_EXPANSION_RATIO = 50L

        fun normalizeSkillId(raw: String): String = raw
            .trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("""[^a-z0-9._-]+"""), "-")
            .trim('-', '.')
            .take(64)

        fun resolveConfinedFile(baseDir: File, relativePath: String): File {
            val clean = relativePath.replace('\\', '/').trimStart('/')
            require(!clean.contains("..") && !clean.contains("\u0000")) { "Unsafe relative path: $relativePath" }
            val baseCanonical = baseDir.canonicalFile
            val targetCanonical = File(baseCanonical, clean).canonicalFile
            require(targetCanonical.path == baseCanonical.path || targetCanonical.path.startsWith(baseCanonical.path + File.separator)) {
                "Path escapes skill sandbox: $relativePath"
            }
            return targetCanonical
        }

        fun computeSha256OfFiles(rootDir: File, files: List<File>): String {
            val md = MessageDigest.getInstance("SHA-256")
            files.sortedBy { it.relativeTo(rootDir).path.replace('\\', '/') }.forEach { f ->
                val rel = f.relativeTo(rootDir).path.replace('\\', '/')
                md.update(rel.toByteArray(Charsets.UTF_8))
                md.update(0)
                f.inputStream().use { input ->
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        md.update(buf, 0, n)
                    }
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
