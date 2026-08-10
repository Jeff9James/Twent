package com.twent.core.media

import android.content.Context
import com.twent.data.preferences.UserPreferencesManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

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

/**
 * Quick-fill website suggestions shown in the Settings -> Media Generators
 * "Add" dialog. Websites only — installed apps are discoverable via the live
 * dropdown while typing. Per category: a suggestion is offered wherever it is
 * actually useful (e.g. labs.google/fx/tools/flow covers both image and video).
 */
object MediaGenPresets {
    val websiteSuggestions: Map<MediaCategory, List<String>> = mapOf(
        MediaCategory.IMAGE to listOf(
            "meta.ai/ai-image-generator",
            "labs.google/fx/tools/flow",
            "kling.ai",
            "higgsfield.ai",
        ),
        MediaCategory.VIDEO to listOf(
            "runway.com",
            "labs.google/fx/tools/flow",
            "kling.ai",
            "higgsfield.ai",
        ),
        MediaCategory.AUDIO to listOf("fish.audio"),
    )
}

/**
 * One configured generator for a media category. [value] is a website URL or an
 * installed-app name as the user typed/picked it; [enabled] lets the user keep a
 * tool configured without the agent using it. List order = preference order
 * (first enabled entry wins unless the user names a specific tool).
 */
@Serializable
data class MediaGenEntry(
    val value: String,
    val enabled: Boolean = true,
)

/**
 * Read/write access to the per-category media generation tool configuration
 * (stored via [UserPreferencesManager] DataStore as a JSON array of
 * [MediaGenEntry], key media_<key>_tools).
 *
 * The user configures one or more generators per category in Settings -> Media
 * Generators, ordered by preference and individually enabled/disabled. When the
 * AI Chat agent delegates an OVERLAY subagent to create a media asset, the code
 * resolves WHICH tool to use (see [resolve]) and prepends it as an @-tag at the
 * start of the delegation prompt so the overlay agent auto-opens it — no LLM
 * copying of URLs/app names involved.
 */
object MediaGenTools {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** All configured entries for a category, in preference order (enabled or not). */
    suspend fun entries(context: Context, category: MediaCategory): List<MediaGenEntry> {
        val prefs = UserPreferencesManager.getInstance(context)
        val raw = prefs.mediaGenToolsJsonFlow(category.key).first()
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<MediaGenEntry>>(raw) }
            .getOrDefault(emptyList())
            .map { it.copy(value = it.value.trim()) }
            .filter { it.value.isNotBlank() }
    }

    /** Persist the full ordered entry list for a category. */
    suspend fun setEntries(context: Context, category: MediaCategory, entries: List<MediaGenEntry>) {
        val cleaned = entries
            .map { it.copy(value = it.value.trim()) }
            .filter { it.value.isNotBlank() }
        UserPreferencesManager.getInstance(context)
            .saveMediaGenToolsJson(category.key, json.encodeToString(cleaned))
    }

    /** Blocking variant for the Settings UI / prompt summary. */
    fun entriesBlocking(context: Context, category: MediaCategory): List<MediaGenEntry> =
        runBlocking { entries(context, category) }

    /** Enabled tools only, in preference order, raw stored values. */
    fun enabledValuesBlocking(context: Context, category: MediaCategory): List<String> =
        entriesBlocking(context, category).filter { it.enabled }.map { it.value }

    /**
     * e.g. "Image: runway.com, kling.ai, Video: not configured, ..." — enabled
     * tools only, in preference order, rendered prompt-ready via
     * [normalizeToolForPrompt].
     */
    fun summary(context: Context): String =
        MediaCategory.entries.joinToString(", ") { cat ->
            val list = enabledValuesBlocking(context, cat)
            if (list.isEmpty()) "${cat.displayName}: not configured"
            else "${cat.displayName}: ${list.joinToString(", ") { normalizeToolForPrompt(it) }}"
        }

    /**
     * Render a configured tool for prompts and @-tags. Website-like values get an
     * https:// prefix so the agent opens the full URL with path
     * ('labs.google/fx/tools/flow' -> 'https://labs.google/fx/tools/flow') instead of
     * truncating to the bare domain. Installed-app names (e.g. 'gemini app') are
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
     * Decides which configured tool to use for a category:
     * 1. [preferred] — the generator the USER explicitly named in chat (the parent
     *    agent passes it via the media_tool param). Matched case-insensitively:
     *    exact value, then scheme/host-normalized, then substring.
     * 2. Otherwise the highest-preference ENABLED tool.
     * Returns the raw stored value (already normalized for @-tagging by
     * [normalizeToolForPrompt] at the call site), or null when the category has
     * no enabled tool.
     */
    fun resolve(context: Context, category: MediaCategory, preferred: String? = null): String? {
        val enabled = enabledValuesBlocking(context, category)
        if (enabled.isEmpty()) return null
        val pref = preferred?.trim()
        if (pref.isNullOrBlank()) return enabled.first()
        val normPref = normalizeForCompare(pref)
        enabled.firstOrNull { normalizeForCompare(it) == normPref }?.let { return it }
        enabled.firstOrNull { it.contains(pref, ignoreCase = true) }?.let { return it }
        return enabled.first()
    }

    /** Lowercase, scheme/host stripped, trailing slash removed — for fuzzy tool matching. */
    private fun normalizeForCompare(s: String): String =
        s.trim().lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .trimEnd('/')
}
