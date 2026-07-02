package com.twent.ui.features.chat.viewmodel

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.Build
import android.os.IBinder
import com.twent.util.AppLogger
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import com.twent.data.model.ChatMessage
import com.twent.data.model.InputProcessingState
import com.twent.data.model.toSerializable
import com.twent.services.FloatingChatService
import com.twent.services.core.ChatHistoryDelegate
import com.twent.ui.floating.FloatingMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class FloatingWindowDelegate(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
    private val inputProcessingState: StateFlow<InputProcessingState>,
    private val chatHistoryFlow: StateFlow<List<ChatMessage>>? = null,
    private val chatHistoryDelegate: ChatHistoryDelegate? = null,
    private val onChatStatsUpdate: ((chatId: String?, inputTokens: Int, outputTokens: Int, windowSize: Int) -> Unit)? = null
) {
    companion object {
        private const val TAG = "FloatingWindowDelegate"
    }

    // floating windowstate
    private val _isFloatingMode = MutableStateFlow(false)
    val isFloatingMode: StateFlow<Boolean> = _isFloatingMode.asStateFlow()

    // floating windowservice
    private var floatingService: FloatingChatService? = null

    private var floatingBinder: FloatingChatService.LocalBinder? = null

    private var isBoundToService: Boolean = false

    private val serviceLifecycleReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    FloatingChatService.ACTION_FLOATING_CHAT_SERVICE_STARTED -> {
                        tryBindToRunningService()
                    }
                    FloatingChatService.ACTION_FLOATING_CHAT_SERVICE_STOPPED -> {
                        disconnectFromService(updateFloatingMode = false)
                    }
                }
            }
        }

    private val serviceConnection =
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                val binder = service as FloatingChatService.LocalBinder
                floatingService = binder.getService()
                floatingBinder = binder
                binder.setCloseCallback {
                    closeFloatingWindow()
                }
                binder.setReloadCallback {
                    coroutineScope.launch {
                        try {
                            val chatId = chatHistoryDelegate?.currentChatId?.value
                            if (chatId != null) {
                                AppLogger.d(TAG, "tofloating windownewrequest，chatId: $chatId")
                                chatHistoryDelegate?.reloadChatMessagesSmart(chatId)
                            } else {
                                AppLogger.w(TAG, "currentchat，nonenewmessage")
                            }
                        } catch (e: Exception) {
                            AppLogger.e(TAG, "newmessagefailed", e)
                        }
                    }
                }

                binder.setChatSyncCallback { chatId, messages ->
                    coroutineScope.launch {
                        try {
                            if (chatId == null) {
                                return@launch
                            }

                            val currentId = chatHistoryDelegate?.currentChatId?.value
                            if (currentId == chatId) {
                                AppLogger.d(TAG, "tofloating windowmessagesynchronous(forDBnew): chatId=$chatId, messages=${messages.size}")
                                chatHistoryDelegate?.reloadChatMessagesSmart(chatId)
                            }
                        } catch (e: Exception) {
                            AppLogger.e(TAG, "processfloating windowmessagesynchronousfailed", e)
                        }
                    }
                }

                binder.setChatStatsCallback { chatId, inputTokens, outputTokens, windowSize ->
                    onChatStatsUpdate?.invoke(chatId, inputTokens, outputTokens, windowSize)
                }
                setupChatHistoryCollection()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                try {
                    floatingBinder?.clearCallbacks()
                } catch (_: Exception) {
                }
                floatingBinder = null
                floatingService = null
                isBoundToService = false
            }
        }

    init {
        try {
            val filter = IntentFilter().apply {
                addAction(FloatingChatService.ACTION_FLOATING_CHAT_SERVICE_STARTED)
                addAction(FloatingChatService.ACTION_FLOATING_CHAT_SERVICE_STOPPED)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(serviceLifecycleReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                context.registerReceiver(serviceLifecycleReceiver, filter)
            }
        } catch (_: Exception) {
        }

        // If the service is already running (started by wake word / widget / app launch), bind to it.
        tryBindToRunningService()
        setupInputStateCollection()
    }

    private fun tryBindToRunningService() {
        if (isBoundToService) return
        if (FloatingChatService.getInstance() == null) return
        try {
            val intent = Intent(context, FloatingChatService::class.java)
            // Bind without auto-create: only succeed if service is already running.
            val ok = context.bindService(intent, serviceConnection, 0)
            if (ok) {
                isBoundToService = true
                AppLogger.d(TAG, "alreadytoalreadyfloating windowservice")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "toalreadyfloating windowservicefailed", e)
        }
    }

    fun toggleFloatingMode(colorScheme: ColorScheme? = null, typography: Typography? = null) {
        val newMode = !_isFloatingMode.value

        if (newMode) {
            _isFloatingMode.value = true

            val intent = Intent(context, FloatingChatService::class.java)
            colorScheme?.let {
                intent.putExtra("COLOR_SCHEME", it.toSerializable())
            }
            typography?.let {
                intent.putExtra("TYPOGRAPHY", it.toSerializable())
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
            context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        } else {
            floatingService?.onClose()
        }
    }

    /**
     */
    fun launchInMode(
        mode: FloatingMode,
        colorScheme: ColorScheme? = null,
        typography: Typography? = null
    ) {
        if (_isFloatingMode.value && floatingService != null) {
            floatingService?.switchToMode(mode)
            AppLogger.d(TAG, "floating windowalreadyin，tomode: $mode")
            return
        }

        _isFloatingMode.value = true

        val intent = Intent(context, FloatingChatService::class.java)
        intent.putExtra("INITIAL_MODE", mode.name)

        colorScheme?.let {
            intent.putExtra("COLOR_SCHEME", it.toSerializable())
        }
        typography?.let {
            intent.putExtra("TYPOGRAPHY", it.toSerializable())
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
        context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    /**
     */
    private fun closeFloatingWindow() {
        disconnectFromService(updateFloatingMode = true)
    }

    private fun disconnectFromService(updateFloatingMode: Boolean) {
        if (updateFloatingMode && _isFloatingMode.value) {
            _isFloatingMode.value = false
        }
        if (isBoundToService) {
            try {
                context.unbindService(serviceConnection)
            } catch (_: Exception) {
            }
        }
        try {
            floatingBinder?.clearCallbacks()
        } catch (_: Exception) {
        }
        floatingBinder = null
        floatingService = null
        isBoundToService = false
    }

    private fun setupInputStateCollection() {
        coroutineScope.launch {
            inputProcessingState.collect { state ->
                val isUiToolExecuting = state is InputProcessingState.ExecutingTool

                // Update UI busy state directly on the window state
                // floatingService?.windowState?.isUiBusy?.value = isUiToolExecuting
            }
        }
    }

    private fun setupChatHistoryCollection() {
        chatHistoryFlow?.let { flow ->
            coroutineScope.launch {
                try {
                    val currentMessages = flow.value
                    if (currentMessages.isNotEmpty()) {
                        AppLogger.d(TAG, "floating windowservice，i.e.synchronouscurrentmessage: ${currentMessages.size} item")
                        floatingService?.updateChatMessages(currentMessages)
                    }

                    flow.collect { messages ->
                        if (_isFloatingMode.value) {
                            AppLogger.d(TAG, "fromChatHistoryDelegatetomessageupdate: ${messages.size} item")
                            floatingService?.updateChatMessages(messages)
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "chathistorywhenoutwrong", e)
                }
            }
        } ?: AppLogger.w(TAG, "chatHistoryFlowfornull，nonechathistoryupdate")
    }

    fun notifyFloatingServiceReload() {
        if (_isFloatingMode.value && floatingService != null) {
            AppLogger.d(TAG, "notifyfloating windowservicenewmessage")
            floatingService?.reloadChatMessages()
        }
    }

    fun cleanup() {
        try {
            context.unregisterReceiver(serviceLifecycleReceiver)
        } catch (_: Exception) {
        }
        disconnectFromService(updateFloatingMode = false)
    }
}
