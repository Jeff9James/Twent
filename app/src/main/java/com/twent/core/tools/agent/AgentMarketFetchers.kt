package com.twent.core.tools.agent

import android.content.Context
import com.twent.data.preferences.GitHubUser
import com.twent.data.api.GitHubIssue
import com.twent.data.api.GitHubLabel
import com.twent.data.mcp.MCPLocalServer
import com.twent.data.mcp.MCPRepository
import com.twent.data.mcp.plugins.MCPStarter
import com.twent.ui.features.packages.utils.MCPPluginParser
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

object AgentMarketFetchers {

    suspend fun fetchMcpIssues(context: Context, query: String?): List<GitHubIssue> {
        return withContext(Dispatchers.IO) {
            val issues = mutableListOf<GitHubIssue>()
            try {
                val params = mutableListOf("limit=30")
                if (!query.isNullOrBlank()) {
                    params.add("search=${URLEncoder.encode(query, "UTF-8")}")
                }
                val url = URL("https://registry.modelcontextprotocol.io/v0.1/servers?${params.joinToString("&")}")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("User-Agent", "TwentAI/1.0")
                conn.connectTimeout = 15000
                conn.readTimeout = 15000

                if (conn.responseCode == 200) {
                    val body = conn.inputStream.bufferedReader().use(BufferedReader::readText)
                    val json = Json { ignoreUnknownKeys = true }
                    val response = json.decodeFromString<McpRegistryResponse>(body)

                    val latestServers = response.servers
                        .filter { it.officialMeta?.isLatest != false }
                        .distinctBy { it.server.name }

                    latestServers.mapIndexed { index, entry ->
                        val server = entry.server
                        val meta = entry.officialMeta
                        val displayName = server.title.ifBlank { server.name }
                        val installConfig = buildMcpInstallConfig(server)
                        val bodyText = buildString {
                            append("<!-- operit-mcp-json: ")
                            append("{\"description\":\"${server.description.replace("\"", "\\\"")}\",")
                            append("\"repositoryUrl\":\"${server.repository?.url?.replace("\"", "\\\"") ?: ""}\",")
                            append("\"installConfig\":\"${(installConfig ?: "").replace("\"", "\\\"")}\",")
                            append("\"category\":\"mcp\",\"tags\":\"${server.name.replace("\"", "\\\"")}\",")
                            append("\"version\":\"${server.version.replace("\"", "\\\"")}\"")
                            append("} -->")
                            append("\n\n${server.description}")
                        }
                        GitHubIssue(
                            id = (server.name + server.version).hashCode().toLong() + index,
                            number = (server.name + server.version).hashCode() + index,
                            title = displayName,
                            body = bodyText,
                            html_url = "https://registry.modelcontextprotocol.io/v0.1/servers/${URLEncoder.encode(server.name, "UTF-8")}",
                            state = if (meta?.status == "active") "open" else "closed",
                            labels = listOf(
                                GitHubLabel(
                                    id = 0,
                                    name = server.version.ifBlank { "latest" },
                                    color = "0e8a16",
                                    description = "Version"
                                )
                            ),
                            user = GitHubUser(
                                id = 0,
                                login = extractOwner(server.name),
                                name = extractOwner(server.name),
                                avatarUrl = "https://github.com/${extractOwner(server.name)}.png"
                            ),
                            created_at = meta?.publishedAt ?: "",
                            updated_at = meta?.updatedAt ?: "",
                            reactions = null
                        )
                    }
                } else {
                    AppLogger.w("AgentMarketFetchers", "MCP registry HTTP ${conn.responseCode}")
                }
            } catch (e: Exception) {
                AppLogger.e("AgentMarketFetchers", "fetchMcpIssues failed", e)
            }
            issues
        }
    }

    suspend fun fetchSkillIssues(context: Context, query: String?): List<GitHubIssue> {
        return withContext(Dispatchers.IO) {
            val results = mutableListOf<GitHubIssue>()
            val seen = mutableSetOf<String>()
            try {
                // 1. ClawHub search/list
                try {
                    val clawhubResults = if (query.isNullOrBlank()) {
                        fetchFromClawHubList(null)
                    } else {
                        fetchFromClawHubSearch(query)
                    }
                    for (issue in clawhubResults) {
                        if (issue.title !in seen) {
                            seen.add(issue.title)
                            results.add(issue)
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.w("AgentMarketFetchers", "ClawHub fetch failed", e)
                }

                // 2. GitHub searches
                val searches = mutableListOf<String>()
                if (query.isNullOrBlank()) {
                    searches.add("SKILL.md claude in:readme")
                    searches.add("claude-skill in:name")
                    searches.add("agent-skill in:description")
                    searches.add("mcp-skill in:description")
                } else {
                    searches.add("$query skill agent in:description")
                    searches.add("$query SKILL.md")
                }

                for (searchQuery in searches) {
                    try {
                        val repos = fetchFromGitHubRepos(searchQuery, 15)
                        for (repo in repos) {
                            if (repo.full_name !in seen) {
                                seen.add(repo.full_name)
                                results.add(repoToIssue(repo, results.size))
                            }
                        }
                    } catch (e: Exception) {
                        AppLogger.w("AgentMarketFetchers", "GitHub search failed: $searchQuery", e)
                    }
                }

                // 3. Curated awesome lists
                try {
                    val curated = fetchCuratedSkillList()
                    for (repo in curated) {
                        if (repo !in seen) {
                            seen.add(repo)
                            results.add(curatedRepoToIssue(repo, results.size))
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.w("AgentMarketFetchers", "Curated skill list fetch failed", e)
                }
            } catch (e: Exception) {
                AppLogger.e("AgentMarketFetchers", "fetchSkillIssues failed", e)
            }
            results
        }
    }

    private fun fetchFromClawHubSearch(query: String): List<GitHubIssue> {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val url = URL("https://clawhub.ai/api/v1/search?q=$encodedQuery&limit=30")
        val body = httpGet(url)
        val json = Json { ignoreUnknownKeys = true }
        val response = json.decodeFromString<ClawHubSearchResponse>(body)
        return response.results.mapIndexed { index, result ->
            val repoUrl = "https://clawhub.ai/skills/${result.slug}"
            GitHubIssue(
                id = result.slug.hashCode().toLong() + index,
                number = result.slug.hashCode() + index,
                title = result.displayName.ifBlank { result.slug },
                body = "<!-- operit-skill-json: {\"description\":\"${result.summary.replace("\"", "\\\"")}\",\"repositoryUrl\":\"$repoUrl\"} -->\n\n${result.summary}",
                html_url = repoUrl,
                state = "open",
                labels = emptyList(),
                user = GitHubUser(id = 0, login = "clawhub", name = "ClawHub", avatarUrl = "https://clawhub.ai/favicon.ico"),
                created_at = "", updated_at = "", reactions = null
            )
        }
    }

    private fun fetchFromClawHubList(cursor: String?): List<GitHubIssue> {
        val params = mutableListOf("limit=30")
        if (cursor != null) {
            params.add("cursor=${URLEncoder.encode(cursor, "UTF-8")}")
        }
        val url = URL("https://clawhub.ai/api/v1/packages?${params.joinToString("&")}")
        val body = httpGet(url)
        val json = Json { ignoreUnknownKeys = true }
        val response = json.decodeFromString<ClawHubPackagesResponse>(body)
        return response.items.mapIndexed { index, pkg ->
            val repoUrl = "https://clawhub.ai/skills/${pkg.name}"
            GitHubIssue(
                id = pkg.name.hashCode().toLong() + index,
                number = pkg.name.hashCode() + index,
                title = pkg.displayName.ifBlank { pkg.name },
                body = "<!-- operit-skill-json: {\"description\":\"${pkg.summary.replace("\"", "\\\"")}\",\"repositoryUrl\":\"$repoUrl\"} -->\n\n${pkg.summary}",
                html_url = repoUrl,
                state = "open",
                labels = emptyList(),
                user = GitHubUser(id = 0, login = pkg.ownerHandle.ifBlank { "clawhub" }, name = pkg.ownerHandle.ifBlank { "ClawHub" }, avatarUrl = "https://clawhub.ai/favicon.ico"),
                created_at = "", updated_at = "", reactions = null
            )
        }
    }

    private suspend fun fetchFromGitHubRepos(query: String, perPage: Int): List<GitHubRepo> {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        val url = URL("https://api.github.com/search/repositories?q=$encodedQuery&sort=stars&order=desc&per_page=$perPage")
        val body = httpGet(url)
        val json = Json { ignoreUnknownKeys = true }
        return json.decodeFromString<GitHubSearchResponse>(body).items
    }

    private suspend fun fetchCuratedSkillList(): List<String> {
        val result = mutableSetOf<String>()
        val awesomeRepos = listOf(
            "travisvn/awesome-claude-skills" to "main",
            "BehiSecc/awesome-claude-skills" to "main",
            "affaan-m/everything-claude-code" to "main",
            "obra/superpowers" to "main",
            "anthropics/skills" to "main",
            "openclaw/skills" to "main"
        )
        for ((repo, branch) in awesomeRepos) {
            try {
                val url = URL("https://raw.githubusercontent.com/$repo/$branch/README.md")
                val body = httpGet(url)
                val regex = Regex("https://github\\.com/([\\w\\-]+/[\\w\\-]+)")
                for (match in regex.findAll(body)) {
                    val repoPath = match.groupValues[1]
                    if (repoPath.count { it == '/' } == 1 &&
                        !repoPath.endsWith(".png") &&
                        !repoPath.endsWith(".svg") &&
                        !repoPath.endsWith(".jpg") &&
                        !repoPath.contains("/awesome-")
                    ) {
                        result.add(repoPath)
                    }
                }
            } catch (_: Exception) { }
        }
        return result.toList()
    }

    private fun repoToIssue(repo: GitHubRepo, index: Int): GitHubIssue {
        val desc = (repo.description ?: "").replace("\"", "'").replace("\\", "")
        return GitHubIssue(
            id = repo.id + index,
            number = (repo.id % 100000).toInt() + index,
            title = repo.full_name,
            body = "<!-- operit-skill-json: {\"description\":\"$desc\",\"repositoryUrl\":\"${repo.html_url}\"} -->\n\n${repo.description ?: ""}",
            html_url = repo.html_url,
            state = "open",
            labels = listOfNotNull(
                if (repo.language?.isNotBlank() == true)
                    GitHubLabel(id = 0, name = repo.language, color = "0e8a16", description = "Language")
                else null
            ),
            user = GitHubUser(id = 0, login = repo.owner.login, name = repo.owner.login, avatarUrl = repo.owner.avatar_url),
            created_at = repo.created_at,
            updated_at = repo.updated_at,
            reactions = null
        )
    }

    private fun curatedRepoToIssue(repoPath: String, index: Int): GitHubIssue {
        val owner = repoPath.substringBefore("/").ifBlank { "unknown" }
        val repoUrl = "https://github.com/$repoPath"
        return GitHubIssue(
            id = repoPath.hashCode().toLong() + 500000 + index,
            number = repoPath.hashCode() + index,
            title = repoPath,
            body = "<!-- operit-skill-json: {\"description\":\"Curated skill repository\",\"repositoryUrl\":\"$repoUrl\"} -->\n\nCurated skill repository",
            html_url = repoUrl,
            state = "open",
            labels = emptyList(),
            user = GitHubUser(id = 0, login = owner, name = owner, avatarUrl = "https://github.com/$owner.png"),
            created_at = "", updated_at = "", reactions = null
        )
    }

    private fun httpGet(url: URL): String {
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("User-Agent", "TwentAI/1.0")
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        try {
            if (conn.responseCode == 200) {
                return conn.inputStream.bufferedReader().use(BufferedReader::readText)
            }
            throw Exception("HTTP ${conn.responseCode}")
        } finally {
            conn.disconnect()
        }
    }

    private fun buildMcpInstallConfig(server: McpServerJson): String? {
        val sn = server.name.replace("\"", "\\\"")
        if (!server.remotes.isNullOrEmpty()) {
            val remote = server.remotes.first()
            val parts = mutableListOf("\"url\":\"${remote.url.replace("\"", "\\\"")}\"")
            if (!remote.headers.isNullOrEmpty()) {
                val hdrs = remote.headers.joinToString(",") { h ->
                    "\"${h.name.replace("\"", "\\\"")}\":\"${h.value.replace("\"", "\\\"")}\""
                }
                parts.add("\"headers\":{$hdrs}")
            }
            return "{\"mcpServers\":{\"$sn\":{${parts.joinToString(",")}}}}"
        }

        if (!server.packages.isNullOrEmpty()) {
            val pkg = server.packages.first()
            val parts = mutableListOf<String>()
            when (pkg.registryType) {
                "npm" -> {
                    val id = "${pkg.identifier}${if (pkg.version.isNotBlank()) "@${pkg.version}" else ""}"
                    parts.add("\"command\":\"npx\"")
                    parts.add("\"args\":[\"-y\",\"${id.replace("\"", "\\\"")}\"]")
                }
                "pypi" -> {
                    val id = "${pkg.identifier}${if (pkg.version.isNotBlank()) "==${pkg.version}" else ""}"
                    parts.add("\"command\":\"uvx\"")
                    parts.add("\"args\":[\"${id.replace("\"", "\\\"")}\"]")
                }
                "docker" -> {
                    val id = "${pkg.identifier}${if (pkg.version.isNotBlank()) ":${pkg.version}" else ""}"
                    parts.add("\"command\":\"docker\"")
                    parts.add("\"args\":[\"run\",\"-i\",\"--rm\",\"${id.replace("\"", "\\\"")}\"]")
                }
                "nuget" -> {
                    parts.add("\"command\":\"dotnet\"")
                    parts.add("\"args\":[\"tool\",\"run\",\"${pkg.identifier.replace("\"", "\\\"")}\"]")
                }
                "crate" -> {
                    parts.add("\"command\":\"cargo\"")
                    parts.add("\"args\":[\"run\",\"--package\",\"${pkg.identifier.replace("\"", "\\\"")}\"]")
                }
                else -> {
                    AppLogger.w("AgentMarketFetchers", "Unsupported registry type: ${pkg.registryType} for server $sn")
                    return null
                }
            }
            if (!pkg.environmentVariables.isNullOrEmpty()) {
                val env = pkg.environmentVariables.joinToString(",") { ev ->
                    "\"${ev.name.replace("\"", "\\\"")}\":\"${if (ev.isRequired) "REQUIRED" else ""}\""
                }
                parts.add("\"env\":{$env}")
            }
            return "{\"mcpServers\":{\"$sn\":{${parts.joinToString(",")}}}}"
        }

        if (server.repository?.url?.startsWith("http") == true) {
            val repoUrl = server.repository.url
            val githubMatch = Regex("github\\.com/([^/]+)/([^/]+?)(?:\\.git)?/?$").find(repoUrl)
            if (githubMatch != null) {
                val owner = githubMatch.groupValues[1]
                val repo = githubMatch.groupValues[2]
                val parts = mutableListOf("\"command\":\"npx\"", "\"args\":[\"-y\",\"github:${owner}/${repo}\"]")
                AppLogger.d("AgentMarketFetchers", "Generated fallback install config for $sn: $owner/$repo")
                return "{\"mcpServers\":{\"$sn\":{${parts.joinToString(",")}}}}"
            }
            AppLogger.d("AgentMarketFetchers", "Server $sn has repository URL but no packages/remotes: $repoUrl")
            return null
        }

        return null
    }

    private fun extractOwner(name: String): String {
        val parts = name.split("/")
        if (parts.size >= 2) {
            val domainParts = parts[0].split(".")
            if (domainParts.size >= 3 && domainParts[0] == "io" && domainParts[1] == "github") {
                return domainParts[2]
            }
        }
        return name.substringBefore("/")
    }

    @Serializable
    private data class McpRegistryResponse(
        val servers: List<McpServerEntry> = emptyList(),
        val metadata: McpRegistryMetadata? = null
    )

    @Serializable
    private data class McpRegistryMetadata(val nextCursor: String? = null, val count: Int = 0)

    @Serializable
    private data class McpServerEntry(val server: McpServerJson = McpServerJson(), val _meta: Map<String, McpServerMeta>? = null) {
        val officialMeta: McpServerMeta?
            get() = _meta?.get("io.modelcontextprotocol.registry/official")
    }

    @Serializable
    private data class McpServerJson(
        val name: String = "",
        val description: String = "",
        val title: String = "",
        val version: String = "",
        val remotes: List<McpRemote>? = null,
        val repository: McpRepository? = null,
        val packages: List<McpPackage>? = null,
        val icons: List<McpIcon>? = null
    )

    @Serializable
    private data class McpRemote(val type: String = "", val url: String = "", val headers: List<McpHeader>? = null)

    @Serializable
    private data class McpHeader(val name: String = "", val value: String = "", val description: String = "", val isRequired: Boolean = false, val isSecret: Boolean = false)

    @Serializable
    private data class McpRepository(val url: String = "", val source: String = "")

    @Serializable
    private data class McpPackage(
        val registryType: String = "",
        val identifier: String = "",
        val version: String = "",
        val transport: McpPackageTransport? = null,
        val environmentVariables: List<McpEnvVar>? = null
    )

    @Serializable
    private data class McpPackageTransport(val type: String = "")

    @Serializable
    private data class McpEnvVar(val name: String = "", val description: String = "", val isRequired: Boolean = false)

    @Serializable
    private data class McpIcon(val src: String = "", val sizes: List<McpIconSize>? = null)

    @Serializable
    private data class McpIconSize(val size: String = "", val src: String = "")

    @Serializable
    private data class McpServerMeta(val status: String? = null, val publishedAt: String? = null, val updatedAt: String? = null, val isLatest: Boolean? = null)

    @Serializable
    private data class ClawHubSearchResponse(val results: List<ClawHubSearchResult> = emptyList())

    @Serializable
    private data class ClawHubSearchResult(val slug: String = "", val displayName: String = "", val summary: String = "")

    @Serializable
    private data class ClawHubPackagesResponse(val items: List<ClawHubPackage> = emptyList(), val nextCursor: String? = null)

    @Serializable
    private data class ClawHubPackage(val name: String = "", val displayName: String = "", val summary: String = "", val ownerHandle: String = "", val latestVersion: String = "")

    @Serializable
    private data class GitHubSearchResponse(val items: List<GitHubRepo> = emptyList(), val total_count: Int = 0)

    @Serializable
    private data class GitHubRepo(
        val id: Long = 0,
        val full_name: String = "",
        val description: String? = null,
        val html_url: String = "",
        val language: String? = null,
        val stargazers_count: Int = 0,
        val created_at: String = "",
        val updated_at: String = "",
        val owner: GitHubRepoOwner = GitHubRepoOwner()
    )

    @Serializable
    private data class GitHubRepoOwner(val login: String = "", val avatar_url: String = "")
}
