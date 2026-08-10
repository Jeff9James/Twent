package com.twent.core.media

import android.content.Context
import com.twent.data.preferences.UserPreferencesManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Media generation categories the AI agent can produce by driving the user's
 * configured website or installed app via the overlay agent's UI automation.
 */
enum class MediaCategory(val displayName: String, val key: String) {
    IMAGE("Image", "image"),
    VIDEO("Video", "video"),
    AUDIO("Audio", "audio"),
    MUSIC("Music", "music"),
    MODEL_3D("3D", "3d");

    companion object {
        fun fromString(raw: String?): MediaCategory? =
            raw?.trim()?.let { r ->
                entries.firstOrNull {
                    it.name.equals(r, ignoreCase = true) ||
                        it.displayName.equals(r, ignoreCase = true) ||
                        it.key.equals(r, ignoreCase = true)
                }
            }
    }
}

/** Well-known media generation tools offered as quick-fill suggestions in Settings. */
object MediaGenPresets {
    val forCategory: Map<MediaCategory, List<String>> = mapOf(
        MediaCategory.IMAGE to listOf(
            "labs.google/fx/tools/flow",
            "bing.com/create",
            "ideogram.ai",
        ),
        MediaCategory.VIDEO to listOf(
            "kling.ai",
            "runway.ai",
            "pika.art",
        ),
        MediaCategory.AUDIO to listOf(
            "elevenlabs.io",
            "audacity",
        ),
        MediaCategory.MUSIC to listOf(
            "suno.com",
            "udio.com",
        ),
        MediaCategory.MODEL_3D to listOf(
            "meshy.ai",
            "tripo3d.ai",
        ),
    )
}

/**
 * Read/write access to the per-category media generation tool configuration
 * (stored via [UserPreferencesManager] DataStore keys media_<key>_tool).
 *
 * The user configures one generator per category in Settings -> Media Generators;
 * when the AI Chat agent delegates an OVERLAY subagent to create a media asset,
 * the code prepends this configured tool as an @-tag at the start of the
 * delegation prompt so the overlay agent auto-opens it (no LLM copying involved).
 */
object MediaGenTools {
    suspend fun get(context: Context, category: MediaCategory): String? {
        val prefs = UserPreferencesManager.getInstance(context)
        return prefs.mediaGenToolFlow(category.key).first().ifBlank { null }
    }

    suspend fun set(context: Context, category: MediaCategory, tool: String) {
        UserPreferencesManager.getInstance(context).saveMediaGenTool(category.key, tool)
    }

    /** Blocking read of all categories (for prompt summaries / Settings preview). */
    fun current(context: Context): Map<MediaCategory, String> =
        MediaCategory.entries.associateWith { cat -> runBlocking { get(context, cat) } ?: "" }

    /** e.g. "Image: https://labs.google/fx/tools/flow, Video: not configured, ..." */
    fun summary(context: Context): String =
        current(context).entries.joinToString(", ") { (cat, tool) ->
            "${cat.displayName}: ${normalizeToolForPrompt(tool).ifBlank { "not configured" }}"
        }

    /**
     * Render a configured tool for prompts and @-tags. Website-like values get an
     * https:// prefix so the agent opens the full URL with path
     * ('labs.google/fx/tools/flow' -> 'https://labs.google/fx/tools/flow') instead of
     * truncating to the bare domain. Installed-app names (e.g. 'meister') are
     * returned unchanged.
     */
    fun normalizeToolForPrompt(tool: String): String {
        val trimmed = tool.trim()
        if (trimmed.isBlank()) return trimmed
        if (trimmed.contains("://")) return trimmed
        // Website: no spaces and contains a dot (handles 'labs.google/fx/tools/flow' too).
        if (!trimmed.contains(' ') && trimmed.contains('.')) return "https://" + trimmed
        // Otherwise it is an installed-app name: unchanged.
        return trimmed
    }

    /**
     * The @-tag for a category's configured tool, e.g. '@https://labs.google/fx/tools/flow'
     * or '@meister' (installed app). Null when the category has no configured tool.
     * Code-level tag: prepend this to a delegated OVERLAY task and the overlay agent
     * auto-opens the target before doing anything else (saves the open-a-tool step).
     */
    fun tagFor(context: Context, category: MediaCategory): String? {
        val tool = current(context)[category].orEmpty().trim()
        if (tool.isBlank()) return null
        return "@" + normalizeToolForPrompt(tool)
    }
}
