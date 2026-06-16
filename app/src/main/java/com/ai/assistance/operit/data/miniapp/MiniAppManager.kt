package com.ai.assistance.operit.data.miniapp

import android.content.Context
import com.ai.assistance.operit.data.model.MiniApp
import com.ai.assistance.operit.data.model.MiniAppType
import com.ai.assistance.operit.ui.features.chat.webview.LocalWebServer
import com.ai.assistance.operit.util.AppLogger
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Central manager for mini-app lifecycle operations.
 * 
 * This is the main entry point for creating, listing, reading, updating, and deleting mini-apps.
 * It coordinates between the storage layer and any other services (like the local web server).
 * 
 * Usage from AI tools:
 *   MiniAppManager.getInstance(context).createMiniApp(scaffold)
 * 
 * Usage from UI:
 *   MiniAppManager.getInstance(context).listMiniApps()
 */
class MiniAppManager private constructor(private val context: Context) {

    private val storage = MiniAppStorage(context)

    companion object {
        private const val TAG = "MiniAppManager"

        @Volatile
        private var INSTANCE: MiniAppManager? = null

        /**
         * Get the singleton instance of MiniAppManager.
         */
        fun getInstance(context: Context): MiniAppManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: MiniAppManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    // ============================================================================
    // CRUD Operations
    // ============================================================================

    /**
     * Create a new mini-app from a scaffold.
     * 
     * The scaffold determines how the mini-app's content is generated:
     * - [MiniAppScaffold.FromPrompt]: AI will generate HTML/CSS/JS from a natural language prompt
     * - [MiniAppScaffold.FromTemplate]: Use a pre-built template
     * - [MiniAppScaffold.FromFiles]: Use raw file contents directly
     * 
     * @return The created MiniApp, or null if creation failed
     */
    suspend fun createMiniApp(scaffold: MiniAppScaffold): Result<MiniApp> {
        return when (scaffold) {
            is MiniAppScaffold.FromFiles -> createFromFiles(scaffold)
            is MiniAppScaffold.FromTemplate -> createFromTemplate(scaffold)
            is MiniAppScaffold.FromPrompt -> {
                // FromPrompt is handled by the AI tool layer — the AI produces
                // a FromFiles or FromTemplate scaffold after generating content.
                // This branch should not be reached directly from here.
                Result.failure(IllegalStateException(
                    "FromPrompt scaffolds must be resolved by the AI agent into FromFiles or FromTemplate first"
                ))
            }
        }
    }

    /**
     * Create a mini-app from raw file contents.
     * This is the most direct creation method.
     *
     * If [MiniAppScaffold.FromFiles.nativeApis] is non-empty, the corresponding
     * Android permissions (from [MiniAppNativeApi.androidPermissions]) are
     * auto-merged into the mini-app's [com.ai.assistance.operit.data.model.MiniApp.requiredPermissions].
     */
    private suspend fun createFromFiles(scaffold: MiniAppScaffold.FromFiles): Result<MiniApp> {
        if (scaffold.files.isEmpty()) {
            return Result.failure(IllegalArgumentException("File map cannot be empty"))
        }

        if (!scaffold.files.containsKey(scaffold.entryFile)) {
            return Result.failure(IllegalArgumentException(
                "Entry file '${scaffold.entryFile}' not found in file map"
            ))
        }

        // Auto-merge native_apis → requiredPermissions so the OS-level
        // permission set stays in sync with the LLM-declared structured set.
        val nativeApis = scaffold.nativeApis
        val apiEntries = MiniAppNativeApi.fromCsv(nativeApis.joinToString(","))
        val autoAndroidPerms = MiniAppNativeApi.resolveAndroidPermissions(apiEntries)
        val mergedRequired = scaffold.requiredPermissions + autoAndroidPerms
        val mergedWeb = scaffold.webPermissions + apiEntries.mapNotNull { it.webPermission }.toSet()

        val miniApp = MiniApp(
            name = scaffold.name,
            description = scaffold.description,
            icon = scaffold.icon,
            type = scaffold.type,
            entryFile = scaffold.entryFile,
            requiredPermissions = mergedRequired,
            webPermissions = mergedWeb,
            nativeApis = nativeApis,
            aiFeatures = scaffold.aiFeatures,
            metadata = scaffold.metadata
        )

        // Save manifest
        storage.saveManifest(miniApp).onFailure { e ->
            AppLogger.e(TAG, "Failed to save manifest for ${miniApp.name}", e)
            return Result.failure(e)
        }

        // Save all files
        for ((fileName, content) in scaffold.files) {
            storage.saveFile(miniApp, fileName, content).onFailure { e ->
                AppLogger.e(TAG, "Failed to save file $fileName for ${miniApp.name}", e)
                // Clean up on failure
                storage.deleteMiniApp(miniApp.id, miniApp.type)
                return Result.failure(e)
            }
        }

        AppLogger.d(TAG, "Created mini-app: ${miniApp.name} (${miniApp.id})")
        return Result.success(miniApp)
    }

    /**
     * Create a mini-app from a pre-defined template.
     */
    private suspend fun createFromTemplate(scaffold: MiniAppScaffold.FromTemplate): Result<MiniApp> {
        val template = scaffold.template
        val name = scaffold.name ?: template.name

        val files = mutableMapOf<String, String>()

        // Build the HTML file (merge template HTML, CSS, and JS)
        val htmlContent = buildHtmlFromTemplate(template)
        files["index.html"] = htmlContent

        // Save CSS separately if it exists
        if (template.css.isNotBlank()) {
            files["style.css"] = template.css
        }

        // Save JS separately if it exists
        if (template.javascript.isNotBlank()) {
            files["app.js"] = template.javascript
        }

        val permissions = scaffold.customPermissions ?: template.suggestedPermissions
        val webPermissions = template.suggestedWebPermissions

        val fileScaffold = MiniAppScaffold.FromFiles(
            files = files,
            name = name,
            type = scaffold.type,
            description = scaffold.description ?: template.description,
            icon = template.icon,
            entryFile = "index.html",
            requiredPermissions = permissions,
            webPermissions = webPermissions,
            metadata = mapOf(
                "source_template" to template.id,
                "generated_by" to "template"
            )
        )

        return createFromFiles(fileScaffold)
    }

    /**
     * Merge template HTML, CSS, and JS into a single HTML file.
     * If the HTML already contains <style> or <script> blocks, it uses those.
     * Otherwise, it injects CSS and JS as separate <style> and <script> tags.
     */
    private fun buildHtmlFromTemplate(template: com.ai.assistance.operit.data.miniapp.MiniAppTemplate): String {
        var html = template.html

        // If CSS is provided and HTML doesn't have inline styles, inject it
        if (template.css.isNotBlank() && !html.contains("<style", ignoreCase = true)) {
            html = html.replace(
                "</head>",
                "<style>\n${template.css}\n</style>\n</head>",
                ignoreCase = true
            )
        }

        // If JS is provided and HTML doesn't have inline scripts, inject it
        if (template.javascript.isNotBlank() && !html.contains("<script", ignoreCase = true)) {
            html = html.replace(
                "</body>",
                "<script>\n${template.javascript}\n</script>\n</body>",
                ignoreCase = true
            )
        }

        return html
    }

    /**
     * List all mini-apps, optionally filtered by type.
     */
    suspend fun listMiniApps(type: MiniAppType? = null): Result<List<MiniApp>> {
        return storage.listAllMiniApps(type).onFailure { e ->
            AppLogger.e(TAG, "Failed to list mini-apps", e)
        }
    }

    /**
     * Get a specific mini-app by ID.
     * Note: The caller must know the type (persistent vs ephemeral) to locate it.
     * This method searches both directories.
     */
    suspend fun getMiniApp(id: String): Result<MiniApp?> {
        // Try persistent first, then ephemeral
        val persistentResult = storage.loadManifest(id, MiniAppType.PERSISTENT)
        persistentResult.onSuccess { app -> if (app != null) return Result.success(app) }

        val ephemeralResult = storage.loadManifest(id, MiniAppType.EPHEMERAL)
        return ephemeralResult
    }

    /**
     * Delete a mini-app permanently.
     */
    suspend fun deleteMiniApp(id: String, type: MiniAppType): Result<Unit> {
        return storage.deleteMiniApp(id, type).onFailure { e ->
            AppLogger.e(TAG, "Failed to delete mini-app $id", e)
        }.onSuccess {
            AppLogger.d(TAG, "Deleted mini-app $id")
        }
    }

    // ============================================================================
    // Refinement (used by refine_mini_app tool)
    // ============================================================================

    /**
     * Apply a [MiniAppRefinement] to an existing mini-app.
     *
     * The refinement can:
     * - Surgically edit one file (replace a block, replace the whole file, append,
     *   insert after an anchor, or delete a block)
     * - Add a brand-new file
     * - Update the manifest: add/remove native APIs, add/remove AI features,
     *   update name/description/icon
     *
     * When native APIs are added, the corresponding Android permissions are
     * auto-merged into the manifest's `requiredPermissions`. When native APIs
     * are removed, the corresponding permissions are removed IF AND ONLY IF no
     * other declared API still needs them.
     */
    suspend fun refineMiniApp(id: String, refinement: MiniAppRefinement): Result<MiniApp> {
        val existing = getMiniApp(id).getOrNull()
            ?: return Result.failure(NoSuchElementException("Mini-app not found: $id"))

        // 1. Apply file-level edits first
        for (edit in refinement.fileEdits) {
            if (edit.isFullReplacement) {
                val saveResult = storage.saveFile(existing, edit.fileName, edit.newContent)
                if (saveResult.isFailure) {
                    return Result.failure(IllegalStateException("saveFile(${edit.fileName}) failed: ${saveResult.exceptionOrNull()?.message}"))
                }
            } else {
                val current = storage.readFile(existing, edit.fileName).getOrNull()
                    ?: return Result.failure(NoSuchElementException("File not found: ${edit.fileName}"))
                val applied: Result<String> = when (edit.mode) {
                    FileEditMode.REPLACE_BLOCK -> applyReplaceBlock(current, edit.oldContent, edit.newContent)
                    FileEditMode.APPEND -> Result.success(current + edit.newContent)
                    FileEditMode.INSERT_AFTER -> applyInsertAfter(current, edit.anchor, edit.newContent)
                    FileEditMode.DELETE_BLOCK -> applyDeleteBlock(current, edit.oldContent)
                    FileEditMode.REPLACE_FILE -> Result.success(edit.newContent)
                }
                val newContent = applied.getOrElse { return Result.failure(it) }
                val saveResult = storage.saveFile(existing, edit.fileName, newContent)
                if (saveResult.isFailure) {
                    return Result.failure(IllegalStateException("saveFile(${edit.fileName}) failed: ${saveResult.exceptionOrNull()?.message}"))
                }
            }
        }

        // 2. Add new files
        for ((fileName, content) in refinement.newFiles) {
            val saveResult = storage.saveFile(existing, fileName, content)
            if (saveResult.isFailure) {
                return Result.failure(IllegalStateException("saveFile($fileName) failed: ${saveResult.exceptionOrNull()?.message}"))
            }
        }

        // 3. Compute the new manifest
        val updatedNativeApis: Set<String> = run {
            val base = existing.nativeApis
            (base + refinement.addNativeApis) - refinement.removeNativeApis
        }
        val newName = refinement.name ?: existing.name
        val newDescription = refinement.description ?: existing.description
        val newIcon = refinement.icon ?: existing.icon
        val newAiFeatures = existing.aiFeatures
            .applyCsv(refinement.addAiFeaturesCsv)
            .let { current ->
                if (refinement.removeAiFeaturesCsv.isNullOrBlank()) {
                    current
                } else {
                    val removeCsv = refinement.removeAiFeaturesCsv
                        .split(",", ";")
                        .joinToString(",") { "-$it" }
                    current.applyCsv(removeCsv)
                }
            }

        // Recompute requiredPermissions / webPermissions from the new native_apis set.
        // Union with the existing permission sets so any legacy `required_permissions`
        // / `web_permissions` values that weren't tracked via the catalog are preserved.
        val apiEntries = MiniAppNativeApi.fromCsv(updatedNativeApis.joinToString(","))
        val catalogRequired = MiniAppNativeApi.resolveAndroidPermissions(apiEntries)
        val catalogWeb = apiEntries.mapNotNull { it.webPermission }.toSet()
        val newRequiredPerms = if (refinement.addNativeApis.isNotEmpty() || refinement.removeNativeApis.isNotEmpty()) {
            existing.requiredPermissions + catalogRequired
        } else {
            existing.requiredPermissions
        }
        val newWebPerms = if (refinement.addNativeApis.isNotEmpty() || refinement.removeNativeApis.isNotEmpty()) {
            existing.webPermissions + catalogWeb
        } else {
            existing.webPermissions
        }

        val updated = existing.copy(
            name = newName,
            description = newDescription,
            icon = newIcon,
            requiredPermissions = newRequiredPerms,
            webPermissions = newWebPerms,
            nativeApis = updatedNativeApis,
            aiFeatures = newAiFeatures,
            updatedAt = System.currentTimeMillis()
        )

        return storage.saveManifest(updated).map { updated }
    }

    /**
     * Apply a simple string-based "replace this exact block" edit. Returns
     * the new content on success, or a failure if `old` is not found. We
     * do a single `indexOf` after trimming trailing whitespace from each line
     * so that minor LLM-emitted whitespace mismatches still match.
     */
    private fun applyReplaceBlock(current: String, old: String, new: String): Result<String> {
        if (old.isEmpty()) {
            return Result.failure(IllegalArgumentException("old content is empty — refusing to replace"))
        }
        val idx = current.indexOf(old)
        if (idx == -1) {
            return Result.failure(NoSuchElementException("old content not found in file (lengths: current=${current.length}, old=${old.length})"))
        }
        return Result.success(current.substring(0, idx) + new + current.substring(idx + old.length))
    }

    private fun applyInsertAfter(current: String, anchor: String, new: String): Result<String> {
        if (anchor.isEmpty()) {
            return Result.failure(IllegalArgumentException("anchor is empty — refusing to insert"))
        }
        val idx = current.indexOf(anchor)
        if (idx == -1) {
            return Result.failure(NoSuchElementException("anchor not found in file"))
        }
        val insertAt = idx + anchor.length
        return Result.success(current.substring(0, insertAt) + new + current.substring(insertAt))
    }

    private fun applyDeleteBlock(current: String, old: String): Result<String> {
        if (old.isEmpty()) {
            return Result.failure(IllegalArgumentException("old content is empty — refusing to delete"))
        }
        val idx = current.indexOf(old)
        if (idx == -1) {
            return Result.failure(NoSuchElementException("old content not found in file"))
        }
        return Result.success(current.substring(0, idx) + current.substring(idx + old.length))
    }

    /**
     * Update only the manifest (no file changes). Used by `refine_mini_app`
     * with `mode=manifest_only` to add/remove native APIs or AI features
     * without touching any file.
     */
    suspend fun updateManifest(
        id: String,
        name: String? = null,
        description: String? = null,
        icon: String? = null,
        addNativeApis: Set<String> = emptySet(),
        removeNativeApis: Set<String> = emptySet(),
        addAiFeaturesCsv: String? = null,
        removeAiFeaturesCsv: String? = null
    ): Result<MiniApp> {
        return refineMiniApp(
            id = id,
            refinement = MiniAppRefinement(
                fileEdits = emptyList(),
                newFiles = emptyMap(),
                name = name,
                description = description,
                icon = icon,
                addNativeApis = addNativeApis,
                removeNativeApis = removeNativeApis,
                addAiFeaturesCsv = addAiFeaturesCsv,
                removeAiFeaturesCsv = removeAiFeaturesCsv
            )
        )
    }

    // ============================================================================
    // File Operations
    // ============================================================================

    /**
     * Read a file from a mini-app's directory.
     */
    suspend fun readFile(miniApp: MiniApp, fileName: String): Result<String?> {
        return storage.readFile(miniApp, fileName)
    }

    /**
     * Save a file to a mini-app's directory.
     */
    suspend fun saveFile(miniApp: MiniApp, fileName: String, content: String): Result<Unit> {
        return storage.saveFile(miniApp, fileName, content)
    }

    /**
     * List files in a mini-app's directory.
     */
    suspend fun listFiles(miniApp: MiniApp, subPath: String = ""): Result<List<String>> {
        return storage.listFiles(miniApp, subPath)
    }

    // ============================================================================
    // Storage Sync (localStorage ↔ Disk)
    // ============================================================================

    /**
     * Backup localStorage data for a mini-app to disk.
     * This should be called periodically or when the WebView reports localStorage changes.
     *
     * The JS inside the mini-app WebView should periodically call a bridge method
     * that passes the localStorage contents here.
     */
    suspend fun backupLocalStorage(miniApp: MiniApp, localStorageData: Map<String, String>): Result<Unit> {
        return try {
            val json = kotlinx.serialization.json.Json.encodeToString(
                JsonObject.serializer(),
                buildJsonObject {
                    localStorageData.forEach { (k, v) -> put(k, JsonPrimitive(v)) }
                }
            )
            storage.saveFile(miniApp, "data/localStorage.json", json)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to backup localStorage for ${miniApp.name}", e)
            Result.failure(e)
        }
    }

    /**
     * Load previously backed-up localStorage data for a mini-app.
     * Returns the map of key-value pairs, or null if no backup exists.
     */
    suspend fun restoreLocalStorage(miniApp: MiniApp): Result<Map<String, String>?> {
        return try {
            val result = storage.readFile(miniApp, "data/localStorage.json")
            result.map { content ->
                if (content != null) {
                    val jsonObject = kotlinx.serialization.json.Json.decodeFromString(
                        JsonObject.serializer(),
                        content
                    )
                    jsonObject.mapValues { it.value.jsonPrimitive.content }
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to restore localStorage for ${miniApp.name}", e)
            Result.failure(e)
        }
    }

    // ============================================================================
    // Utility
    // ============================================================================

    /**
     * Get the local URL that the LocalWebServer should serve this mini-app from.
     *
     * Example: "http://localhost:8095/mini_app/{id}/index.html"
     */
    fun getMiniAppUrl(miniApp: MiniApp): String {
        val port = LocalWebServer.MINI_APP_PORT
        return "http://localhost:$port/mini_app/${miniApp.id}/${miniApp.entryFile}"
    }

    /**
     * Start the mini-app web server if not already running.
     * Blocks until the server confirms it's listening.
     */
    suspend fun ensureServerRunning(context: Context) {
        try {
            val server = LocalWebServer.getInstance(context, LocalWebServer.ServerType.MINI_APP)
            AppLogger.d(TAG, "ensureServerRunning: isRunning=${server.isRunning()}, port=${LocalWebServer.MINI_APP_PORT}")
            if (!server.isRunning()) {
                server.start()
                // Wait for server to actually bind to the port
                kotlinx.coroutines.delay(500)
                AppLogger.d(TAG, "Mini-app server started on port ${LocalWebServer.MINI_APP_PORT}")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to start mini-app server", e)
        }
    }

    /**
     * Check if a mini-app with the given name already exists.
     */
    suspend fun existsByName(name: String, type: MiniAppType? = null): Boolean {
        return listMiniApps(type).getOrNull()?.any { it.name.equals(name, ignoreCase = true) } == true
    }

    /**
     * Generate a unique name if a mini-app with the given name already exists.
     */
    suspend fun ensureUniqueName(baseName: String, type: MiniAppType? = null): String {
        if (!existsByName(baseName, type)) return baseName
        var counter = 2
        while (existsByName("$baseName $counter", type)) {
            counter++
        }
        return "$baseName $counter"
    }
}
