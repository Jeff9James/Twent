package com.ai.assistance.operit.data.model

import com.ai.assistance.operit.data.miniapp.MiniAppAiFeatures
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Represents a mini-app that can be created by the AI agent or user.
 * Mini-apps are HTML/CSS/JS applications stored in the app's files directory
 * and served via the local web server inside a WebView.
 *
 * ## Permission model
 *
 * - [requiredPermissions] / [webPermissions] are the **legacy** Android + WebView
 *   permission sets. They are kept for backward compat with the original
 *   `create_mini_app` tool and with mini-apps created before native APIs were
 *   first-class.
 * - [nativeApis] is the **canonical, structured** list of native APIs the
 *   mini-app can call. The LLM agent declares this via the `native_apis`
 *   parameter on `create_mini_app` and `refine_mini_app`. Each id maps to a
 *   [com.ai.assistance.operit.data.miniapp.MiniAppNativeApi] entry.
 * - [aiFeatures] is the structured list of AI features the mini-app uses
 *   (text_gen, vision, tts, stt). Declared via the `ai_*` booleans on
 *   `create_mini_app` / `refine_mini_app`.
 *
 * When the AI agent creates a mini-app with `native_apis=[...]`, the system
 * auto-populates [requiredPermissions] and [webPermissions] from the catalog.
 * When it refines a mini-app to add/remove APIs, both [nativeApis] AND the
 * underlying permission sets are updated in sync.
 */
@Serializable
data class MiniApp(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String? = null,
    val icon: String? = null, // Emoji or base64 icon string
    val type: MiniAppType = MiniAppType.PERSISTENT,
    val entryFile: String = "index.html",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /**
     * Legacy Android permission constants (e.g. "android.permission.CAMERA").
     * Auto-derived from [nativeApis] when the AI agent declares native APIs,
     * but can also be set directly for backward compat with the original
     * `create_mini_app` tool which used a `required_permissions` CSV param.
     */
    val requiredPermissions: Set<String> = emptySet(),
    /**
     * Legacy WebView/web permission names (e.g. "camera", "microphone",
     * "geolocation"). Auto-derived from [nativeApis] for entries that have a
     * web-side mapping.
     */
    val webPermissions: Set<String> = emptySet(),
    /**
     * Structured list of native Android APIs the mini-app can use. Each value
     * is a `MiniAppNativeApi.id` (e.g. "LOCATION_FINE", "HEALTH_STEPS",
     * "BATTERY", "NOTIFICATIONS").
     */
    val nativeApis: Set<String> = emptySet(),
    /**
     * AI features the mini-app uses. Auto-routed to the user's configured
     * LLM/provider/key — the AI agent does NOT pass any LLM config when
     * creating a mini-app.
     */
    val aiFeatures: MiniAppAiFeatures = MiniAppAiFeatures.DEFAULT,
    val metadata: Map<String, String> = emptyMap() // AI prompt, tags, generation info, etc.
)

/**
 * The type of a mini-app, determining its lifecycle.
 */
@Serializable
enum class MiniAppType {
    /** Temporary; may be cleared on app restart or storage cleanup */
    EPHEMERAL,
    /** Permanently stored until explicitly deleted by the user */
    PERSISTENT
}

/**
 * Represents a permission that a mini-app may require.
 * Used for documentation, UI hints, and permission checking.
 *
 * NOTE: This is the LEGACY enum. New code should use
 * [com.ai.assistance.operit.data.miniapp.MiniAppNativeApi] for the
 * structured, LLM-facing API catalog. The enum is kept for backward
 * compat with anything that referenced it before the native-api refactor.
 */
@Serializable
enum class MiniAppPermission(
    val androidPermission: String?,
    val webPermission: String?,
    val displayName: String,
    val description: String
) {
    CAMERA(
        androidPermission = "CAMERA",
        webPermission = "camera",
        displayName = "Camera",
        description = "Access the device camera for photos and video"
    ),
    MICROPHONE(
        androidPermission = "RECORD_AUDIO",
        webPermission = "microphone",
        displayName = "Microphone",
        description = "Record audio from the device microphone"
    ),
    LOCATION(
        androidPermission = "ACCESS_FINE_LOCATION",
        webPermission = "geolocation",
        displayName = "Location",
        description = "Access the device's GPS location"
    ),
    NOTIFICATIONS(
        androidPermission = "POST_NOTIFICATIONS",
        webPermission = "notifications",
        displayName = "Notifications",
        description = "Show system notifications"
    ),
    CONTACTS(
        androidPermission = "READ_CONTACTS",
        webPermission = null,
        displayName = "Contacts",
        description = "Read device contacts"
    ),
    PHONE(
        androidPermission = "READ_PHONE_STATE",
        webPermission = null,
        displayName = "Phone",
        description = "Access phone state and call logs"
    ),
    STORAGE(
        androidPermission = "READ_EXTERNAL_STORAGE",
        webPermission = null,
        displayName = "Storage",
        description = "Read from device storage"
    )
}
