package com.twent.util

import android.content.Context
import java.io.File

/**
 * Central path helper. All Twent data lives in the app-specific external
 * directory (`Android/data/<pkg>/files/Twent`), which requires no storage
 * permission (Google Play All Files Access policy compliance).
 *
 * Initialize once from Application.onCreate() via [init]; all accessors then
 * work without a Context parameter.
 */
object TwentPaths {

    private const val OPERIT_DIR_NAME = "Twent"
    private const val CLEAN_ON_EXIT_DIR_NAME = "cleanOnExit"
    private const val MCP_PLUGINS_DIR_NAME = "mcp_plugins"
    private const val BRIDGE_DIR_NAME = "bridge"
    private const val EXPORTS_DIR_NAME = "exports"
    private const val WORKSPACE_DIR_NAME = "workspace"
    private const val TEST_DIR_NAME = "test"

    // Legacy public-storage location used by old builds; only referenced by
    // the one-time migration in [LegacyStorageMigrator].
    const val LEGACY_PUBLIC_ROOT = "/sdcard/Download/Twent"

    const val SHERPA_NCNN_MODELS_DIR_NAME = ".sherpa_ncnn_models"
    const val VECTOR_INDEX_DIR_NAME = ".vector_index"

    const val IMAGE_POOL_DIR_NAME = "image_pool"
    const val MEDIA_POOL_DIR_NAME = "media_pool"
    const val SKILL_REPO_ZIP_POOL_DIR_NAME = "skill_repo_zip_pool"

    @Volatile
    private var appExternalFilesDir: File? = null

    /** Call once from Application.onCreate(). Safe to call again. */
    fun init(context: Context) {
        val appContext = context.applicationContext
        if (appExternalFilesDir == null) {
            synchronized(this) {
                if (appExternalFilesDir == null) {
                    appExternalFilesDir = appContext.getExternalFilesDir(null)
                        ?: File(appContext.filesDir, "external")
                }
            }
        }
    }

    /** Root of all Twent data: <external-files>/Twent */
    fun baseDir(): File {
        val ext = appExternalFilesDir
            ?: throw IllegalStateException("TwentPaths.init(context) not called")
        return ensureDir(File(ext, OPERIT_DIR_NAME))
    }

    fun downloadsDir(): File {
        return baseDir()
    }

    fun twentRootDir(): File {
        return baseDir()
    }

    fun cleanOnExitDir(): File {
        return ensureDir(File(twentRootDir(), CLEAN_ON_EXIT_DIR_NAME))
    }

    fun mcpPluginsDir(): File {
        return ensureDir(File(twentRootDir(), MCP_PLUGINS_DIR_NAME))
    }

    fun bridgeDir(): File {
        return ensureDir(File(twentRootDir(), BRIDGE_DIR_NAME))
    }

    fun exportsDir(): File {
        return ensureDir(File(twentRootDir(), EXPORTS_DIR_NAME))
    }

    fun workspaceDir(): File {
        return ensureDir(File(twentRootDir(), WORKSPACE_DIR_NAME))
    }

    fun testDir(): File {
        return ensureDir(File(twentRootDir(), TEST_DIR_NAME))
    }

    fun sherpaNcnnModelsDir(context: Context): File {
        return ensureDir(File(context.filesDir, SHERPA_NCNN_MODELS_DIR_NAME))
    }

    fun vectorIndexDir(context: Context): File {
        return ensureDir(File(context.filesDir, VECTOR_INDEX_DIR_NAME))
    }

    fun imagePoolDir(baseDir: File): File {
        return ensureDir(File(baseDir, IMAGE_POOL_DIR_NAME))
    }

    fun mediaPoolDir(baseDir: File): File {
        return ensureDir(File(baseDir, MEDIA_POOL_DIR_NAME))
    }

    fun skillRepoZipPoolDir(baseDir: File): File {
        return ensureDir(File(baseDir, SKILL_REPO_ZIP_POOL_DIR_NAME))
    }

    fun rawSnapshotExcludedFilesTopLevelDirNames(): Set<String> {
        return setOf(
            SHERPA_NCNN_MODELS_DIR_NAME,
            VECTOR_INDEX_DIR_NAME,
            IMAGE_POOL_DIR_NAME,
            MEDIA_POOL_DIR_NAME,
            SKILL_REPO_ZIP_POOL_DIR_NAME
        )
    }

    // ------------------------------------------------------------------
    // String-path variants. Previously these pointed at /sdcard/Download;
    // they now resolve inside the app-specific dir so every consumer keeps
    // working unchanged.
    // ------------------------------------------------------------------

    fun twentRootPathSdcard(): String {
        return baseDir().absolutePath
    }

    fun cleanOnExitPathSdcard(): String {
        return cleanOnExitDir().absolutePath
    }

    fun bridgePathSdcard(): String {
        return bridgeDir().absolutePath
    }

    fun exportsPathSdcard(): String {
        return exportsDir().absolutePath
    }

    fun workspacePathSdcard(chatId: String): String {
        return File(workspaceDir(), chatId).absolutePath
    }

    fun testPathSdcard(): String {
        return testDir().absolutePath
    }

    private fun ensureDir(dir: File): File {
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }
}
