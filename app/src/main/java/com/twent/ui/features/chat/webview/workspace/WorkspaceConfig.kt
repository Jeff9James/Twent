package com.twent.ui.features.chat.webview.workspace

import android.content.Context
import com.twent.R
import com.twent.util.AppLogger
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Workspace configuration data classes
 */

@Serializable
data class WorkspaceConfig(
    val projectType: String = "web",
    val title: String? = null, // customtitle，null whenusingdefault projectType
    val description: String? = null, // customdescription
    val server: ServerConfig = ServerConfig(),
    val preview: PreviewConfig = PreviewConfig(),
    val commands: List<CommandConfig> = emptyList(),
    val export: ExportConfig = ExportConfig()
)

@Serializable
data class ServerConfig(
    val enabled: Boolean = false,
    val port: Int = 8093,
    val autoStart: Boolean = false
)

@Serializable
data class PreviewConfig(
    val type: String = "browser", // "browser" | "terminal" | "none"
    val url: String = "",
    val showPreviewButton: Boolean = false, // yesnoshow"to"per
    val previewButtonLabel: String = "", // per，nullstringwhenusingdefaultvalue
) {
    fun getLocalizedLabel(context: Context): String {
        return if (previewButtonLabel.isBlank()) {
            context.getString(R.string.workspace_browser_preview)
        } else {
            previewButtonLabel
        }
    }
}

@Serializable
data class CommandConfig(
    val id: String,
    val label: String,
    val command: String,
    val workingDir: String = ".",
    val shell: Boolean = true,
    val usesDedicatedSession: Boolean = false, // yesnousingindependentsession（used forlongwhenbetweencommande.g. tsc watch）
    val sessionTitle: String? = null // independentsessiontitle，null whenusing label
)

@Serializable
data class ExportConfig(
    val enabled: Boolean = true // yesnoshowexportper
)

object WorkspaceConfigReader {
    private const val TAG = "WorkspaceConfigReader"
    private val json = Json { 
        ignoreUnknownKeys = true
        isLenient = true
    }

    /**
     */
    fun readConfig(workspacePath: String): WorkspaceConfig {
        val configFile = File(workspacePath, ".operit/config.json")
        
        if (!configFile.exists()) {
            AppLogger.d(TAG, "Config file not found at ${configFile.absolutePath}, using default")
            return getDefaultWebConfig()
        }

        return try {
            val content = configFile.readText()
            json.decodeFromString<WorkspaceConfig>(content)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to parse config file: ${e.message}", e)
            getDefaultWebConfig()
        }
    }

    /**
     */
    fun hasConfig(workspacePath: String): Boolean {
        val configFile = File(workspacePath, ".operit/config.json")
        return configFile.exists()
    }

    /**
     */
    private fun getDefaultWebConfig(): WorkspaceConfig {
        return WorkspaceConfig(
            projectType = "web",
            server = ServerConfig(
                enabled = true,
                port = 8093,
                autoStart = true
            ),
            preview = PreviewConfig(
                type = "browser",
                url = "http://localhost:8093"
            ),
            commands = emptyList()
        )
    }
}
