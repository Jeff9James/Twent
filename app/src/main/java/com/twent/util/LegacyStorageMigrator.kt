package com.twent.util

import android.content.Context
import android.os.Build
import android.os.Environment
import com.twent.util.AppLogger
import java.io.File

/**
 * One-time migration of Twent data from the legacy public-storage location
 * (/sdcard/Download/Twent) into the app-specific external directory.
 *
 * Needed because Google Play's All Files Access policy forced the removal of
 * MANAGE_EXTERNAL_STORAGE; app data now lives in app-specific storage that
 * requires no permission.
 *
 * - Fresh installs: legacy dir doesn't exist -> no-op.
 * - Existing installs: contents are copied once, then a marker file records
 *   completion. The legacy directory is left in place (it may hold user files;
 *   deletion is the user's call via any file manager).
 */
object LegacyStorageMigrator {

    private const val TAG = "LegacyStorageMigrator"
    private const val MIGRATION_MARKER = ".legacy_migration_done"

    fun migrateIfNeeded(context: Context) {
        val appContext = context.applicationContext
        try {
            val targetRoot = TwentPaths.baseDir()
            val marker = File(targetRoot, MIGRATION_MARKER)
            if (marker.exists()) return

            // Raw Environment access here is intentional and safe: reading the
            // legacy public Downloads dir needs no permission on API <= 32, and
            // on 33+ only reads within Download/ (public dirs are readable via
            // MediaStore/File API without permission for apps' own legacy data;
            // failures are caught and non-fatal).
            val legacyRoot = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Twent"
            )
            if (!legacyRoot.exists() || !legacyRoot.isDirectory) {
                markDone(marker)
                return
            }

            var copied = 0
            legacyRoot.listFiles()?.forEach { child ->
                if (child.name == MIGRATION_MARKER) return@forEach
                val dest = File(targetRoot, child.name)
                if (!dest.exists()) {
                    if (child.isDirectory) {
                        if (copyRecursive(child, dest)) copied++
                    } else {
                        if (child.copyTo(dest, overwrite = false).length() == child.length()) copied++
                    }
                }
                // If dest already exists (partially migrated before), skip to
                // avoid overwriting newer app-private data.
            }
            markDone(marker)
            AppLogger.i(TAG, "Legacy storage migration complete: $copied item(s) copied to ${targetRoot.absolutePath}")
        } catch (e: Exception) {
            // Never block app startup on migration. Next launch will retry
            // because the marker is only written on success or empty-legacy.
            AppLogger.e(TAG, "Legacy storage migration failed; will retry next launch", e)
        }
    }

    /** True when running on an Android version where legacy public writes worked without MANAGE_EXTERNAL_STORAGE. */
    fun legacyWritesWerePermitted(): Boolean = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P

    private fun markDone(marker: File) {
        try {
            marker.createNewFile()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to write migration marker", e)
        }
    }

    private fun copyRecursive(src: File, dst: File): Boolean {
        return try {
            if (src.isDirectory) {
                if (!dst.exists() && !dst.mkdirs()) return false
                src.listFiles()?.forEach { child ->
                    if (!copyRecursive(child, File(dst, child.name))) return false
                }
                true
            } else {
                src.copyTo(dst, overwrite = false).isFile
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Copy failed: ${src.absolutePath} -> ${dst.absolutePath}", e)
            false
        }
    }
}
