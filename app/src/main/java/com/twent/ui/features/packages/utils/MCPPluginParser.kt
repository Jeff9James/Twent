package com.twent.ui.features.packages.utils

import com.twent.util.AppLogger
import com.twent.data.api.GitHubIssue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.JsonNames

/**
 * MCP plugininformationparsetoolclass
 */
object MCPPluginParser {
    private const val TAG = "MCPPluginParser"

    private val DESCRIPTION_LABEL_WORDS = setOf(
        "description",
        "desc",
        "summary",
        "introduction",
        "bio",
        "description",
        "introduction",
        "description"
    )

    private fun isLabelOnlyLine(raw: String): Boolean {
        val normalized = raw
            .replace("*", "")
            .replace("_", "")
            .trim()
            .trimEnd(':', '：')
        if (normalized.isBlank()) return false

        val parts = normalized
            .split('/', '|')
            .map { it.trim() }
            .filter { it.isNotBlank() }
        if (parts.isEmpty()) return false

        return parts.all { part ->
            DESCRIPTION_LABEL_WORDS.contains(part.lowercase())
        }
    }

    private fun extractHumanDescriptionFromBody(body: String): String {
        if (body.isBlank()) return ""

        val withoutComments = body.replace(Regex("<!--[\\s\\S]*?-->"), "\n")
        val withoutCodeBlocks = withoutComments.replace(Regex("```[\\s\\S]*?```"), "\n")

        val sb = StringBuilder()
        val paragraphs = mutableListOf<String>()

        fun flush() {
            val p = sb.toString().trim()
            if (p.isNotBlank()) paragraphs.add(p)
            sb.clear()
        }

        for (rawLine in withoutCodeBlocks.lines()) {
            val t0 = rawLine.trim()
            if (t0.isBlank()) {
                flush()
                continue
            }

            if (isLabelOnlyLine(t0)) continue

            if (t0.startsWith("#")) continue
            if (t0.startsWith("|")) continue
            if (t0 == "---") continue

            val t = t0
                .replace(Regex("^\\*\\*[^*]+\\*\\*\\s*[:：]\\s*"), "")
                .replace(
                    Regex(
                        "^(description|bio|introduction|description|description|desc|summary|introduction)\\s*[:：]\\s*",
                        RegexOption.IGNORE_CASE
                    ),
                    ""
                )
                .trim()
            if (t.isBlank()) continue

            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(t)

            if (sb.length >= 400) {
                flush()
                break
            }
        }
        flush()

        val candidate = paragraphs.firstOrNull { p ->
            p.length >= 6 &&
                !p.startsWith("{") &&
                !p.contains("operit-", ignoreCase = true)
        }

        return candidate?.take(300)?.trim().orEmpty()
    }

    @Serializable
    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    data class MCPMetadata(
        val description: String = "",
        val repositoryUrl: String,
        @JsonNames("installCommand") // old installCommand
        val installConfig: String, // forinstallconfiguration
        val category: String,
        val tags: String,
        val version: String
    )

    data class ParsedPluginInfo(
        val title: String,
        val description: String,
        val repositoryUrl: String = "",
        val installConfig: String = "", // forinstallconfiguration
        val category: String = "",
        val tags: String = "",
        val version: String = "",
        val repositoryOwner: String = "", // repository（plugin）
        val repositoryOwnerAvatarUrl: String = "" // repositoryavatarURL
    )

    /**
     * from GitHub Issue parseplugininformation
     */
    fun parsePluginInfo(issue: GitHubIssue): ParsedPluginInfo {
        val body = issue.body ?: return ParsedPluginInfo(
            title = issue.title,
            description = "no description available"
        )

        val metadata = parseMCPMetadata(body)
        val extractedDescription = extractHumanDescriptionFromBody(body)

        return if (metadata != null) {
            ParsedPluginInfo(
                title = issue.title,
                description = metadata.description.ifBlank { extractedDescription.ifBlank { "no description available" } },
                repositoryUrl = metadata.repositoryUrl,
                installConfig = metadata.installConfig,
                category = metadata.category,
                tags = metadata.tags,
                version = metadata.version,
                repositoryOwner = extractRepositoryOwner(metadata.repositoryUrl)
            )
        } else {
            ParsedPluginInfo(
                title = issue.title,
                description = extractedDescription.ifBlank { "no description available" },
                repositoryUrl = "",
                repositoryOwner = ""
            )
        }
    }

    /**
     */
    private fun parseMCPMetadata(body: String): MCPMetadata? {
        val prefix = "<!-- operit-mcp-json: "
        val start = body.indexOf(prefix)
        if (start < 0) return null

        val jsonStart = start + prefix.length
        val end = body.indexOf(" -->", startIndex = jsonStart)
        if (end <= jsonStart) return null

        val jsonString = body.substring(jsonStart, end)
        return try {
            val json = Json { ignoreUnknownKeys = true }
            json.decodeFromString<MCPMetadata>(jsonString)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to parse MCP metadata JSON from issue body.", e)
            null
        }
    }

    /**
     */
    private fun extractRepositoryOwner(repositoryUrl: String): String {
        if (repositoryUrl.isBlank()) return ""
        
        val githubPattern = Regex("""github\.com/([^/]+)/([^/]+)""")
        val match = githubPattern.find(repositoryUrl)
        
        return match?.groupValues?.get(1) ?: ""
    }
} 