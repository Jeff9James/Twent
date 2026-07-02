package com.twent.core.tools.system.action

import android.content.Context
import com.twent.util.AppLogger
import com.twent.core.tools.system.AndroidPermissionLevel
import com.twent.data.preferences.androidPermissionPreferences

class ActionListenerFactory {
    companion object {
        private const val TAG = "ActionListenerFactory"

        private var listener: ActionListener? = null

        /**
         * @param context Androidcontext
         */
        fun getListener(context: Context, permissionLevel: AndroidPermissionLevel): ActionListener {
            listener?.let {
                return it
            }

            val newListener = AccessibilityActionListener(context)
            newListener.initialize()
            listener = newListener

            AppLogger.d(TAG, "Created action listener for permission level: ACCESSIBILITY")
            return newListener
        }

        /**
         * @param context Androidcontext
         */
        suspend fun getHighestAvailableListener(
            context: Context
        ): Pair<ActionListener, ActionListener.PermissionStatus> {
            val listen = getListener(context, AndroidPermissionLevel.ACCESSIBILITY)
            val permStatus = listen.hasPermission()
            return Pair(listen, permStatus)
        }

        /**
         * @param context Androidcontext
         */
        fun getUserPreferredListener(context: Context): ActionListener {
            return getListener(context, AndroidPermissionLevel.ACCESSIBILITY)
        }

        /**
         * @param context Androidcontext
         */
        suspend fun getHighestAvailableListenerLegacy(context: Context): ActionListener {
            return getListener(context, AndroidPermissionLevel.ACCESSIBILITY)
        }

        /**
         */
        fun clearCache(permissionLevel: AndroidPermissionLevel? = null) {
            AppLogger.d(TAG, "Cleared action listener cache")
        }

        /**
         * @param context Androidcontext
         */
        suspend fun getAvailableListeners(
            context: Context
        ): Map<AndroidPermissionLevel, Pair<ActionListener, ActionListener.PermissionStatus>> {
            val result = mutableMapOf<AndroidPermissionLevel, Pair<ActionListener, ActionListener.PermissionStatus>>()
            val listen = getListener(context, AndroidPermissionLevel.ACCESSIBILITY)
            val status = listen.hasPermission()
            result[AndroidPermissionLevel.ACCESSIBILITY] = Pair(listen, status)
            return result
        }

        /**
         */
        suspend fun stopAllListeners(): Boolean {
            val listen = listener
            if (listen != null && listen.isListening()) {
                val stopped = listen.stopListening()
                if (!stopped) {
                    AppLogger.w(TAG, "Failed to stop listener")
                    return false
                }
            }
            AppLogger.d(TAG, "All listeners stop result: true")
            return true
        }
    }
} 