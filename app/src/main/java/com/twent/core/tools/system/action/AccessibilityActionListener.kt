package com.twent.core.tools.system.action

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.twent.util.AppLogger
import android.view.accessibility.AccessibilityEvent
import com.twent.core.tools.system.AndroidPermissionLevel
import com.twent.data.repository.UIHierarchyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import com.twent.R

/**
 */
class AccessibilityActionListener(private val context: Context) : ActionListener {
    companion object {
        private const val TAG = "AccessibilityActionListener"
    }

    private val isListening = AtomicBoolean(false)
    private var actionCallback: ((ActionListener.ActionEvent) -> Unit)? = null

    override fun getPermissionLevel(): AndroidPermissionLevel = AndroidPermissionLevel.ACCESSIBILITY

    override suspend fun isAvailable(): Boolean {
        return UIHierarchyManager.isAccessibilityServiceEnabled(context)
    }

    override suspend fun hasPermission(): ActionListener.PermissionStatus {
        return if (UIHierarchyManager.isAccessibilityServiceEnabled(context)) {
            ActionListener.PermissionStatus.granted()
        } else {
            ActionListener.PermissionStatus.denied(context.getString(R.string.a11y_service_not_enabled))
        }
    }

    override fun initialize() {
        AppLogger.d(TAG, "noneUIlisteneralreadyinitialize")
    }

    override suspend fun requestPermission(onResult: (Boolean) -> Unit) {
        if (isAvailable()) {
            onResult(true)
            return
        }

        try {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            context.startActivity(intent)

            onResult(false)
        } catch (e: Exception) {
            AppLogger.e(TAG, "opennonesettingsfailed", e)
            onResult(false)
        }
    }

    override fun isListening(): Boolean = isListening.get()

    override suspend fun startListening(onAction: (ActionListener.ActionEvent) -> Unit): ActionListener.ListeningResult =
        withContext(Dispatchers.IO) {
            try {
                val permStatus = hasPermission()
                if (!permStatus.granted) {
                    return@withContext ActionListener.ListeningResult.failure(permStatus.reason)
                }

                if (!isListening.compareAndSet(false, true)) {
                    AppLogger.w(TAG, "startlistenfailed：alreadyinlistenmedium")
                    return@withContext ActionListener.ListeningResult.failure(context.getString(R.string.admin_already_listening))
                }

                actionCallback = onAction

                isListening.set(true)
                AppLogger.d(TAG, "noneUIlistenalreadystart")
                ActionListener.ListeningResult.success(context.getString(R.string.a11y_ui_listener_started))
            } catch (e: Exception) {
                AppLogger.e(TAG, "startnoneUIlistenfailed", e)
                isListening.set(false)
                actionCallback = null
                ActionListener.ListeningResult.failure(context.getString(R.string.admin_start_failed, e.message))
            }
        }

    override suspend fun stopListening(): Boolean = withContext(Dispatchers.IO) {
        try {
            if (!isListening.compareAndSet(true, false)) {
                AppLogger.d(TAG, "listenernotin，noneneedstop")
                return@withContext true
            }

            actionCallback = null
            AppLogger.d(TAG, "noneUIlistenalreadystop")
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "stopnoneUIlistenfailed", e)
            // Even if unregistering fails, we consider the listener stopped from our side.
            actionCallback = null
            false
        }
    }

    /**
     */
    private fun handleAccessibilityEvent(event: AccessibilityEvent) {
        if (!isListening.get()) return

        val callback = actionCallback ?: return

        if (event.eventType == 2048) {
            return
        }

        try {
            val actionType = when (event.eventType) {
                AccessibilityEvent.TYPE_VIEW_CLICKED -> ActionListener.ActionType.CLICK
                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> ActionListener.ActionType.LONG_CLICK
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> ActionListener.ActionType.TEXT_INPUT
                AccessibilityEvent.TYPE_VIEW_SCROLLED -> ActionListener.ActionType.SCROLL
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> ActionListener.ActionType.SCREEN_CHANGE
                else -> ActionListener.ActionType.SYSTEM_EVENT
            }

            val elementInfo = ActionListener.ElementInfo(
                className = event.className?.toString(),
                text = event.text?.joinToString(" "),
                contentDescription = event.contentDescription?.toString(),
                packageName = event.packageName?.toString()
            )

            val actionEvent = ActionListener.ActionEvent(
                timestamp = event.eventTime,
                actionType = actionType,
                elementInfo = elementInfo,
                additionalData = mapOf(
                    "eventType" to event.eventType,
                    "source" to "accessibility_service"
                )
            )

            callback.invoke(actionEvent)
        } catch (e: Exception) {
            AppLogger.e(TAG, "processnoneeventfailed", e)
        }
    }
} 