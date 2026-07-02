package com.twent.core.tools.system.action

import android.content.Context
import com.twent.R
import com.twent.util.AppLogger
import com.twent.core.tools.system.AndroidPermissionLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 */
class ActionManager(private val context: Context) {
    companion object {
        private const val TAG = "ActionManager"
        
        @Volatile
        private var INSTANCE: ActionManager? = null
        
        fun getInstance(context: Context): ActionManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ActionManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    // coroutinescope
    private val managerScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    
    private var activeListener: ActionListener? = null
    
    // yesnocurrentlylistenstate
    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()
    
    private val _currentPermissionLevel = MutableStateFlow<AndroidPermissionLevel?>(null)
    val currentPermissionLevel: StateFlow<AndroidPermissionLevel?> = _currentPermissionLevel.asStateFlow()
    
    // eventcallbackset
    private val eventCallbacks = ConcurrentHashMap<String, (ActionListener.ActionEvent) -> Unit>()
    
    private val stateChangeCallbacks = mutableListOf<(Boolean, AndroidPermissionLevel?) -> Unit>()

    /**
     * @return listenstartresult
     */
    suspend fun startListeningWithHighestPermission(
        callback: (ActionListener.ActionEvent) -> Unit
    ): ActionListener.ListeningResult {
        try {
            AppLogger.d(TAG, "usingmosthighavailablepermissionstartUIlisten")
            
            val (listener, permissionStatus) = ActionListenerFactory.getHighestAvailableListener(context)
            
            if (!permissionStatus.granted) {
                AppLogger.w(TAG, "mosthighavailablepermissionlistenerpermissionnot: ${permissionStatus.reason}")
                return ActionListener.ListeningResult.failure(context.getString(R.string.action_insufficient_permission, permissionStatus.reason))
            }
            
            return startListeningWithListener(listener, callback)
        } catch (e: Exception) {
            AppLogger.e(TAG, "usingmosthighpermissionstartlistenfailed", e)
            return ActionListener.ListeningResult.failure(context.getString(R.string.admin_start_failed, e.message ?: ""))
        }
    }

    /**
     * @return listenstartresult
     */
    suspend fun startListeningWithPermissionLevel(
        permissionLevel: AndroidPermissionLevel,
        callback: (ActionListener.ActionEvent) -> Unit
    ): ActionListener.ListeningResult {
        try {
            AppLogger.d(TAG, "usingpermissionlevelstartUIlisten: $permissionLevel")
            
            val listener = ActionListenerFactory.getListener(context, permissionLevel)
            return startListeningWithListener(listener, callback)
        } catch (e: Exception) {
            AppLogger.e(TAG, "usingpermissionstartlistenfailed", e)
            return ActionListener.ListeningResult.failure(context.getString(R.string.admin_start_failed, e.message ?: ""))
        }
    }

    /**
     * @param callback eventcallback
     * @return listenstartresult
     */
    private suspend fun startListeningWithListener(
        listener: ActionListener,
        callback: (ActionListener.ActionEvent) -> Unit
    ): ActionListener.ListeningResult {
        if (_isListening.value) {
            stopListening()
        }
        
        val callbackId = "primary_callback"
        eventCallbacks[callbackId] = callback
        
        val result = listener.startListening { event ->
            eventCallbacks.values.forEach { it(event) }
        }
        
        if (result.success) {
            activeListener = listener
            _isListening.value = true
            _currentPermissionLevel.value = listener.getPermissionLevel()
            
            notifyStateChange(true, listener.getPermissionLevel())
            
            AppLogger.d(TAG, "UIlistenalreadystart，permissionlevel: ${listener.getPermissionLevel()}")
        } else {
            eventCallbacks.remove(callbackId)
            AppLogger.w(TAG, "UIlistenstartfailed: ${result.message}")
        }
        
        return result
    }

    /**
     * @return yesnosuccessstop
     */
    suspend fun stopListening(): Boolean {
        try {
            val listener = activeListener
            if (listener == null || !_isListening.value) {
                AppLogger.d(TAG, "currentlistener")
                return true
            }
            
            val success = listener.stopListening()
            
            if (success) {
                activeListener = null
                _isListening.value = false
                _currentPermissionLevel.value = null
                eventCallbacks.clear()
                
                notifyStateChange(false, null)
                
                AppLogger.d(TAG, "UIlistenalreadystop")
            } else {
                AppLogger.w(TAG, "stopUIlistenfailed")
            }
            
            return success
        } catch (e: Exception) {
            AppLogger.e(TAG, "stopUIlistenwhenoutwrong", e)
            return false
        }
    }

    /**
     * @param callback eventcallbackfunction
     */
    fun registerEventCallback(callbackId: String, callback: (ActionListener.ActionEvent) -> Unit) {
        eventCallbacks[callbackId] = callback
        AppLogger.d(TAG, "registereventcallback: $callbackId")
    }

    /**
     */
    fun unregisterEventCallback(callbackId: String) {
        eventCallbacks.remove(callbackId)
        AppLogger.d(TAG, "eventcallback: $callbackId")
    }

    /**
     */
    fun registerStateChangeCallback(callback: (Boolean, AndroidPermissionLevel?) -> Unit) {
        stateChangeCallbacks.add(callback)
    }

    /**
     */
    fun removeStateChangeCallback(callback: (Boolean, AndroidPermissionLevel?) -> Unit) {
        stateChangeCallbacks.remove(callback)
    }

    /**
     * @param isListening yesnocurrentlylisten
     */
    private fun notifyStateChange(isListening: Boolean, permissionLevel: AndroidPermissionLevel?) {
        stateChangeCallbacks.forEach { callback ->
            try {
                callback(isListening, permissionLevel)
            } catch (e: Exception) {
                AppLogger.e(TAG, "statecallbackfailed", e)
            }
        }
    }

    /**
     */
    suspend fun getAvailableListenersStatus(): Map<AndroidPermissionLevel, Pair<Boolean, ActionListener.PermissionStatus>> {
        val result = mutableMapOf<AndroidPermissionLevel, Pair<Boolean, ActionListener.PermissionStatus>>()

        try {
            val listener = ActionListenerFactory.getListener(context, AndroidPermissionLevel.ACCESSIBILITY)
            val available = listener.isAvailable()
            val permissionStatus = listener.hasPermission()

            result[AndroidPermissionLevel.ACCESSIBILITY] = Pair(available, permissionStatus)
        } catch (e: Exception) {
            AppLogger.e(TAG, "getlistenerstatefailed: ACCESSIBILITY", e)
            result[AndroidPermissionLevel.ACCESSIBILITY] = Pair(false, ActionListener.PermissionStatus.denied(context.getString(R.string.action_get_status_failed, e.message ?: "")))
        }

        return result
    }

    /**
     * @param onResult resultcallback
     */
    fun requestPermission(permissionLevel: AndroidPermissionLevel, onResult: (Boolean) -> Unit) {
        managerScope.launch {
            try {
                val listener = ActionListenerFactory.getListener(context, permissionLevel)
                listener.requestPermission(onResult)
            } catch (e: Exception) {
                AppLogger.e(TAG, "requestpermissionfailed: $permissionLevel", e)
                onResult(false)
            }
        }
    }

    /**
     * getcurrentlistenerinformation
     */
    suspend fun getCurrentListenerInfo(): ListenerInfo? {
        val listener = activeListener ?: return null
        
        return ListenerInfo(
            permissionLevel = listener.getPermissionLevel(),
            isListening = listener.isListening(),
            isAvailable = listener.isAvailable(),
            permissionStatus = listener.hasPermission()
        )
    }

    /**
     */
    fun destroy() {
        managerScope.launch {
            try {
                stopListening()
                managerScope.cancel()
                eventCallbacks.clear()
                stateChangeCallbacks.clear()
                AppLogger.d(TAG, "ActionManageralreadydestroy")
            } catch (e: Exception) {
                AppLogger.e(TAG, "destroyActionManagerwhenoutwrong", e)
            }
        }
    }

    /** listenerinformationdataclass */
    data class ListenerInfo(
        val permissionLevel: AndroidPermissionLevel,
        val isListening: Boolean,
        val isAvailable: Boolean,
        val permissionStatus: ActionListener.PermissionStatus
    )
} 