package com.twent.core.tools.agent

import android.content.Context
import com.twent.core.tools.StringResultData
import com.twent.core.tools.ToolResult
import com.twent.data.skill.SkillRepository
import com.twent.util.AppLogger
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Agent-facing Skill tools for the AI Chat page.
 *
 * Mirrors the same backend used by the Plugins Skills page:
 * - browse_skills -> public skill-market sources, same as SkillMarketViewModel
 * - install_skill -> SkillRepository.importSkillFromGitHubRepo() / ZIP / direct SKILL.md creation
 */
object AgentSkillTools {

    fun register(handler: com.twent.core.tools.AIToolHandler, context: Context) {
        handler.registerTool(
            name = "browse_skills",
            descriptionGenerator = { tool ->
                val query = tool.parameters.find { it.name == "query" }?.value
                if (query.isNullOrBlank()) "Browse available agent skills from the public catalog."
                else "Search skills matching '$query'."
            },
            executor = { tool ->
                val query = tool.parameters.find { it.name == "query" }?.value

                try {
                    val issues = AgentMarketFetchers.fetchSkillIssues(context.applicationContext, query)
                    val lines = issues.map { issue ->
                        buildString {
                            append("title=").append(issue.title)
                            append(" | repo=").append(issue.user.login)
                            append(" | url=").append(issue.html_url)
                            val body = issue.body.orEmpty()
                            if (body.isNotBlank()) append(" | body=").append(body.take(200))
                        }
                    }

                    val prefix = if (issues.isEmpty()) "No skills found." else "Found ${issues.size} skill(s)."
                    val body = if (lines.isEmpty()) "" else "\n" + lines.joinToString("\n")
                    ToolResult(
                        toolName = tool.name,
                        success = true,
                        result = StringResultData("$prefix$body")
                    )
                } catch (e: Exception) {
                    AppLogger.e("AgentSkillTools", "browse_skills failed", e)
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "browse_skills failed: ${e.message}"
                    )
                }
            }
        )

        handler.registerTool(
            name = "install_skill",
            descriptionGenerator = { tool ->
                val source = tool.parameters.find { it.name == "source" }?.value.orEmpty()
                when {
                    source.equals("browse", true) || source.isBlank() -> "Install a skill from a prior browse_skills result."
                    source.equals("github", true) -> "Install a skill from a GitHub repo URL."
                    source.equals("zip", true) -> "Install a skill from a local ZIP."
                    else -> "Install a skill from provided SKILL.md content."
                }
            },
            executor = { tool ->
                val source = tool.parameters.find { it.name == "source" }?.value.orEmpty().lowercase()
                val skillName = tool.parameters.find { it.name == "skill_name" }?.value
                val repoUrl = tool.parameters.find { it.name == "repo_url" }?.value
                val zipUri = tool.parameters.find { it.name == "zip_uri" }?.value
                val content = tool.parameters.find { it.name == "skill_content" }?.value
                val displayName = tool.parameters.find { it.name == "display_name" }?.value

                try {
                    val skillRepository = SkillRepository.getInstance(context.applicationContext)
                    val result = when {
                        source == "zip" && !zipUri.isNullOrBlank() -> runBlocking {
                            skillRepository.importSkillFromZip(File(java.net.URI.create(zipUri).path ?: zipUri))
                        }

                        source == "github" && !repoUrl.isNullOrBlank() -> runBlocking {
                            skillRepository.importSkillFromGitHubRepo(repoUrl)
                        }

                        source == "content" && !content.isNullOrBlank() -> createSkillFromContent(
                            context = context.applicationContext,
                            skillRepository = skillRepository,
                            skillName = skillName ?: "agent-skill-${System.currentTimeMillis()}",
                            displayName = displayName,
                            content = content
                        )

                        else -> {
                            val message = if (skillName.isNullOrBlank()) {
                                "install_skill needs skill_name or source-specific data."
                            } else {
                                runBlocking { skillRepository.importSkillFromGitHubRepo(skillName) }
                            }
                            ToolResult(
                                toolName = tool.name,
                                success = message.startsWith("Imported", ignoreCase = true)
                                    || message.startsWith("Installed", ignoreCase = true)
                                    || message.startsWith("Skill imported", ignoreCase = true)
                                    || File(skillRepository.getSkillsDirectoryPath(), skillName ?: "").exists(),
                                result = StringResultData(message),
                                error = if (message.startsWith("Imported", ignoreCase = true)
                                    || message.startsWith("Installed", ignoreCase = true)
                                    || message.startsWith("Skill imported", ignoreCase = true)
                                ) null else message
                            )
                        }
                    }

                    val success = result is ToolResult && result.success
                    val message = if (result is ToolResult) result.result.asString() else result.toString()
                    ToolResult(
                        toolName = tool.name,
                        success = success || File(skillRepository.getSkillsDirectoryPath(), skillName ?: "").exists(),
                        result = StringResultData(message),
                        error = if (success) null else message
                    )
                } catch (e: Exception) {
                    AppLogger.e("AgentSkillTools", "install_skill failed", e)
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "install_skill failed: ${e.message}"
                    )
                }
            }
        )
    }

    private fun createSkillFromContent(
        context: Context,
        skillRepository: SkillRepository,
        skillName: String,
        displayName: String?,
        content: String
    ): String {
        val skillsDir = File(skillRepository.getSkillsDirectoryPath())
        val targetDir = File(skillsDir, skillName)
        if (targetDir.exists()) return "Skill directory already exists: $skillName"
        if (!targetDir.mkdirs()) return "Failed to create skill directory: $skillName"

        val skillFile = File(targetDir, "SKILL.md")
        val finalContent = buildString {
            if (!displayName.isNullOrBlank() && !content.trimStart().startsWith("---")) {
                appendLine("---")
                appendLine("name: $displayName")
                appendLine("description: $displayName")
                appendLine("---")
                appendLine()
            }
            append(content.trim())
        }
        skillFile.writeText(finalContent)
        return "Installed skill '$skillName' at ${skillFile.absolutePath}"
    }
}
