package com.twent.auth

import android.app.Application
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.twent.data.auth.AuthResult
import com.twent.data.auth.SupabaseAuthRepository
import com.twent.data.preferences.SupabaseAuthPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AuthUiState(
    val isLoggedIn: Boolean = false,
    val isLoading: Boolean = false,
    val error: String? = null,
    val emailSent: String? = null,
    val userEmail: String? = null,
    val subscriptionTier: String = "free",
    val isPro: Boolean = false,
    val subscriptionChecked: Boolean = false
)

class AuthViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = SupabaseAuthPreferences.getInstance(application)
    private val repo = SupabaseAuthRepository(prefs)

    private val _uiState = MutableStateFlow(AuthUiState(isLoggedIn = prefs.isLoggedIn))
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    init {
        // Check subscription on app start if already logged in
        if (prefs.isLoggedIn && prefs.userId != null) {
            checkSubscription()
        }
    }

    fun signIn(email: String, password: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, emailSent = null)
            when (val result = repo.signIn(email, password)) {
                is AuthResult.Success -> {
                    _uiState.value = AuthUiState(
                        isLoggedIn = true,
                        userEmail = result.email
                    )
                    checkSubscription()
                }
                is AuthResult.EmailSent -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        emailSent = result.message
                    )
                }
                is AuthResult.Error -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = result.message
                    )
                }
            }
        }
    }

    fun signUp(email: String, password: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, emailSent = null)
            when (val result = repo.signUp(email, password)) {
                is AuthResult.Success -> {
                    _uiState.value = AuthUiState(
                        isLoggedIn = true,
                        userEmail = result.email
                    )
                    checkSubscription()
                }
                is AuthResult.EmailSent -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        emailSent = result.message
                    )
                }
                is AuthResult.Error -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = result.message
                    )
                }
            }
        }
    }

    fun resetPassword(email: String) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, emailSent = null)
            when (val result = repo.resetPassword(email)) {
                is AuthResult.EmailSent -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        emailSent = result.message
                    )
                }
                is AuthResult.Error -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = result.message
                    )
                }
                else -> {}
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            repo.signOut()
            _uiState.value = AuthUiState(isLoggedIn = false)
        }
    }

    fun signInWithGoogle() {
        val url = repo.getGoogleAuthUrl()
        val customTabsIntent = CustomTabsIntent.Builder().build()
        customTabsIntent.intent.data = Uri.parse(url)
        customTabsIntent.intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        getApplication<Application>().startActivity(customTabsIntent.intent)
    }

    fun handleOAuthCallback(uri: Uri) {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null)
            when (val result = repo.handleOAuthCallback(uri)) {
                is AuthResult.Success -> {
                    _uiState.value = AuthUiState(
                        isLoggedIn = true,
                        userEmail = result.email
                    )
                    checkSubscription()
                }
                is AuthResult.Error -> {
                    _uiState.value = _uiState.value.copy(
                        isLoading = false,
                        error = result.message
                    )
                }
                else -> {}
            }
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    fun clearEmailSent() {
        _uiState.value = _uiState.value.copy(emailSent = null)
    }

    fun checkSubscription() {
        viewModelScope.launch {
            val userId = prefs.userId
            if (userId != null) {
                val status = repo.checkSubscription(userId)
                _uiState.value = _uiState.value.copy(
                    subscriptionTier = status.tier,
                    isPro = status.tier == "pro" && status.active,
                    subscriptionChecked = true
                )
            } else {
                _uiState.value = _uiState.value.copy(subscriptionChecked = true)
            }
        }
    }
}
