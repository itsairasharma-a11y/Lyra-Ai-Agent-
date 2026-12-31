package com.lyra.ai.core.skills.network

import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.core.skills.model.GitHubConnectionAccount
import com.lyra.ai.core.skills.model.GitHubRateLimitStatus
import com.lyra.ai.core.skills.model.GitHubReleaseInfo
import com.lyra.ai.core.skills.model.GitHubRepoSummary
import com.lyra.ai.core.skills.model.IGitHubConnector
import com.lyra.ai.core.skills.security.SkillSecurityScanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Component #1: Real GitHub API Connector.
 * - Supports repository search with pagination & sorting, repository metadata, tree paths,
 *   releases, raw file fetch, and streaming zipball downloads.
 * - Handles X-RateLimit headers cleanly.
 * - Uses exponential backoff for transient 5xx / IO errors (non-blocking).
 * - Encrypts GitHub Personal Access Tokens in AndroidKeyStore via ApiKeyStore and never logs tokens.
 */
class GitHubConnector(
    private val apiKeyStore: ApiKeyStore,
    private val apiBaseUrl: String = DEFAULT_GITHUB_API,
    private val httpClient: OkHttpClient = defaultOkHttpClient(),
    private val tokenProvider: suspend () -> String? = { apiKeyStore.getSkillGithubToken() },
    private val tokenSaver: suspend (String) -> Result<String> = { apiKeyStore.saveSkillGithubToken(it) }
) : IGitHubConnector {

    private val _accountState = MutableStateFlow(
        GitHubConnectionAccount(
            connected = apiKeyStore.hasSkillGithubToken(),
            maskedToken = apiKeyStore.getMaskedSkillGithubToken().orEmpty()
        )
    )
    override val accountState: StateFlow<GitHubConnectionAccount> = _accountState.asStateFlow()

    override suspend fun connectWithToken(
        token: String,
        includePrivate: Boolean
    ): Result<GitHubConnectionAccount> = withContext(Dispatchers.IO) {
        val clean = token.trim()
        if (clean.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("GitHub token empty hai."))
        }
        val userReq = Request.Builder()
            .url("${apiBaseUrl.trimEnd('/')}/user")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", USER_AGENT)
            .header("Authorization", "Bearer $clean")
            .get()
            .build()

        executeWithRetry(userReq).mapCatching { (code, body, headers) ->
            if (code == 401 || code == 403) {
                error("GitHub token invalid ya expired hai (HTTP $code).")
            }
            if (code !in 200..299) {
                error("GitHub connection failed (HTTP $code): ${parseApiError(body)}")
            }
            val masked = tokenSaver(clean).getOrThrow()
            val obj = JSONObject(body)
            val rate = parseRateLimit(headers)
            val account = GitHubConnectionAccount(
                connected = true,
                username = obj.optString("login", "GitHub User"),
                avatarUrl = obj.optString("avatar_url", ""),
                maskedToken = masked,
                includePrivateRepos = includePrivate,
                rateLimit = rate
            )
            _accountState.value = account
            account
        }
    }

    override suspend fun disconnect() {
        tokenSaver("")
        _accountState.value = GitHubConnectionAccount()
    }

    override suspend fun refreshRateLimit(): Result<GitHubRateLimitStatus> = withContext(Dispatchers.IO) {
        val req = buildAuthedRequest("${apiBaseUrl.trimEnd('/')}/rate_limit")
        executeWithRetry(req).mapCatching { (code, body, headers) ->
            if (code !in 200..299) error("Rate limit check failed (HTTP $code)")
            val root = JSONObject(body)
            val core = root.optJSONObject("resources")?.optJSONObject("core")
            val status = if (core != null) {
                GitHubRateLimitStatus(
                    limit = core.optInt("limit", 60),
                    remaining = core.optInt("remaining", 60),
                    resetEpochSec = core.optLong("reset", 0L)
                )
            } else {
                parseRateLimit(headers)
            }
            _accountState.update { it.copy(rateLimit = status) }
            status
        }
    }

    override suspend fun searchRepositories(
        query: String,
        sort: String,
        page: Int,
        perPage: Int
    ): Result<List<GitHubRepoSummary>> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim().ifBlank { "topic:ai-skill OR SKILL.md" }
        val encodedQ = URLEncoder.encode(cleanQuery, "UTF-8")
        val safeSort = if (sort in setOf("stars", "updated", "forks")) sort else "stars"
        val safePage = page.coerceIn(1, 50)
        val safePerPage = perPage.coerceIn(1, 30)

        val url = "${apiBaseUrl.trimEnd('/')}/search/repositories?q=$encodedQ&sort=$safeSort&order=desc&page=$safePage&per_page=$safePerPage"
        val req = buildAuthedRequest(url)

        executeWithRetry(req).mapCatching { (code, body, _) ->
            checkHttpError(code, body)
            val root = JSONObject(body)
            val items = root.optJSONArray("items") ?: JSONArray()
            buildList {
                for (i in 0 until items.length()) {
                    add(parseRepoJson(items.getJSONObject(i)))
                }
            }
        }
    }

    override suspend fun getRepositoryDetails(
        owner: String,
        repo: String
    ): Result<GitHubRepoSummary> = withContext(Dispatchers.IO) {
        val cleanOwner = owner.trim()
        val cleanRepo = repo.trim().removeSuffix(".git")
        require(cleanOwner.isNotBlank() && cleanRepo.isNotBlank()) { "Repository owner/name invalid hai." }
        val url = "${apiBaseUrl.trimEnd('/')}/repos/$cleanOwner/$cleanRepo"
        val req = buildAuthedRequest(url)
        executeWithRetry(req).mapCatching { (code, body, _) ->
            checkHttpError(code, body)
            parseRepoJson(JSONObject(body))
        }
    }

    override suspend fun listReleases(
        owner: String,
        repo: String
    ): Result<List<GitHubReleaseInfo>> = withContext(Dispatchers.IO) {
        val url = "${apiBaseUrl.trimEnd('/')}/repos/${owner.trim()}/${repo.trim().removeSuffix(".git")}/releases?per_page=10"
        val req = buildAuthedRequest(url)
        executeWithRetry(req).mapCatching { (code, body, _) ->
            checkHttpError(code, body)
            val arr = JSONArray(body)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val assetsArr = obj.optJSONArray("assets") ?: JSONArray()
                    val assetZips = buildList {
                        for (j in 0 until assetsArr.length()) {
                            val asset = assetsArr.getJSONObject(j)
                            val name = asset.optString("name", "")
                            val dl = asset.optString("browser_download_url", "")
                            if (name.endsWith(".zip", ignoreCase = true) && dl.startsWith("https://")) {
                                add(name to dl)
                            }
                        }
                    }
                    add(
                        GitHubReleaseInfo(
                            tagName = obj.optString("tag_name", ""),
                            name = obj.optString("name", "").ifBlank { obj.optString("tag_name", "Release") },
                            body = obj.optString("body", "").take(1200),
                            publishedAt = obj.optString("published_at", ""),
                            zipballUrl = obj.optString("zipball_url", ""),
                            assetZipUrls = assetZips
                        )
                    )
                }
            }
        }
    }

    override suspend fun fetchRepoTreePaths(
        owner: String,
        repo: String,
        ref: String
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val branch = ref.ifBlank { "HEAD" }
        val url = "${apiBaseUrl.trimEnd('/')}/repos/${owner.trim()}/${repo.trim().removeSuffix(".git")}/git/trees/$branch?recursive=1"
        val req = buildAuthedRequest(url)
        executeWithRetry(req).mapCatching { (code, body, _) ->
            checkHttpError(code, body)
            val obj = JSONObject(body)
            val tree = obj.optJSONArray("tree") ?: JSONArray()
            buildList {
                for (i in 0 until tree.length()) {
                    val item = tree.getJSONObject(i)
                    if (item.optString("type") == "blob") {
                        add(item.optString("path", ""))
                    }
                }
            }
        }
    }

    override suspend fun fetchRawText(url: String): Result<String> = withContext(Dispatchers.IO) {
        validateDownloadUrl(url)
        val req = buildAuthedRequest(url)
        executeWithRetry(req).mapCatching { (code, body, _) ->
            checkHttpError(code, body)
            body
        }
    }

    override suspend fun fetchRepoFileText(
        owner: String,
        repo: String,
        ref: String,
        path: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanOwner = owner.trim()
        val cleanRepo = repo.trim().removeSuffix(".git")
        val cleanBranch = ref.ifBlank { "HEAD" }
        val cleanPath = path.trimStart('/')
        val hasToken = !tokenProvider().isNullOrBlank()
        val isDefaultHost = apiBaseUrl.trimEnd('/') == DEFAULT_GITHUB_API
        val encodedSegments = cleanPath.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

        val (url, acceptHeader) = if (!hasToken && isDefaultHost) {
            "https://raw.githubusercontent.com/$cleanOwner/$cleanRepo/$cleanBranch/$encodedSegments" to "text/plain"
        } else {
            val encodedRef = URLEncoder.encode(cleanBranch, "UTF-8")
            "${apiBaseUrl.trimEnd('/')}/repos/$cleanOwner/$cleanRepo/contents/$encodedSegments?ref=$encodedRef" to "application/vnd.github.raw+json"
        }
        validateDownloadUrl(url)
        val req = buildAuthedRequest(url, accept = acceptHeader)
        executeWithRetry(req).mapCatching { (code, body, _) ->
            checkHttpError(code, body)
            body
        }
    }

    override suspend fun downloadFile(
        url: String,
        targetFile: File,
        maxBytes: Long
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            validateDownloadUrl(url)
            targetFile.parentFile?.mkdirs()
            val partFile = File(targetFile.parentFile, "${targetFile.name}.part")
            val req = buildAuthedRequest(url, accept = "application/octet-stream, application/vnd.github+json")
            var lastError: Throwable? = null

            for (attempt in 0 until MAX_RETRIES) {
                try {
                    httpClient.newCall(req).execute().use { resp ->
                        updateRateLimitFromResponse(resp)
                        if (resp.code in listOf(429, 500, 502, 503, 504) && attempt < MAX_RETRIES - 1) {
                            lastError = IOException("HTTP ${resp.code}")
                            return@use
                        }
                        if (!resp.isSuccessful) {
                            val errBody = resp.body?.string().orEmpty()
                            error("Download fail (HTTP ${resp.code}): ${parseApiError(errBody)}")
                        }
                        val body = resp.body ?: error("Empty download body")
                        val declaredLen = body.contentLength()
                        if (declaredLen > maxBytes) {
                            error("Package size limit (${maxBytes / (1024 * 1024)} MB) se bada hai.")
                        }
                        var total = 0L
                        body.byteStream().use { input ->
                            FileOutputStream(partFile).use { fos ->
                                val buf = ByteArray(8192)
                                while (true) {
                                    val read = input.read(buf)
                                    if (read <= 0) break
                                    total += read
                                    if (total > maxBytes) {
                                        error("Download size limit exceed ho gayi.")
                                    }
                                    fos.write(buf, 0, read)
                                }
                            }
                        }
                        if (targetFile.exists()) targetFile.delete()
                        if (!partFile.renameTo(targetFile)) {
                            partFile.copyTo(targetFile, overwrite = true)
                            partFile.delete()
                        }
                        return@runCatching targetFile
                    }
                } catch (ce: CancellationException) {
                    partFile.delete()
                    throw ce
                } catch (e: IOException) {
                    lastError = e
                    if (attempt == MAX_RETRIES - 1) throw e
                }
                delay(BACKOFF_BASE_MS * (1L shl attempt))
            }
            throw (lastError ?: IOException("Download failed"))
        }
    }

    private fun validateDownloadUrl(rawUrl: String) {
        val trimmed = rawUrl.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: error("Invalid URL: $trimmed")
        val scheme = uri.scheme?.lowercase().orEmpty()
        // Allow http ONLY for explicit localhost/127.0.0.1 in unit test MockWebServer when apiBaseUrl uses http://127.0.0.1 or localhost;
        // for arbitrary external URLs, enforce HTTPS and block local/private SSRF targets.
        val isTestLoopbackAllowed = !apiBaseUrl.startsWith("https://", ignoreCase = true) &&
            (uri.host == "127.0.0.1" || uri.host == "localhost")
        if (!isTestLoopbackAllowed) {
            require(scheme == "https") { "Sirf secure HTTPS URLs hi allowed hain ($trimmed)." }
            require(!SkillSecurityScanner.isLocalOrPrivateUrl(trimmed)) {
                "Local ya private network URL security policy ke tahat blocked hai."
            }
        }
    }

    private suspend fun buildAuthedRequest(
        url: String,
        accept: String = "application/vnd.github+json"
    ): Request {
        val token = tokenProvider().orEmpty()
        return Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", USER_AGENT)
            .apply {
                if (token.isNotBlank()) {
                    header("Authorization", "Bearer $token")
                }
            }
            .get()
            .build()
    }

    private suspend fun executeWithRetry(request: Request): Result<Triple<Int, String, Map<String, String>>> =
        runCatching {
            var lastErr: Throwable? = null
            for (attempt in 0 until MAX_RETRIES) {
                try {
                    httpClient.newCall(request).execute().use { resp ->
                        updateRateLimitFromResponse(resp)
                        val body = resp.body?.string().orEmpty()
                        val hdrs = resp.headers.names().associateWith { resp.header(it).orEmpty() }
                        val retryable = resp.code in listOf(429, 500, 502, 503, 504)
                        if (!retryable || attempt == MAX_RETRIES - 1) {
                            return@runCatching Triple(resp.code, body, hdrs)
                        }
                        lastErr = IOException("HTTP ${resp.code}")
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: IOException) {
                    lastErr = e
                    if (attempt == MAX_RETRIES - 1) throw e
                }
                delay(BACKOFF_BASE_MS * (1L shl attempt))
            }
            throw (lastErr ?: IOException("Network call failed"))
        }

    private fun updateRateLimitFromResponse(resp: Response) {
        val limit = resp.header("X-RateLimit-Limit")?.toIntOrNull()
        val remaining = resp.header("X-RateLimit-Remaining")?.toIntOrNull()
        val reset = resp.header("X-RateLimit-Reset")?.toLongOrNull()
        if (limit != null && remaining != null) {
            _accountState.update {
                it.copy(
                    rateLimit = GitHubRateLimitStatus(
                        limit = limit,
                        remaining = remaining,
                        resetEpochSec = reset ?: it.rateLimit.resetEpochSec
                    )
                )
            }
        }
    }

    private fun parseRateLimit(headers: Map<String, String>): GitHubRateLimitStatus {
        val limit = headers.entries.firstOrNull { it.key.equals("X-RateLimit-Limit", true) }?.value?.toIntOrNull() ?: 60
        val remaining = headers.entries.firstOrNull { it.key.equals("X-RateLimit-Remaining", true) }?.value?.toIntOrNull() ?: 60
        val reset = headers.entries.firstOrNull { it.key.equals("X-RateLimit-Reset", true) }?.value?.toLongOrNull() ?: 0L
        return GitHubRateLimitStatus(limit, remaining, reset)
    }

    private fun checkHttpError(code: Int, body: String) {
        if (code == 403 && body.contains("rate limit", ignoreCase = true)) {
            error("GitHub API rate limit exceed ho gayi. GitHub token connect karein ya kuch der baad try karein.")
        }
        if (code == 404) {
            error("Repository ya resource nahi mila (HTTP 404).")
        }
        if (code !in 200..299) {
            error("GitHub API error (HTTP $code): ${parseApiError(body)}")
        }
    }

    private fun parseApiError(body: String): String = runCatching {
        JSONObject(body).optString("message", "").ifBlank { body.take(160) }
    }.getOrDefault(body.take(160))

    private fun parseRepoJson(obj: JSONObject): GitHubRepoSummary {
        val ownerObj = obj.optJSONObject("owner")
        val owner = ownerObj?.optString("login", "").orEmpty()
        val topicsArr = obj.optJSONArray("topics") ?: JSONArray()
        val topics = buildList {
            for (i in 0 until topicsArr.length()) {
                val t = topicsArr.optString(i, "")
                if (t.isNotBlank()) add(t)
            }
        }
        val desc = obj.optString("description", "").ifBlank { "No description provided" }
        val lang = obj.optString("language", "")
        val kind = when {
            topics.any { it.contains("skill", true) } || desc.contains("SKILL.md", true) -> "AI Skill"
            lang.equals("Python", true) -> "Python Skill"
            lang.equals("JavaScript", true) || lang.equals("TypeScript", true) -> "JS Skill"
            lang.equals("Shell", true) -> "Shell Skill"
            else -> lang.ifBlank { "Repo" }
        }
        val defaultBranch = obj.optString("default_branch", "main").ifBlank { "main" }
        val fullName = obj.optString("full_name", "$owner/${obj.optString("name", "")}")
        return GitHubRepoSummary(
            fullName = fullName,
            name = obj.optString("name", ""),
            owner = owner,
            description = desc,
            htmlUrl = obj.optString("html_url", "https://github.com/$fullName"),
            defaultBranch = defaultBranch,
            stars = obj.optInt("stargazers_count", 0),
            updatedAt = obj.optString("updated_at", ""),
            language = lang,
            isPrivate = obj.optBoolean("private", false),
            topics = topics,
            detectedSkillKind = kind,
            releaseZipUrl = "${apiBaseUrl.trimEnd('/')}/repos/$fullName/zipball/$defaultBranch"
        )
    }

    fun zipballUrlFor(owner: String, repo: String, ref: String): String =
        "${apiBaseUrl.trimEnd('/')}/repos/${owner.trim()}/${repo.trim().removeSuffix(".git")}/zipball/${ref.ifBlank { "HEAD" }}"

    companion object {
        const val DEFAULT_GITHUB_API = "https://api.github.com"
        private const val USER_AGENT = "LYRA-AI-SkillEngine/1.0"
        private const val MAX_RETRIES = 3
        private const val BACKOFF_BASE_MS = 600L

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        /**
         * Parses `https://github.com/owner/repo`, `owner/repo`, or `https://api.github.com/repos/owner/repo`.
         */
        fun parseOwnerRepo(input: String): Pair<String, String>? {
            val clean = input.trim().trimEnd('/').removeSuffix(".git")
            val slugRegex = Regex("""^([A-Za-z0-9._-]+)/([A-Za-z0-9._-]+)$""")
            slugRegex.matchEntire(clean)?.let { m ->
                return m.groupValues[1] to m.groupValues[2]
            }
            val ghRegex = Regex("""(?:https?://)?(?:www\.)?github\.com/([A-Za-z0-9._-]+)/([A-Za-z0-9._-]+)(?:/.*)?$""")
            ghRegex.matchEntire(clean)?.let { m ->
                return m.groupValues[1] to m.groupValues[2]
            }
            val apiRegex = Regex("""(?:https?://)?api\.github\.com/repos/([A-Za-z0-9._-]+)/([A-Za-z0-9._-]+)(?:/.*)?$""")
            apiRegex.matchEntire(clean)?.let { m ->
                return m.groupValues[1] to m.groupValues[2]
            }
            return null
        }
    }
}
