package com.twent.ui.features.chat.viewmodel

import android.content.Intent
import com.twent.data.model.AiReference
import com.twent.ui.permissions.PermissionLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class UiStateDelegate {
    // UIstate
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _popupMessage = MutableStateFlow<String?>(null)
    val popupMessage: StateFlow<String?> = _popupMessage.asStateFlow()

    private val _toastEvent = MutableStateFlow<String?>(null)
    val toastEvent: StateFlow<String?> = _toastEvent.asStateFlow()

    private val _masterPermissionLevel = MutableStateFlow(PermissionLevel.ASK)
    val masterPermissionLevel: StateFlow<PermissionLevel> = _masterPermissionLevel.asStateFlow()

    private val _fileChooserRequest = MutableStateFlow<Intent?>(null)
    val fileChooserRequest: StateFlow<Intent?> = _fileChooserRequest.asStateFlow()

    /** showerrormessage */
    fun showErrorMessage(message: String) {
        _errorMessage.value = message
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun showPopupMessage(message: String) {
        _popupMessage.value = message
    }

    fun clearPopupMessage() {
        _popupMessage.value = null
    }

    /** showToastmessage */
    fun showToast(message: String) {
        _toastEvent.value = message
    }

    fun clearToastEvent() {
        _toastEvent.value = null
    }

    fun updateMasterPermissionLevel(level: PermissionLevel) {
        _masterPermissionLevel.value = level
    }

    fun requestFileChooser(intent: Intent) {
        _fileChooserRequest.value = intent
    }

    fun clearFileChooserRequest() {
        _fileChooserRequest.value = null
    }
}
