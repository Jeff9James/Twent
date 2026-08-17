package com.twent.core.tools.agent

import android.content.Context
import com.twent.core.tools.skill.SkillManager
import com.twent.data.skill.SkillRepository
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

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
                    val issues = runBlocking {
                        AgentMarketFetchers.fetchSkillIssues(context.applicationContext, query)
                    }
                    val lines = mutableListOf<String>()
                    for (issue in issues) {
                        val sb = StringBuilder()
                        sb.append("title=").append(issue.title)
                        sb.append(" | repo=").append(issue.user.login)
                        sb.append(" | url=").append(issue.html_url)
                        val body = issue.body.orEmpty()
                        if (body.isNotBlank()) sb.append(" | body=").append(body.take(200))
                        lines.add(sb.toString())
                    }

                    val prefix = if (lines.isEmpty()) "No skills found." else "Found ${lines.size} skill(s)."
                    val body = if (lines.isEmpty()) "" else "\n" + lines.joinToString("\n")
                    com.twent.data.model.ToolResult(
                        toolName = tool.name,
                        success = true,
                        result = com.twent.core.tools.StringResultData(prefix + body)
                    )
                } catch (e: Exception) {
                    AppLogger.e("AgentSkillTools", "browse_skills failed", e)
                    com.twent.data.model.ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = com.twent.core.tools.StringResultData(""),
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
                    val message = when {
                        source == "zip" && !zipUri.isNullOrBlank() -> runBlocking {
                            skillRepository.importSkillFromZip(java.io.File(java.net.URI.create(zipUri).path ?: zipUri))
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
                            val msg = if (skillName.isNullOrBlank()) {
                                "install_skill needs skill_name or source-specific data."
                            } else {
                                runBlocking {
                                    skillRepository.importSkillFromGitHubRepo(skillName)
                                }
                            }
                            msg
                        }
                    }

                    val success = message.startsWith("Imported", ignoreCase = true)
                        || message.startsWith("Installed", ignoreCase = true)
                        || message.startsWith("Skill imported", ignoreCase = true)
                        || java.io.File(skillRepository.getSkillsDirectoryPath(), skillName ?: "").exists()
                    com.twent.data.model.ToolResult(
                        toolName = tool.name,
                        success = success,
                        result = com.twent.core.tools.StringResultData(message),
                        error = if (success) null else message
                    )
                } catch (e: Exception) {
                    AppLogger.e("AgentSkillTools", "install_skill failed", e)
                    com.twent.data.model.ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = com.twent.core.tools.StringResultData(""),
                        error = "install_skill failed: ${e.message}"
                    )
                }
            }
        )

        handler.registerTool(
            name = "list_skills",
            descriptionGenerator = { tool ->
                val onlyVisible = tool.parameters.find { it.name == "only_visible" }?.value
                if (onlyVisible.equals("true", true)) "List installed skills that are visible to the AI."
                else "List all installed skills."
            },
            executor = { tool ->
                val onlyVisible = tool.parameters.find { it.name == "only_visible" }?.value.orEmpty()
                try {
                    val skillRepository = SkillRepository.getInstance(context.applicationContext)
                    val packages = runBlocking(Dispatchers.IO) {
                        if (onlyVisible.equals("true", true)) {
                            skillRepository.getAiVisibleSkillPackages()
                        } else {
                            skillRepository.getAvailableSkillPackages()
                        }
                    }
                    val lines = packages.values.map { pkg ->
                        "name=${pkg.name} | description=${pkg.description.ifBlank { "(no description)" }}"
                    }
                    val body = if (lines.isEmpty()) "No skills installed." else lines.joinToString("\n")
                    com.twent.data.model.ToolResult(
                        toolName = tool.name,
                        success = true,
                        result = com.twent.core.tools.StringResultData(body)
                    )
                } catch (e: Exception) {
                    AppLogger.e("AgentSkillTools", "list_skills failed", e)
                    com.twent.data.model.ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = com.twent.core.tools.StringResultData(""),
                        error = "list_skills failed: ${e.message}"
                    )
                }
            }
        )

        handler.registerTool(
            name = "load_skill",
            descriptionGenerator = { tool ->
                val skillName = tool.parameters.find { it.name == "skill_name" }?.value
                if (skillName.isNullOrBlank()) "Load the SKILL.md content of an installed skill so you can follow it."
                else "Load the SKILL.md content of '$skillName'."
            },
            executor = { tool ->
                val skillName = tool.parameters.find { it.name == "skill_name" }?.value
                if (skillName.isNullOrBlank()) {
                    return@registerTool com.twent.data.model.ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = com.twent.core.tools.StringResultData(""),
                        error = "load_skill requires a 'skill_name' parameter (the installed skill's name)."
                    )
                }
                try {
                    val content = runBlocking(Dispatchers.IO) {
                        SkillManager.getInstance(context.applicationContext).getSkillSystemPrompt(skillName)
                    }
                    if (content == null) {
                        com.twent.data.model.ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = com.twent.core.tools.StringResultData(""),
                            error = "Skill not found or not installed: '$skillName'. Use list_skills to see installed skills."
                        )
                    } else {
                        com.twent.data.model.ToolResult(
                            toolName = tool.name,
                            success = true,
                            result = com.twent.core.tools.StringResultData(content)
                        )
                    }
                } catch (e: Exception) {
                    AppLogger.e("AgentSkillTools", "load_skill failed", e)
                    com.twent.data.model.ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = com.twent.core.tools.StringResultData(""),
                        error = "load_skill failed: ${e.message}"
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
        val skillsDir = java.io.File(skillRepository.getSkillsDirectoryPath())
        val targetDir = java.io.File(skillsDir, skillName)
        if (targetDir.exists()) return "Skill directory already exists: $skillName"
        if (!targetDir.mkdirs()) return "Failed to create skill directory: $skillName"

        val skillFile = java.io.File(targetDir, "SKILL.md")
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
