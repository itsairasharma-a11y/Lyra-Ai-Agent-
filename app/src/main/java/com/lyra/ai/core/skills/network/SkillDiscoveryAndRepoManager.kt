package com.lyra.ai.core.skills.network

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.lyra.ai.core.skills.model.GitHubRepoSummary
import com.lyra.ai.core.skills.model.IGitHubConnector
import com.lyra.ai.core.skills.model.ISkillDiscoveryEngine
import com.lyra.ai.core.skills.model.ISkillPackageParser
import com.lyra.ai.core.skills.model.ISkillRepositoryManager
import com.lyra.ai.core.skills.model.ISkillSourceConnector
import com.lyra.ai.core.skills.model.SkillSourceType
import com.lyra.ai.core.skills.model.StagedSkillPackage
import com.lyra.ai.core.skills.security.SkillPackageParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Component #2: Skill Discovery Engine.
 * Searches GitHub repositories with TTL caching, pagination, and repo inspection.
 */
class SkillDiscoveryEngine(
    private val githubConnector: IGitHubConnector
) : ISkillDiscoveryEngine {

    private data class CacheEntry(
        val repos: List<GitHubRepoSummary>,
        val savedAtMs: Long
    )

    private val searchCache = ConcurrentHashMap<String, CacheEntry>()

    override suspend fun discoverSkills(
        query: String,
        sort: String,
        page: Int
    ): Result<List<GitHubRepoSummary>> {
        val clean = query.trim()
        val effectiveQuery = when {
            clean.isBlank() -> "SKILL.md OR lyra-skill OR ai-agent-skill"
            clean.contains("topic:", true) || clean.contains("in:", true) -> clean
            else -> "$clean (SKILL.md OR skill OR agent OR cli)"
        }
        val cacheKey = "${effectiveQuery.lowercase()}|$sort|$page"
        val cached = searchCache[cacheKey]
        if (cached != null && System.currentTimeMillis() - cached.savedAtMs < CACHE_TTL_MS) {
            return Result.success(cached.repos)
        }
        val res = githubConnector.searchRepositories(
            query = effectiveQuery,
            sort = sort,
            page = page,
            perPage = 20
        )
        res.onSuccess { list ->
            searchCache[cacheKey] = CacheEntry(list, System.currentTimeMillis())
        }
        return res
    }

    override suspend fun inspectRepository(repoUrlOrSlug: String): Result<GitHubRepoSummary> {
        val (owner, repo) = GitHubConnector.parseOwnerRepo(repoUrlOrSlug)
            ?: return Result.failure(IllegalArgumentException("Valid GitHub repository URL ya 'owner/repo' slug do."))
        return githubConnector.getRepositoryDetails(owner, repo).mapCatching { summary ->
            val paths = githubConnector.fetchRepoTreePaths(owner, repo, summary.defaultBranch).getOrDefault(emptyList())
            val hasLyraManifest = paths.any { it.endsWith("lyra-skill.json") || it.endsWith("skill.json") }
            val hasSkillMd = paths.any { it.equals("SKILL.md", true) || it.endsWith("/SKILL.md", true) }
            val hasPy = paths.any { it.endsWith(".py") }
            val hasJs = paths.any { it.endsWith(".js") }
            val hasSh = paths.any { it.endsWith(".sh") }
            val detected = when {
                hasLyraManifest -> "JSON Skill Package"
                hasSkillMd -> "SKILL.md Package"
                hasPy -> "Python Script Repo"
                hasJs -> "JavaScript Repo"
                hasSh -> "Shell Script Repo"
                else -> summary.detectedSkillKind
            }
            summary.copy(detectedSkillKind = detected)
        }
    }

    fun clearCache() {
        searchCache.clear()
    }

    companion object {
        private const val CACHE_TTL_MS = 3L * 60L * 1000L
    }
}

/**
 * Extensible GitHub Repo source connector.
 */
