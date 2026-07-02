package com.twent.ui.features.permission.viewmodel

import com.twent.util.AppLogger
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twent.core.tools.system.AndroidPermissionLevel
import com.twent.data.preferences.androidPermissionPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PermissionGuideViewModel : ViewModel() {

    private val TAG = "PermissionGuideVM"

    // UIstate
    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    enum class Step {
        WELCOME
    }

    // initialize
    init {
        AppLogger.d(TAG, "ViewModel initialized")
    }

    fun setCurrentStep(step: Step) {
        _uiState.update { it.copy(currentStep = step) }
        AppLogger.d(TAG, "Current step set to: $step")
    }

    fun savePermissionLevel() {
        AppLogger.d(TAG, "Saving permission level: ACCESSIBILITY")

        viewModelScope.launch {
            try {
                // Always save ACCESSIBILITY as the permission level
                androidPermissionPreferences.savePreferredPermissionLevel(AndroidPermissionLevel.ACCESSIBILITY)

                // updatedonestate
                _uiState.update { it.copy(isCompleted = true) }

                AppLogger.d(TAG, "Permission level saved, guide completed")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error saving permission level", e)
            }
        }
    }

    // UIstatedataclass
    data class UiState(
        val currentStep: Step = Step.WELCOME,
        val isCompleted: Boolean = false
    )
}