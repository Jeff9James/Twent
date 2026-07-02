package com.twent.core.tools.system

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.twent.R
import com.twent.util.AppLogger
import com.twent.data.repository.UIHierarchyManager
import kotlin.math.min

/**
 */
class AccessibilityProviderInstaller {
    companion object {
        private const val TAG = "AccessibilityProviderInstaller"
        private const val ACCESSIBILITY_PACKAGE_NAME = "com.twent.provider"

        // cacheversioninformation
        private var cachedInstalledVersion: String? = null
        private var cachedBundledVersion: String? = null
        private var cachedUpdateNeeded: Boolean? = null
        private var lastCheckTime: Long = 0
        private const val CACHE_EXPIRE_TIME = 60 * 1000 // cachevalid1

        /**
         */
        fun getBundledVersion(context: Context): String {
            if (cachedBundledVersion != null && !isCacheExpired()) {
                return cachedBundledVersion!!
            }

            try {
                val versionInfo = context.assets.open("accessibility_version.txt").use {
                    it.bufferedReader().readText().trim()
                }
                cachedBundledVersion = versionInfo
                return versionInfo
            } catch (e: Exception) {
                AppLogger.e(TAG, "getbuilt-innoneserviceversionfailed", e)
                val unknown = context.getString(R.string.accessibility_provider_unknown)
                cachedBundledVersion = unknown
                return unknown
            }
        }

        /**
         */
        fun getInstalledVersion(context: Context): String? {
            if (cachedInstalledVersion != null && !isCacheExpired()) {
                return cachedInstalledVersion
            }

            try {
                val packageManager = context.packageManager
                val packageInfo: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    packageManager.getPackageInfo(ACCESSIBILITY_PACKAGE_NAME, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    packageManager.getPackageInfo(ACCESSIBILITY_PACKAGE_NAME, 0)
                }
                cachedInstalledVersion = packageInfo.versionName
                return packageInfo.versionName
            } catch (e: PackageManager.NameNotFoundException) {
                cachedInstalledVersion = null
                return null
            } catch (e: Exception) {
                AppLogger.e(TAG, "getinstallednoneserviceversionoutwrong", e)
                cachedInstalledVersion = null
                return null
            }
        }

        /**
         */
        fun isUpdateNeeded(context: Context): Boolean {
            if (cachedUpdateNeeded != null && !isCacheExpired()) {
                return cachedUpdateNeeded!!
            }

            val installedVersion = getInstalledVersion(context)
            if (installedVersion == null) {
                cachedUpdateNeeded = false
                updateCacheTimestamp()
                return false // Not installed, no need to update
            }

            val bundledVersion = getBundledVersion(context)
            val unknown = context.getString(R.string.accessibility_provider_unknown)
            if (bundledVersion == unknown) {
                cachedUpdateNeeded = false
                updateCacheTimestamp()
                return false // Cannot determine bundled version, do not suggest update
            }

            try {
                val installed = installedVersion.split(".").map { it.toIntOrNull() ?: 0 }
                val bundled = bundledVersion.split(".").map { it.toIntOrNull() ?: 0 }

                val commonPartLength = min(installed.size, bundled.size)
                for (i in 0 until commonPartLength) {
                    if (bundled[i] > installed[i]) {
                        cachedUpdateNeeded = true
                        updateCacheTimestamp()
                        return true
                    }
                    if (bundled[i] < installed[i]) {
                        cachedUpdateNeeded = false
                        updateCacheTimestamp()
                        return false
                    }
                }

                if (bundled.size > installed.size) {
                    cachedUpdateNeeded = true
                    updateCacheTimestamp()
                    return true
                }
                
                cachedUpdateNeeded = false
                updateCacheTimestamp()
                return false
            } catch (e: Exception) {
                AppLogger.e(TAG, "noneserviceversionwhenoutwrong", e)
                cachedUpdateNeeded = false
                updateCacheTimestamp()
                return false
            }
        }

        /**
         * @deprecated No longer needed - accessibility service is now part of main app
         */
        @Deprecated("Accessibility provider is no longer a separate app")
        fun launchInstall(context: Context) {
            // No-op: Accessibility service is now integrated into main app
            clearCache()
        }

        private fun updateCacheTimestamp() {
            lastCheckTime = System.currentTimeMillis()
        }

        private fun isCacheExpired(): Boolean {
            return System.currentTimeMillis() - lastCheckTime > CACHE_EXPIRE_TIME
        }

        fun clearCache() {
            cachedInstalledVersion = null
            cachedBundledVersion = null
            cachedUpdateNeeded = null
            lastCheckTime = 0
            AppLogger.d(TAG, "noneserviceversioncachealreadyclear")
        }
    }
} 