class GitHubRepoSourceConnector(
    private val githubConnector: GitHubConnector,
    private val parser: ISkillPackageParser
) : ISkillSourceConnector {
    override val connectorId: String = "github_repo"
    override val displayName: String = "GitHub Repository"

    override fun supports(input: String): Boolean =
        GitHubConnector.parseOwnerRepo(input) != null && !input.trim().endsWith(".zip", ignoreCase = true)

    override suspend fun stageFromSource(input: String, stagingRoot: File): Result<StagedSkillPackage> {
        val (owner, repo) = GitHubConnector.parseOwnerRepo(input)
            ?: return Result.failure(IllegalArgumentException("Invalid GitHub repo: $input"))
        val details = githubConnector.getRepositoryDetails(owner, repo).getOrElse {
            return Result.failure(it)
        }
        val branch = details.defaultBranch.ifBlank { "main" }
        val treePaths = githubConnector.fetchRepoTreePaths(owner, repo, branch).getOrNull()

        // If tree is large (> MAX_ZIP_ENTRIES - 16) or clearly a multi-skill catalog / huge app repo,
        // stage ONLY the skill manifests, SKILL.md files, README, and small entry scripts directly!
        val isLargeRepo = treePaths != null && treePaths.size > 240
        if (!isLargeRepo) {
            val zipUrl = details.releaseZipUrl
                ?: githubConnector.zipballUrlFor(owner, repo, branch)
            val stageDir = File(stagingRoot, "stage_${UUID.randomUUID().toString().take(8)}").apply { mkdirs() }
            val zipFile = File(stageDir, "repo.zip")
            val dlRes = githubConnector.downloadFile(zipUrl, zipFile)
            if (dlRes.isSuccess) {
                val extractDir = File(stageDir, "unpacked")
                val extractRes = parser.extractZipSafely(zipFile, extractDir)
                zipFile.delete()
                if (extractRes.isSuccess) {
                    val parsed = parser.parseAndValidateDirectory(
                        dir = extractDir,
                        sourceType = SkillSourceType.GITHUB_REPO,
                        sourceLocation = details.htmlUrl
                    )
                    if (parsed.isSuccess) return parsed
                }
            }
            stageDir.deleteRecursively()
        }

        // Smart targeted staging via GitHub tree + raw file fetch (handles huge multi-thousand-file repos cleanly)
        return stageLightweightFromGitHubTree(
            owner = owner,
            repo = repo,
            branch = branch,
            details = details,
            treePaths = treePaths.orEmpty(),
            stagingRoot = stagingRoot
        )
    }

    private suspend fun stageLightweightFromGitHubTree(
        owner: String,
        repo: String,
        branch: String,
        details: com.lyra.ai.core.skills.model.GitHubRepoSummary,
        treePaths: List<String>,
        stagingRoot: File
    ): Result<StagedSkillPackage> {
        val stageDir = File(stagingRoot, "stage_${UUID.randomUUID().toString().take(8)}").apply { mkdirs() }
        val unpackDir = File(stageDir, "unpacked").apply { mkdirs() }

        return runCatching {
            val topManifests = treePaths.filter { p ->
                val name = p.substringAfterLast('/')
                name.equals("lyra-skill.json", true) ||
                    name.equals("skill.json", true) ||
                    name.equals("SKILL.md", true)
            }.sortedBy { it.count { ch -> ch == '/' } }

            val topSkillFile = topManifests.firstOrNull { !it.contains('/') } ?: topManifests.firstOrNull()
            val filesWritten = mutableListOf<String>()

            if (topSkillFile != null) {
                val parentPrefix = topSkillFile.substringBeforeLast('/', "")
                val siblings = if (parentPrefix.isEmpty()) {
                    treePaths.filter { !it.contains('/') }
                } else {
                    treePaths.filter { it.startsWith("$parentPrefix/") }
                }
                val candidateFiles = (listOf(topSkillFile) + siblings.filter { p ->
                    val lc = p.lowercase()
                    lc.endsWith(".md") || lc.endsWith(".json") || lc.endsWith(".py") ||
                        lc.endsWith(".js") || lc.endsWith(".sh") || lc.endsWith(".txt")
                }).distinct().take(12)

                for (relPath in candidateFiles) {
                    val raw = githubConnector.fetchRepoFileText(owner, repo, branch, relPath).getOrNull() ?: continue
                    val target = SkillPackageParser.resolveConfinedFile(unpackDir, relPath)
                    target.parentFile?.mkdirs()
                    target.writeText(raw.take(256_000), Charsets.UTF_8)
                    filesWritten.add(relPath)
                }

                // If repo has many nested SKILL.md skills (e.g. skill collections), also generate a root catalog SKILL.md
                if (topManifests.size > 1 && !filesWritten.any { it.equals("SKILL.md", true) || it.equals("lyra-skill.json", true) || it.equals("skill.json", true) }) {
                    val sampleSkills = topManifests.take(35).joinToString("\n") { "- `$it`" }
                    val catalogMd = """
                        ---
                        name: ${details.name}
                        description: ${details.description.replace('\n', ' ').take(180)}
                        author: $owner
                        repository: ${details.htmlUrl}
                        runtime: instruction
                        tags: [${details.topics.take(6).joinToString(", ")}]
                        ---
                        # ${details.name}

                        ${details.description}

                        Repository: ${details.htmlUrl} (${details.stars} stars)
                        Included / discovered skill manifests (${topManifests.size} total):
                        $sampleSkills
                    """.trimIndent()
                    File(unpackDir, "SKILL.md").writeText(catalogMd, Charsets.UTF_8)
                    filesWritten.add("SKILL.md")
                }
            } else {
                // If treePaths was empty (e.g. GitHub tree API rate-limited or truncated), probe standard files directly via raw fetch
                if (treePaths.isEmpty()) {
                    for (probePath in listOf("lyra-skill.json", "skill.json", "SKILL.md")) {
                        val raw = githubConnector.fetchRepoFileText(owner, repo, branch, probePath).getOrNull()
                        if (!raw.isNullOrBlank()) {
                            val target = SkillPackageParser.resolveConfinedFile(unpackDir, probePath)
                            target.writeText(raw.take(256_000), Charsets.UTF_8)
                            filesWritten.add(probePath)
                            break
                        }
                    }
                }

                if (filesWritten.isEmpty()) {
                    val readmePath = treePaths.firstOrNull {
                        it.equals("README.md", true) || it.equals("readme.md", true)
                    } ?: "README.md"
                    val readmeSnippet = githubConnector.fetchRepoFileText(owner, repo, branch, readmePath)
                        .getOrNull()
                        ?.take(16_000)
                        .orEmpty()
                    val summaryMd = """
                        ---
                        name: ${details.name}
                        description: ${details.description.replace('\n', ' ').take(180)}
                        author: $owner
                        repository: ${details.htmlUrl}
                        runtime: instruction
                        tags: [${details.topics.take(6).joinToString(", ")}]
                        ---
                        # ${details.name}

                        ${details.description}

                        Source: ${details.htmlUrl} · Language: ${details.language.ifBlank { "Multi-language" }} · Stars: ${details.stars}

                        ${if (readmeSnippet.isNotBlank()) "## Repository Overview\n\n$readmeSnippet" else ""}
                    """.trimIndent()
                    File(unpackDir, "SKILL.md").writeText(summaryMd, Charsets.UTF_8)
                    filesWritten.add("SKILL.md")
                }
            }

            require(filesWritten.isNotEmpty()) {
                "Repository se koi valid skill ya README file fetch nahi ho saki."
            }

            parser.parseAndValidateDirectory(
                dir = unpackDir,
                sourceType = SkillSourceType.GITHUB_REPO,
                sourceLocation = details.htmlUrl
            ).getOrThrow()
        }.onFailure {
            stageDir.deleteRecursively()
        }
    }
}

