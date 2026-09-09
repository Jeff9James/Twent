package com.twent.core.tools.system

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.twent.util.AppLogger
import rikka.shizuku.Shizuku

internal data class ShizukuConnectionInfo(val uid: Int, val binder: IBinder)

/**
 * Shizuku authorization helper: connection resolution, permission
 * check/request, and binder lifecycle tracking.
 *
 * Uses ONLY the Shizuku path (dev.rikka.shizuku API). SUI is deliberately
 * not supported anywhere in this file.
 *
 * Ported from the Operit pattern (AASwordman/Operit ShizukuAuthorizer):
 * resolve via pingBinder/getBinder/getUid with uid 0/2000 gating, permission
 * via checkSelfPermission/requestPermission, sticky binder listeners.
 */
class ShizukuAuthorizer {
    companion object {
        private const val TAG = "ShizukuAuthorizer"
        private const val SHIZUKU_PACKAGE_NAME = "moe.shizuku.privileged.api"
        private val mainHandler = Handler(Looper.getMainLooper())

        private var binderReceivedListenerRegistered = false
        private var permissionRequestListenerRegistered = false

        private var isServiceAvailable = false
        private var cachedConnection: ShizukuConnectionInfo? = null

        private var lastServiceErrorMessage = ""
        private var lastPermissionErrorMessage = ""

        private val stateChangeListeners = mutableListOf<() -> Unit>()

        fun addStateChangeListener(listener: () -> Unit) {
            synchronized(stateChangeListeners) {
                if (!stateChangeListeners.contains(listener)) {
                    stateChangeListeners.add(listener)
                }
            }
        }

        fun removeStateChangeListener(listener: () -> Unit) {
            synchronized(stateChangeListeners) { stateChangeListeners.remove(listener) }
        }

        private fun notifyStateChanged() {
            mainHandler.post {
                synchronized(stateChangeListeners) {
                    AppLogger.d(
                            TAG,
                            "Notifying ${stateChangeListeners.size} listeners about state change"
                    )
                    stateChangeListeners.forEach { it.invoke() }
                }
            }
        }

        /**
         * Whether the Shizuku manager app is installed.
         */
        fun isShizukuInstalled(context: Context): Boolean {
            return try {
                val packageInfo = context.packageManager.getPackageInfo(SHIZUKU_PACKAGE_NAME, 0)
                AppLogger.i(TAG, "Shizuku installed, version: ${packageInfo.versionName}")
                true
            } catch (e: PackageManager.NameNotFoundException) {
                AppLogger.i(TAG, "Shizuku app not installed")
                false
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error checking Shizuku install state", e)
                false
            }
        }

        fun getServiceErrorMessage(): String = lastServiceErrorMessage

        fun getPermissionErrorMessage(): String = lastPermissionErrorMessage

        private fun cacheConnection(uid: Int, binder: IBinder): ShizukuConnectionInfo {
            val connection = ShizukuConnectionInfo(uid, binder)
            cachedConnection = connection
            isServiceAvailable = true
            lastServiceErrorMessage = ""
            return connection
        }

        private fun clearConnection(errorMessage: String) {
            cachedConnection = null
            isServiceAvailable = false
            lastServiceErrorMessage = errorMessage
        }

        private fun getCachedConnection(): ShizukuConnectionInfo? {
            val connection = cachedConnection ?: return null
            if (!connection.binder.isBinderAlive) {
                clearConnection("Shizuku binder is not alive")
                return null
            }
            lastServiceErrorMessage = ""
            return connection
        }

        private fun isAllowedShizukuUid(uid: Int): Boolean {
            return uid == 0 || uid == 2000
        }

        internal fun getOrResolveShizukuConnection(): ShizukuConnectionInfo? {
            getCachedConnection()?.let { return it }

            try {
                val pingSucceeded =
                        try {
                            Shizuku.pingBinder()
                        } catch (e: Exception) {
                            AppLogger.e(TAG, "Shizuku pingBinder check failed", e)
                            clearConnection("Shizuku ping failed: ${e.message}")
                            return null
                        }

                if (pingSucceeded) {
                    AppLogger.d(TAG, "Shizuku pingBinder succeeded")
                }

                val binder =
                        try {
                            Shizuku.getBinder()
                        } catch (e: Exception) {
                            AppLogger.e(TAG, "Binder check failed", e)
                            clearConnection("Failed to get binder: ${e.message}")
                            return null
                        }

                if (binder == null) {
                    clearConnection("Shizuku binder is null")
                    return null
                }

                if (!binder.isBinderAlive) {
                    clearConnection("Shizuku binder is not alive")
                    return null
                }

                if (!pingSucceeded) {
                    AppLogger.d(TAG, "Shizuku binder is alive")
                }

                val uid =
                        try {
                            Shizuku.getUid()
                        } catch (e: Exception) {
                            AppLogger.e(TAG, "UID check failed", e)
                            clearConnection("Failed to get UID: ${e.message}")
                            return null
                        }

                if (!isAllowedShizukuUid(uid)) {
                    clearConnection("Invalid Shizuku UID: $uid, expected 0 or 2000")
                    return null
                }

                return cacheConnection(uid, binder)
            } catch (e: Throwable) {
                AppLogger.e(TAG, "Critical error checking Shizuku service", e)
                clearConnection("Critical error: ${e.message}")
                return null
            }
        }

        /**
         * Whether the Shizuku service is reachable with a live binder.
         */
        fun isShizukuServiceRunning(): Boolean {
            return getOrResolveShizukuConnection() != null
        }

        /**
         * Whether this app currently holds the Shizuku runtime permission.
         */
        fun hasShizukuPermission(): Boolean {
            try {
                if (getOrResolveShizukuConnection() == null) {
                    lastPermissionErrorMessage = "Shizuku service not running: $lastServiceErrorMessage"
                    return false
                }

                val result = Shizuku.checkSelfPermission()
                val granted = result == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    lastPermissionErrorMessage = ""
                    return true
                } else {
                    lastPermissionErrorMessage = "Shizuku permission not granted (code: $result)"
                    return false
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error checking Shizuku permission", e)
                lastPermissionErrorMessage = "Error checking permission: ${e.message}"
                return false
            }
        }

        /**
         * Requests the Shizuku runtime permission (system dialog; no in-app guidance).
         * @param onResult true when granted.
         */
        fun requestShizukuPermission(onResult: (Boolean) -> Unit) {
            if (!isShizukuServiceRunning()) {
                AppLogger.e(TAG, "Cannot request permission: $lastServiceErrorMessage")
                onResult(false)
                return
            }

            if (hasShizukuPermission()) {
                AppLogger.d(TAG, "Permission already granted")
                onResult(true)
                notifyStateChanged()
                return
            }

            AppLogger.d(TAG, "Requesting Shizuku permission")

            try {
                if (permissionRequestListenerRegistered) {
                    Shizuku.removeRequestPermissionResultListener { _, _ -> }
                    permissionRequestListenerRegistered = false
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error removing existing permission listener", e)
            }

            try {
                val requestCode = 100

                AppLogger.d(TAG, "Setting up permission result listener")

                Shizuku.addRequestPermissionResultListener { code, grantResult ->
                    AppLogger.d(TAG, "Permission result received: code=$code, result=$grantResult")
                    if (code == requestCode) {
                        val granted = grantResult == PackageManager.PERMISSION_GRANTED
                        AppLogger.d(TAG, "Shizuku permission request result: $granted")
                        onResult(granted)
                        if (granted) {
                            notifyStateChanged()
                        }

                        try {
                            Shizuku.removeRequestPermissionResultListener { _, _ -> }
                            permissionRequestListenerRegistered = false
                        } catch (e: Exception) {
                            AppLogger.e(TAG, "Error removing permission listener", e)
                        }
                    }
                }
                permissionRequestListenerRegistered = true

                AppLogger.d(TAG, "Calling Shizuku.requestPermission($requestCode)")
                Shizuku.requestPermission(requestCode)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error requesting Shizuku permission", e)
                onResult(false)
            }
        }

        /** Registers binder lifecycle listeners and performs the initial state check. */
        fun initialize() {
            AppLogger.d(TAG, "Initializing Shizuku")

            isServiceAvailable = false
            cachedConnection = null
            lastServiceErrorMessage = ""
            lastPermissionErrorMessage = ""

            if (binderReceivedListenerRegistered) {
                try {
                    Shizuku.removeBinderReceivedListener {}
                    Shizuku.removeBinderDeadListener {}
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error removing binder listeners", e)
                }
                binderReceivedListenerRegistered = false
            }

            try {
                Shizuku.addBinderReceivedListener {
                    AppLogger.d(TAG, "Shizuku binder received")
                    isServiceAvailable = true
                    notifyStateChanged()

                    mainHandler.post {
                        try {
                            val hasPermission = hasShizukuPermission()
                            AppLogger.d(TAG, "Checking permission after binder received: $hasPermission")
                        } catch (e: Exception) {
                            AppLogger.e(TAG, "Error checking permission after binder received", e)
                        }
                    }
                }

                Shizuku.addBinderDeadListener {
                    AppLogger.d(TAG, "Shizuku binder dead")
                    isServiceAvailable = false
                    cachedConnection = null
                    notifyStateChanged()
                }

                binderReceivedListenerRegistered = true

                val isRunning = isShizukuServiceRunning()
                AppLogger.d(TAG, "Initial Shizuku service status check: $isRunning")
                if (isRunning) {
                    mainHandler.post {
                        try {
                            val hasPermission = hasShizukuPermission()
                            AppLogger.d(TAG, "Initial permission check: $hasPermission")
                            notifyStateChanged()
                        } catch (e: Exception) {
                            AppLogger.e(TAG, "Error during initial permission check", e)
                        }
                    }
                } else {
                    mainHandler.postDelayed(
                            {
                                val retryCheck = isShizukuServiceRunning()
                                AppLogger.d(TAG, "Delayed service status check: $retryCheck")
                                if (retryCheck) {
                                    notifyStateChanged()
                                }
                            },
                            500
                    )
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error initializing Shizuku", e)
            }
        }
    }
}
