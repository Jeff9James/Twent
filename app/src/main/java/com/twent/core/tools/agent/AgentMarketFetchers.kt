package com.twent.core.tools.agent

import android.content.Context
import com.twent.ui.features.packages.utils.MCPPluginParser
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Shared registry fetch helpers for agent market tools.
 *
 * Reuses the exact same public sources the Plugins page uses:
 * - MCP market: MCP Registry + GitHub Issues fallback
 * - Skill market: ClawHub + GitHub search/awesome lists
 */
object AgentMarketFetchers {

    // MARK: MCP Market

    suspend fun fetchMcpIssues(context: Context, query: String?): List<com.twent.data.api.GitHubIssue> =
        withContext(Dispatchers.IO) {
            val issues = mutableListOf<com.twent.data.api.GitHubIssue>()
            val seen = mutableSetOf<Long>()

            try {
                val registry = fetchMcpRegistry(query)
                for (issue in registry) {
                    if (issue.id !in seen) {
                        seen.add(issue.id)
                        issues.add(issue)
                    }
                }
            } catch (e: Exception) {
                AppLogger.w("AgentMarketFetchers", "MCP registry fetch failed: ${e.message}")
            }

            if (issues.isEmpty()) {
                try {
                    val github = fetchGitHubMcpIssues(query)
                    for (issue in github) {
                        if (issue.id !in seen) {
                            seen.add(issue.id)
                            issues.add(issue)
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.w("AgentMarketFetchers", "GitHub MCP issues fetch failed: ${e.message}")
                }
            }

            issues
        }

    private suspend fun fetchMcpRegistry(query: String?): List<com.twent.data.api.GitHubIssue> =
        withContext(Dispatchers.IO) {
            try {
                val params = mutableListOf("limit=50")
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

                try {
                    if (conn.responseCode != 200) return@withContext emptyList()
                    val body = conn.inputStream.bufferedReader().readText()
                    parseMcpRegistryResponse(body)
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                AppLogger.e("AgentMarketFetchers", "fetchMcpRegistry failed", e)
                emptyList()
            }
        }

    private fun parseMcpRegistryResponse(body: String): List<com.twent.data.api.GitHubIssue> {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val response = json.decodeFromString(McpRegistryResponse.serializer(), body)
        return response.servers
            .filter { it.officialMeta?.isLatest != false }
            .distinctBy { it.server.name }
            .mapIndexed { index, entry ->
                val server = entry.server
                val meta = entry.officialMeta
                val displayName = server.title.ifBlank { server.name }
                val installConfig = buildMcpInstallConfig(server)

                val bodyText = buildString {
                    append("<!-- operit-mcp-json: ")
                    append(
                        "{\"description\":\"${server.description.replace("\"", "\\\"")}\"," +
                        "\"repositoryUrl\":\"${server.repository?.url?.replace("\"", "\\\"") ?: ""}\"," +
                        "\"installConfig\":\"${(installConfig ?: "").replace("\"", "\\\"")}\"," +
                        "\"category\":\"mcp\",\"tags\":\"${server.name.replace("\"", "\\\"")}\"," +
                        "\"version\":\"${server.version.replace("\"", "\\\"")}\"}"
                    )
                    append(" -->")
                    append("\n\n${server.description}")
                }

                com.twent.data.api.GitHubIssue(
                    id = (server.name + server.version).hashCode().toLong() + index,
                    number = (server.name + server.version).hashCode() + index,
                    title = displayName,
                    body = bodyText,
                    html_url = "https://registry.modelcontextprotocol.io/v0.1/servers/${URLEncoder.encode(server.name, "UTF-8")}",
                    state = if (meta?.status == "active") "open" else "closed",
                    labels = listOf(
                        com.twent.data.api.GitHubLabel(
                            id = 0,
                            name = server.version.ifBlank { "latest" },
                            color = "0e8a16",
                            description = "Version"
                        )
                    ),
                    user = com.twent.data.preferences.GitHubUser(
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
    }

    private suspend fun fetchGitHubMcpIssues(query: String?): List<com.twent.data.api.GitHubIssue> =
        withContext(Dispatchers.IO) {
            try {
                val params = mutableListOf("state=open", "per_page=50", "labels=mcp-plugin")
                val url = URL("https://api.github.com/repos/AAswordman/OperitMCPMarket/issues?${params.joinToString("&")}")
                val body = httpGet(url)
                val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                json.decodeFromString<List<com.twent.data.api.GitHubIssue>>(body)
            } catch (e: Exception) {
                emptyList()
            }
    }

    // MARK: Skill Market

    suspend fun fetchSkillIssues(context: Context, query: String?): List<com.twent.data.api.GitHubIssue> =
        withContext(Dispatchers.IO) {
            val issues = mutableListOf<com.twent.data.api.GitHubIssue>()
            val seen = mutableSetOf<String>()

            try {
                val clawhub = fetchClawHub(query)
                for (issue in clawhub) {
                    if (issue.title !in seen) {
                        seen.add(issue.title)
                        issues.add(issue)
                    }
                }
            } catch (e: Exception) {
                AppLogger.w("AgentMarketFetchers", "ClawHub fetch failed: ${e.message}")
            }

            val searches = if (query.isNullOrBlank()) {
                listOf(
                    "SKILL.md claude in:readme",
                    "claude-skill in:name",
                    "agent-skill in:description",
                    "mcp-skill in:description"
                )
            } else {
                listOf(
                    "$query skill agent in:description",
                    "$query SKILL.md"
                )
            }

            for (searchQuery in searches) {
                try {
                    val repos = fetchGitHubRepos(searchQuery)
                    for (repo in repos) {
                        if (repo.full_name !in seen) {
                            seen.add(repo.full_name)
                            issues.add(repoToIssue(repo, issues.size))
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.w("AgentMarketFetchers", "GitHub skill search '$searchQuery' failed: ${e.message}")
                }
            }

            try {
                val curated = fetchCuratedSkillList()
                for (repo in curated) {
                    if (repo !in seen) {
                        seen.add(repo)
                        issues.add(curatedRepoToIssue(repo, issues.size))
                    }
                }
            } catch (e: Exception) {
                AppLogger.w("AgentMarketFetchers", "Curated skill fetch failed: ${e.message}")
            }

            issues
        }

    private suspend fun fetchClawHub(query: String?): List<com.twent.data.api.GitHubIssue> =
        withContext(Dispatchers.IO) {
            try {
                val base = "https://clawhub.ai/api/v1"
                val path = if (query.isNullOrBlank()) "packages" else "search"
                val params = mutableListOf("limit=50")
                if (!query.isNullOrBlank()) {
                    params.add("q=${URLEncoder.encode(query, "UTF-8")}")
                }
                val url = URL("$base/$path?${params.joinToString("&")}")
                val body = httpGet(url)
                val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

                if (path == "search") {
                    val response = json.decodeFromString(ClawHubSearchResponse.serializer(), body)
                    response.results.mapIndexed { index, result ->
                        val repoUrl = "https://clawhub.ai/skills/${result.slug}"
                        com.twent.data.api.GitHubIssue(
                            id = result.slug.hashCode().toLong() + index,
                            number = result.slug.hashCode() + index,
                            title = result.displayName.ifBlank { result.slug },
                            body = "<!-- operit-skill-json: {\"description\":\"${result.summary.replace("\"", "\\\"")}\",\"repositoryUrl\":\"$repoUrl\"} -->\n\n${result.summary}",
                            html_url = repoUrl,
                            state = "open",
                            labels = emptyList(),
                            user = com.twent.data.preferences.GitHubUser(
                                id = 0, login = "clawhub", name = "ClawHub",
                                avatarUrl = "https://clawhub.ai/favicon.ico"
                            ),
                            created_at = "", updated_at = "", reactions = null
                        )
                    }
                } else {
                    val response = json.decodeFromString(ClawHubPackagesResponse.serializer(), body)
                    response.items.mapIndexed { index, pkg ->
                        val repoUrl = "https://clawhub.ai/skills/${pkg.name}"
                        com.twent.data.api.GitHubIssue(
                            id = pkg.name.hashCode().toLong() + index,
                            number = pkg.name.hashCode() + index,
                            title = pkg.displayName.ifBlank { pkg.name },
                            body = "<!-- operit-skill-json: {\"description\":\"${pkg.summary.replace("\"", "\\\"")}\",\"repositoryUrl\":\"$repoUrl\"} -->\n\n${pkg.summary}",
                            html_url = repoUrl,
                            state = "open",
                            labels = emptyList(),
                            user = com.twent.data.preferences.GitHubUser(
                                id = 0, login = pkg.ownerHandle.ifBlank { "clawhub" },
                                name = pkg.ownerHandle.ifBlank { "ClawHub" },
                                avatarUrl = "https://clawhub.ai/favicon.ico"
                            ),
                            created_at = "", updated_at = "", reactions = null
                        )
                    }
                }
            } catch (e: Exception) {
                AppLogger.w("AgentMarketFetchers", "fetchClawHub failed", e)
                emptyList()
            }
    }

    private suspend fun fetchGitHubRepos(query: String, perPage: Int = 30): List<GitHubRepoSearchItem> =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = URL("https://api.github.com/search/repositories?q=$encoded&sort=stars&order=desc&per_page=$perPage")
            val body = httpGet(url)
            val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            val response = json.decodeFromString(GitHubSearchResponse.serializer(), body)
            response.items
    }

    private suspend fun fetchCuratedSkillList(): List<String> =
        withContext(Dispatchers.IO) {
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
                    val regex = Regex("""https://github\.com/([\w\-]+/[\w\-]+)""")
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
            result.toList()
        }

    // MARK: Helpers

    private fun httpGet(url: URL): String {
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("User-Agent", "TwentAI/1.0")
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        try {
            if (conn.responseCode == 200) {
                return conn.inputStream.bufferedReader().readText()
            }
            throw Exception("HTTP ${conn.responseCode}")
        } finally {
            conn.disconnect()
        }
    }

    private fun repoToIssue(repo: GitHubRepoSearchItem, index: Int): com.twent.data.api.GitHubIssue {
        val desc = (repo.description ?: "").replace("\"", "'").replace("\\", "")
        return com.twent.data.api.GitHubIssue(
            id = repo.id + index,
            number = (repo.id % 100000).toInt() + index,
            title = repo.full_name,
            body = "<!-- operit-skill-json: {\"description\":\"$desc\",\"repositoryUrl\":\"${repo.html_url}\"} -->\n\n${repo.description ?: ""}",
            html_url = repo.html_url,
            state = "open",
            labels = listOfNotNull(
                if (repo.language?.isNotBlank() == true)
                    com.twent.data.api.GitHubLabel(id = 0, name = repo.language, color = "0e8a16", description = "Language")
                else null
            ),
            user = com.twent.data.preferences.GitHubUser(
                id = 0, login = repo.owner.login, name = repo.owner.login, avatarUrl = repo.owner.avatar_url
            ),
            created_at = repo.created_at,
            updated_at = repo.updated_at,
            reactions = null
        )
    }

    private fun curatedRepoToIssue(repoPath: String, index: Int): com.twent.data.api.GitHubIssue {
        val parts = repoPath.split("/")
        val owner = parts.getOrElse(0) { "unknown" }
        val repoUrl = "https://github.com/$repoPath"
        return com.twent.data.api.GitHubIssue(
            id = repoPath.hashCode().toLong() + 500000 + index,
            number = repoPath.hashCode() + index,
            title = repoPath,
            body = "<!-- operit-skill-json: {\"description\":\"Curated skill repository\",\"repositoryUrl\":\"$repoUrl\"} -->\n\nCurated skill repository",
            html_url = repoUrl,
            state = "open",
            labels = emptyList(),
            user = com.twent.data.preferences.GitHubUser(
                id = 0, login = owner, name = owner, avatarUrl = "https://github.com/$owner.png"
            ),
            created_at = "", updated_at = "", reactions = null
        )
    }

    // MARK: MCP registry models and parser

    @kotlinx.serialization.Serializable
    private data class McpRegistryResponse(
        val servers: List<McpServerEntry> = emptyList(),
        val metadata: McpRegistryMetadata? = null
    )

    @kotlinx.serialization.Serializable
    private data class McpRegistryMetadata(
        val nextCursor: String? = null
    )

    @kotlinx.serialization.Serializable
    private data class McpServerEntry(
        val server: McpServerJson,
        val _meta: Map<String, McpServerMeta>? = null
    ) {
        val officialMeta: McpServerMeta?
            get() = _meta?.get("io.modelcontextprotocol.registry/official")
    }

    @kotlinx.serialization.Serializable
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

    @kotlinx.serialization.Serializable
    private data class McpRemote(
        val type: String = "",
        val url: String = "",
        val headers: List<McpHeader>? = null
    )

    @kotlinx.serialization.Serializable
    private data class McpHeader(
        val name: String = "",
        val value: String = "",
        val description: String = "",
        val isRequired: Boolean = false,
        val isSecret: Boolean = false
    )

    @kotlinx.serialization.Serializable
    private data class McpRepository(val url: String = "", val source: String = "")

    @kotlinx.serialization.Serializable
    private data class McpPackage(
        val registryType: String = "",
        val identifier: String = "",
        val version: String = "",
        val transport: McpPackageTransport? = null,
        val environmentVariables: List<McpEnvVar>? = null
    )

    @kotlinx.serialization.Serializable
    private data class McpPackageTransport(val type: String = "")

    @kotlinx.serialization.Serializable
    private data class McpEnvVar(
        val name: String = "",
        val description: String = "",
        val isRequired: Boolean = false,
        val isSecret: Boolean = false,
        val format: String = ""
    )

    @kotlinx.serialization.Serializable
    private data class McpServerMeta(
        val status: String = "",
        val publishedAt: String = "",
        val updatedAt: String = "",
        val isLatest: Boolean = false
    )

    @kotlinx.serialization.Serializable
    private data class McpIcon(
        val src: String = "",
        val sizes: List<String>? = null
    )

    // MARK: ClawHub models

    @kotlinx.serialization.Serializable
    private data class ClawHubSearchResponse(val results: List<ClawHubSearchResult> = emptyList())

    @kotlinx.serialization.Serializable
    private data class ClawHubSearchResult(
        val slug: String = "",
        val displayName: String = "",
        val summary: String = ""
    )

    @kotlinx.serialization.Serializable
    private data class ClawHubPackagesResponse(
        val items: List<ClawHubPackage> = emptyList(),
        val nextCursor: String? = null
    )

    @kotlinx.serialization.Serializable
    private data class ClawHubPackage(
        val name: String = "",
        val displayName: String = "",
        val summary: String = "",
        val ownerHandle: String = "",
        val latestVersion: String = ""
    )

    // MARK: GitHub search models

    @kotlinx.serialization.Serializable
    private data class GitHubSearchResponse(
        val items: List<GitHubRepoSearchItem> = emptyList(),
        val total_count: Int = 0
    )

    @kotlinx.serialization.Serializable
    private data class GitHubRepoSearchItem(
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

    @kotlinx.serialization.Serializable
    private data class GitHubRepoOwner(
        val login: String = "",
        val avatar_url: String = ""
    )

    // MARK: MCP install config builder

    private fun buildMcpInstallConfig(server: McpServerJson): String? {
        val sn = server.name.replace("\"", "\\\"")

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
                    AppLogger.w("AgentMarketFetchers", "Unsupported registry type: ${pkg.registryType} for $sn")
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

        if (server.repository?.url?.startsWith("http") == true) {
            val repoUrl = server.repository.url
            val githubMatch = Regex("""github\.com/([^/]+)/([^/]+?)(?:\.git)?/?$""").find(repoUrl)
            if (githubMatch != null) {
                val owner = githubMatch.groupValues[1]
                val repo = githubMatch.groupValues[2]
                return "{\"mcpServers\":{\"$sn\":{\"command\":\"npx\",\"args\":[\"-y\",\"github:${owner}/${repo}\"]}}"
            }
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
}
