package com.twent.core.agent.v2.perception

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Tappy-inspired app catalog for the overlay AI agent.
 * Provides compact app list for LLM prompt and @-mention pre-launch.
 */
class AppCatalog(private val context: Context) {

    private data class CatalogEntry(
        val packageName: String,
        val mentionToken: String,
        val label: String
    )

    private val catalog = listOf(
        CatalogEntry("com.spotify.music", "spotify", "Spotify"),
        CatalogEntry("com.whatsapp", "whatsapp", "WhatsApp"),
        CatalogEntry("com.google.android.gm", "gmail", "Gmail"),
        CatalogEntry("com.google.android.apps.maps", "maps", "Google Maps"),
        CatalogEntry("com.google.android.youtube", "youtube", "YouTube"),
        CatalogEntry("com.instagram.android", "instagram", "Instagram"),
        CatalogEntry("com.twitter.android", "twitter", "Twitter"),
        CatalogEntry("com.facebook.katana", "facebook", "Facebook"),
        CatalogEntry("com.spotify.music", "spotify", "Spotify"),
        CatalogEntry("com.android.chrome", "chrome", "Chrome"),
        CatalogEntry("org.mozilla.firefox", "firefox", "Firefox"),
        CatalogEntry("com.android.settings", "settings", "Settings"),
        CatalogEntry("com.android.camera", "camera", "Camera"),
        CatalogEntry("com.android.calculator2", "calculator", "Calculator"),
        CatalogEntry("com.android.calendar", "calendar", "Calendar")
    )

    private val catalogByToken = catalog.associateBy { it.mentionToken.lowercase() }

    fun generateCatalogString(): String {
        return catalog.joinToString("\n") { entry ->
            "  ${entry.label} — ${entry.packageName}"
        }
    }

    fun resolveMention(token: String): String? {
        val clean = token.removePrefix("@").lowercase()
        return catalogByToken[clean]?.packageName
            ?: catalog.firstOrNull {
                it.label.equals(clean, ignoreCase = true) ||
                it.packageName.equals(clean, ignoreCase = true)
            }?.packageName
    }

    fun preLaunchApp(mentionToken: String): Boolean {
        val pkg = resolveMention(mentionToken) ?: return false
        return try {
            val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            } else false
        } catch (e: Exception) { false }
    }

    fun extractMentions(text: String): List<String> {
        return Regex("@(\\w+)").findAll(text).map { it.groupValues[1] }.toList()
    }
}
