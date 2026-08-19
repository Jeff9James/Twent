package com.twent.features.agent

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import com.twent.features.data.ChatRepository
import com.twent.features.data.MessageStatus
import kotlinx.coroutines.*

/**
 * Slow-path executor for privileged or expensive actions that must be kept
 * out of the fast observe→act loop.
 *
 * Ported from NeuralBridge's segregated slow path pattern:
 * - close_app / list_apps / set_clipboard are ~200ms+ operations.
 * - They must not block the fast path, and failures here must not cancel
 *   the main agent loop.
 *
 * Twent equivalents here:
 * - closeApp via HOME or package-specific activity clearing.
 * - listApps for app catalog usage.
 * - setClipboard for paste workflows.
 * - deep link / intent launches that need package resolution.
 */
class SlowPathExecutor(
    private val context: Context,
    private val repository: ChatRepository,
    private val scope: CoroutineScope,
) {
    private val packageManager: PackageManager = context.packageManager

    suspend fun closeApp(packageName: String, onDone: (String) -> Unit = {}) {
        scope.launch(Dispatchers.Main) {
            try {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                val msg = "Sent $packageName to background."
                repository.addAgentMessage(msg, status = MessageStatus.WORKING)
                onDone(msg)
            } catch (e: Exception) {
                val msg = "Could not background $packageName: ${e.message}"
                repository.addAgentMessage(msg, status = MessageStatus.ERROR)
                onDone(msg)
            }
        }
    }

    suspend fun listApps(filter: String = "all"): List<AppEntry> = withContext(Dispatchers.IO) {
        val packages = packageManager.getInstalledPackages(0)
        val result = packages.mapNotNull { pkg ->
            val isSystem = pkg.applicationInfo?.let { (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0 } ?: false
            when (filter) {
                "system" -> if (!isSystem) null else pkg
                "third_party" -> if (isSystem) null else pkg
                else -> pkg
            }
        }.map { pkg ->
            AppEntry(
                packageName = pkg.packageName,
                label = pkg.applicationInfo?.loadLabel(packageManager).toString(),
                isSystem = pkg.applicationInfo?.let { (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0 } ?: false,
            )
        }
        result
    }

    suspend fun setClipboard(text: String, onDone: (Boolean) -> Unit = {}): Boolean =
        withContext(Dispatchers.Main) {
            try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("", text))
                Log.d(TAG, "clipboard set: ${text.length} chars")
                onDone(true)
                true
            } catch (e: Exception) {
                Log.e(TAG, "clipboard failed", e)
                onDone(false)
                false
            }
        }

    suspend fun launchDeepLink(
        uri: String,
        packageName: String? = null,
    ): Boolean = withContext(Dispatchers.Main) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (packageName != null) setPackage(packageName)
            }
            context.startActivity(intent)
            Log.d(TAG, "deep link launched: $uri pkg=$packageName")
            true
        } catch (e: Exception) {
            Log.e(TAG, "deep link failed: $uri", e)
            false
        }
    }

    suspend fun resolveDefaultBrowser(): String? = withContext(Dispatchers.Main) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
            packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName
        } catch (e: Exception) {
            Log.w(TAG, "default browser resolution failed", e)
            null
        }
    }

    data class AppEntry(
        val packageName: String,
        val label: String,
        val isSystem: Boolean,
    )

    companion object {
        private const val TAG = "SlowPathExecutor"
    }
}
