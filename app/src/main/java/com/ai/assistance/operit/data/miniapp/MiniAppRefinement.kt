package com.ai.assistance.operit.data.miniapp

import kotlinx.serialization.Serializable

/**
 * A single file-level edit to apply to a mini-app's source.
 *
 * - [mode] = [FileEditMode.REPLACE_FILE] + [newContent] only: overwrites the file entirely.
 * - [mode] = [FileEditMode.REPLACE_BLOCK] + [oldContent] + [newContent]: replaces
 *   the first occurrence of [oldContent] in the file with [newContent].
 * - [mode] = [FileEditMode.APPEND] + [newContent]: appends [newContent] to the end of the file.
 * - [mode] = [FileEditMode.INSERT_AFTER] + [anchor] + [newContent]: inserts [newContent]
 *   after the first occurrence of [anchor] in the file.
 * - [mode] = [FileEditMode.DELETE_BLOCK] + [oldContent]: deletes the first occurrence of
 *   [oldContent] in the file.
 *
 * For backwards compat, [isFullReplacement] is a convenience flag the manager uses
 * to bypass the surgical-edit logic — true when [mode] is [FileEditMode.REPLACE_FILE]
 * (or when [oldContent] is blank + [newContent] is non-blank, in which case it falls
 * back to REPLACE_FILE behavior).
 */
@Serializable
data class MiniAppFileEdit(
    val fileName: String,
    val mode: FileEditMode = FileEditMode.REPLACE_BLOCK,
    val oldContent: String = "",
    val anchor: String = "",
    val newContent: String = ""
) {
    /**
     * True when the edit should overwrite the entire file (no surgical match required).
     * This is true for REPLACE_FILE mode, and also as a safety net when neither
     * oldContent nor anchor is set.
     */
    val isFullReplacement: Boolean
        get() = mode == FileEditMode.REPLACE_FILE ||
            (oldContent.isBlank() && anchor.isBlank() && mode != FileEditMode.DELETE_BLOCK)
}

/**
 * Edit mode for a [MiniAppFileEdit].
 */
@Serializable
enum class FileEditMode {
    /** Replace a specific block (requires [oldContent] + [newContent]). */
    REPLACE_BLOCK,

    /** Replace the entire file content (only [newContent] required). */
    REPLACE_FILE,

    /** Append to the end of the file (only [newContent] required). */
    APPEND,

    /** Insert after a specific anchor (requires [anchor] + [newContent]). */
    INSERT_AFTER,

    /** Delete a specific block (requires [oldContent] only). */
    DELETE_BLOCK
}

/**
 * A complete refinement to apply to a mini-app via [MiniAppManager.refineMiniApp].
 *
 * - [fileEdits]: list of surgical edits to existing files. The order matters: each
 *   edit is applied to the file's current state after the previous edit on the
 *   same file.
 * - [newFiles]: completely new files to add (e.g. a new JS module, a new asset).
 * - [name], [description], [icon]: optional manifest updates.
 * - [addNativeApis] / [removeNativeApis]: native-API id sets (e.g. "LOCATION_FINE",
 *   "HEALTH_STEPS"). Auto-updates the manifest's [requiredPermissions] /
 *   [webPermissions] sets.
 * - [addAiFeaturesCsv] / [removeAiFeaturesCsv]: AI feature CSVs (e.g. "vision,tts"
 *   to add, "-tts,-stt" to remove).
 */
@Serializable
data class MiniAppRefinement(
    val fileEdits: List<MiniAppFileEdit> = emptyList(),
    val newFiles: Map<String, String> = emptyMap(),
    val name: String? = null,
    val description: String? = null,
    val icon: String? = null,
    val addNativeApis: Set<String> = emptySet(),
    val removeNativeApis: Set<String> = emptySet(),
    val addAiFeaturesCsv: String? = null,
    val removeAiFeaturesCsv: String? = null
)