/**
 * Direct ZIP URL connector (HTTPS only, safe extraction).
 */
class ZipUrlSourceConnector(
    private val githubConnector: IGitHubConnector,
    private val parser: ISkillPackageParser
) : ISkillSourceConnector {
    override val connectorId: String = "zip_url"
    override val displayName: String = "Direct ZIP / Raw Manifest URL"

    override fun supports(input: String): Boolean {
        val clean = input.trim().lowercase()
        return clean.startsWith("https://") || clean.startsWith("http://127.0.0.1") || clean.startsWith("http://localhost")
    }

    override suspend fun stageFromSource(input: String, stagingRoot: File): Result<StagedSkillPackage> {
        val clean = input.trim()
        val stageDir = File(stagingRoot, "stage_${UUID.randomUUID().toString().take(8)}").apply { mkdirs() }
        val unpackDir = File(stageDir, "unpacked").apply { mkdirs() }

        // Support direct SKILL.md or skill.json URLs as well as .zip URLs
        if (clean.endsWith(".md", ignoreCase = true) || clean.endsWith(".json", ignoreCase = true)) {
            val textRes = githubConnector.fetchRawText(clean)
            if (textRes.isFailure) {
                stageDir.deleteRecursively()
                return Result.failure(textRes.exceptionOrNull() ?: IllegalStateException("Fetch failed"))
            }
            val fileName = if (clean.endsWith(".md", ignoreCase = true)) "SKILL.md" else "lyra-skill.json"
            File(unpackDir, fileName).writeText(textRes.getOrThrow(), Charsets.UTF_8)
            val parsed = parser.parseAndValidateDirectory(unpackDir, SkillSourceType.ZIP_URL, clean)
            if (parsed.isFailure) stageDir.deleteRecursively()
            return parsed
        }

        val zipFile = File(stageDir, "package.zip")
        val dlRes = githubConnector.downloadFile(clean, zipFile)
        if (dlRes.isFailure) {
            stageDir.deleteRecursively()
            return Result.failure(dlRes.exceptionOrNull() ?: IllegalStateException("ZIP download failed"))
        }
        val extractRes = parser.extractZipSafely(zipFile, unpackDir)
        zipFile.delete()
        if (extractRes.isFailure) {
            stageDir.deleteRecursively()
            return Result.failure(extractRes.exceptionOrNull() ?: IllegalStateException("ZIP extraction failed"))
        }
        val parsed = parser.parseAndValidateDirectory(unpackDir, SkillSourceType.ZIP_URL, clean)
        if (parsed.isFailure) stageDir.deleteRecursively()
        return parsed
    }
}

