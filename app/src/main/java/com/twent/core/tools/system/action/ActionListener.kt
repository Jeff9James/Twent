package com.twent.core.tools.system.action

import com.twent.core.tools.system.AndroidPermissionLevel

interface ActionListener {
    /**
     * @return listenyesnosuccessstart
     */
    suspend fun startListening(onAction: (ActionEvent) -> Unit): ListeningResult

    /**
     * @return stoplistenyesnosuccess
     */
    suspend fun stopListening(): Boolean

    /**
     */
    fun getPermissionLevel(): AndroidPermissionLevel

    /**
     * checklisteneryesnoavailable
     * @return listeneryesnoavailable
     */
    suspend fun isAvailable(): Boolean

    /**
     * @param onResult permissionrequestresultcallback
     */
    suspend fun requestPermission(onResult: (Boolean) -> Unit)

    /**
     */
    suspend fun hasPermission(): PermissionStatus

    /** initializelistener */
    fun initialize()

    /**
     * @return yesnocurrentlylisten
     */
    fun isListening(): Boolean

    data class ActionEvent(
        val timestamp: Long,
        val actionType: ActionType,
        val coordinates: Pair<Int, Int>? = null,
        val elementInfo: ElementInfo? = null,
        val inputText: String? = null,
        val additionalData: Map<String, Any> = emptyMap()
    )

    enum class ActionType {
        CLICK,
        LONG_CLICK,
        SWIPE,
        TEXT_INPUT,
        KEY_PRESS,
        SCROLL,
        GESTURE,
        APP_SWITCH,
        SCREEN_CHANGE,
        SYSTEM_EVENT
    }

    data class ElementInfo(
        val resourceId: String? = null,
        val className: String? = null,
        val text: String? = null,
        val contentDescription: String? = null,
        val bounds: String? = null,
        val packageName: String? = null
    )

    /** listenresultdataclass */
    data class ListeningResult(
        val success: Boolean,
        val message: String = if (success) "Listening started" else "Failed to start listening"
    ) {
        companion object {
            fun success(message: String = "Listening started") = ListeningResult(true, message)
            fun failure(message: String) = ListeningResult(false, message)
        }
    }

    data class PermissionStatus(
        val granted: Boolean,
        val reason: String = if (granted) "Permission granted" else "Permission denied"
    ) {
        companion object {
            fun granted() = PermissionStatus(true)
            fun denied(reason: String) = PermissionStatus(false, reason)
        }
    }
} 