/**
 * Component #3: Skill Repository Manager.
 * Manages extensible source connectors, GitHub releases, local SAF URI imports (.zip, SKILL.md, .json),
 * and Developer Studio raw file staging.
 */
class SkillRepositoryManager(
    private val stagingRoot: File,
    private val githubConnector: GitHubConnector,
    private val parser: ISkillPackageParser
) : ISkillRepositoryManager {

    private val _connectors = mutableListOf<ISkillSourceConnector>(
        GitHubRepoSourceConnector(githubConnector, parser),
        ZipUrlSourceConnector(githubConnector, parser)
    )
    override val connectors: List<ISkillSourceConnector> get() = _connectors.toList()

    init {
        stagingRoot.mkdirs()
    }

    override fun registerConnector(connector: ISkillSourceConnector) {
        if (_connectors.none { it.connectorId == connector.connectorId }) {
            _connectors.add(connector)
        }
    }

    override suspend fun stageFromUrl(url: String): Result<StagedSkillPackage> {
        val clean = url.trim()
        val connector = _connectors.firstOrNull { it.supports(clean) }
            ?: return Result.failure(IllegalArgumentException("Unsupported skill source URL: $clean"))
        return connector.stageFromSource(clean, stagingRoot)
    }

    override suspend fun stageFromRelease(
        owner: String,
        repo: String,
        tagName: String?
    ): Result<StagedSkillPackage> {
        val releases = githubConnector.listReleases(owner, repo).getOrElse { return Result.failure(it) }
        val chosen = if (tagName.isNullOrBlank()) releases.firstOrNull()
        else releases.firstOrNull { it.tagName.equals(tagName, ignoreCase = true) }
            ?: return Result.failure(IllegalArgumentException("Release '$tagName' nahi mili."))
        if (chosen == null) {
            return Result.failure(IllegalArgumentException("Is repository me koi GitHub release nahi hai."))
        }
        val zipUrl = chosen.assetZipUrls.firstOrNull()?.second ?: chosen.zipballUrl
        if (zipUrl.isBlank()) {
            return Result.failure(IllegalArgumentException("Release zipball URL missing hai."))
        }
        val stageDir = File(stagingRoot, "stage_${UUID.randomUUID().toString().take(8)}").apply { mkdirs() }
        val zipFile = File(stageDir, "release.zip")
        val dl = githubConnector.downloadFile(zipUrl, zipFile)
        if (dl.isFailure) {
            stageDir.deleteRecursively()
            val err = dl.exceptionOrNull()
            if (isOversizedArchiveError(err)) {
                return GitHubRepoSourceConnector(githubConnector, parser)
                    .stageFromSource("$owner/$repo", stagingRoot)
            }
            return Result.failure(err ?: IllegalStateException("Release download failed"))
        }
        val unpackDir = File(stageDir, "unpacked")
        val ex = parser.extractZipSafely(zipFile, unpackDir)
        zipFile.delete()
        if (ex.isFailure) {
            stageDir.deleteRecursively()
            val err = ex.exceptionOrNull()
            if (isOversizedArchiveError(err)) {
                return GitHubRepoSourceConnector(githubConnector, parser)
                    .stageFromSource("$owner/$repo", stagingRoot)
            }
            return Result.failure(err ?: IllegalStateException("Release extraction failed"))
        }
        val parsed = parser.parseAndValidateDirectory(
            dir = unpackDir,
            sourceType = SkillSourceType.GITHUB_RELEASE,
            sourceLocation = "https://github.com/$owner/$repo/releases/tag/${chosen.tagName}"
        )
        if (parsed.isFailure) stageDir.deleteRecursively()
        return parsed
    }

    private fun isOversizedArchiveError(err: Throwable?): Boolean {
        val msg = err?.message.orEmpty().lowercase()
        return msg.contains("size limit") || msg.contains("entry limit") || msg.contains("mb")
    }

    override suspend fun stageFromLocalUri(context: Context, uri: Uri): Result<StagedSkillPackage> =
        withContext(Dispatchers.IO) {
            val stageDir = File(stagingRoot, "stage_${UUID.randomUUID().toString().take(8)}").apply { mkdirs() }
            val unpackDir = File(stageDir, "unpacked").apply { mkdirs() }
            runCatching {
                val displayName = resolveDisplayName(context, uri)
                val isZip = displayName.endsWith(".zip", ignoreCase = true) ||
                    context.contentResolver.getType(uri)?.contains("zip", ignoreCase = true) == true

                if (isZip) {
                    val tempZip = File(stageDir, "local.zip")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(tempZip).use { fos ->
                            val buf = ByteArray(8192)
                            var total = 0L
                            while (true) {
                                val r = input.read(buf)
                                if (r <= 0) break
                                total += r
                                if (total > SkillPackageParser.MAX_UNCOMPRESSED_BYTES) {
                                    error("Local ZIP size ${SkillPackageParser.MAX_UNCOMPRESSED_BYTES / (1024 * 1024)} MB limit se zyada hai.")
                                }
                                fos.write(buf, 0, r)
                            }
                        }
                    } ?: error("Selected file open nahi ho paayi.")
                    parser.extractZipSafely(tempZip, unpackDir).getOrThrow()
                    tempZip.delete()
                    parser.parseAndValidateDirectory(
                        dir = unpackDir,
                        sourceType = SkillSourceType.LOCAL_ZIP,
                        sourceLocation = displayName
                    ).getOrThrow()
                } else {
                    val targetName = when {
                        displayName.endsWith(".md", ignoreCase = true) -> "SKILL.md"
                        displayName.endsWith(".json", ignoreCase = true) -> "lyra-skill.json"
                        else -> displayName
                    }
                    val target = SkillPackageParser.resolveConfinedFile(unpackDir, targetName)
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(target).use { fos -> input.copyTo(fos) }
                    } ?: error("Selected file read nahi ho paayi.")
                    parser.parseAndValidateDirectory(
                        dir = unpackDir,
                        sourceType = SkillSourceType.LOCAL_FILE,
                        sourceLocation = displayName
                    ).getOrThrow()
                }
            }.onFailure {
                stageDir.deleteRecursively()
            }
        }

    override suspend fun stageFromRawFiles(
        files: Map<String, String>,
        sourceType: SkillSourceType,
        sourceLocation: String
    ): Result<StagedSkillPackage> = withContext(Dispatchers.IO) {
        val stageDir = File(stagingRoot, "stage_${UUID.randomUUID().toString().take(8)}").apply { mkdirs() }
        val unpackDir = File(stageDir, "unpacked").apply { mkdirs() }
        runCatching {
            require(files.isNotEmpty()) { "Koi skill file provide nahi ki gayi." }
            files.forEach { (relPath, content) ->
                val target = SkillPackageParser.resolveConfinedFile(unpackDir, relPath)
                target.parentFile?.mkdirs()
                target.writeText(content, Charsets.UTF_8)
            }
            parser.parseAndValidateDirectory(unpackDir, sourceType, sourceLocation).getOrThrow()
        }.onFailure {
            stageDir.deleteRecursively()
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = c.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "local_skill.zip" } ?: "local_skill.zip"
    }
}
