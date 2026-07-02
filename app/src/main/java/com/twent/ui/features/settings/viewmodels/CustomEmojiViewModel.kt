package com.twent.ui.features.settings.viewmodels

import android.content.Context
import android.net.Uri
import com.twent.util.AppLogger
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twent.R
import com.twent.data.model.CustomEmoji
import com.twent.data.preferences.CustomEmojiPreferences
import com.twent.data.repository.CustomEmojiRepository
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/**
 * 
 */
class CustomEmojiViewModel(context: Context) : ViewModel() {

    private val repository = CustomEmojiRepository.getInstance(context)
    private val TAG = "CustomEmojiViewModel"
    private val appContext = context.applicationContext

    private val _selectedCategory = MutableStateFlow(CustomEmojiPreferences.BUILTIN_EMOTIONS.first())
    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

    val categories: StateFlow<List<String>> = repository.getAllCategories()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = CustomEmojiPreferences.BUILTIN_EMOTIONS
        )

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val emojisInCategory: StateFlow<List<CustomEmoji>> = _selectedCategory
        .flatMapLatest { category ->
            repository.getEmojisForCategory(category)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    // errormessage
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    // successmessage
    private val _successMessage = MutableStateFlow<String?>(null)
    val successMessage: StateFlow<String?> = _successMessage.asStateFlow()

    /**
     */
    fun selectCategory(category: String) {
        _selectedCategory.value = category
    }

    /**
     * 
     * @param uris imageURIlist
     */
    fun addEmojis(category: String, uris: List<Uri>) {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            _successMessage.value = null

            var successCount = 0
            var failCount = 0

            uris.forEach { uri ->
                val result = repository.addCustomEmoji(category, uri)
                if (result.isSuccess) {
                    successCount++
                } else {
                    failCount++
                    result.exceptionOrNull()?.let { ex ->
                        AppLogger.e(TAG, "Failed to add emoji from URI: $uri", ex)
                    } ?: AppLogger.e(TAG, "Failed to add emoji from URI: $uri")
                }
            }

            _isLoading.value = false

            if (successCount > 0) {
                _successMessage.value = if (failCount > 0) {
                    appContext.getString(R.string.emoji_added_partial, successCount, failCount)
                } else {
                    appContext.getString(R.string.emoji_added_success, successCount)
                }
            }
            if (failCount > 0 && successCount == 0) {
                _errorMessage.value = appContext.getString(R.string.emoji_add_failed)
            }
        }
    }

    /**
     * 
     */
    fun deleteEmoji(emojiId: String) {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            _successMessage.value = null

            val result = repository.deleteCustomEmoji(emojiId)
            _isLoading.value = false

            if (result.isSuccess) {
                _successMessage.value = appContext.getString(R.string.emoji_deleted_success)
            } else {
                result.exceptionOrNull()?.let { ex ->
                    AppLogger.e(TAG, "Failed to delete emoji: $emojiId", ex)
                } ?: AppLogger.e(TAG, "Failed to delete emoji: $emojiId")
                _errorMessage.value = appContext.getString(R.string.emoji_delete_failed)
            }
        }
    }

    /**
     * 
     */
    fun deleteCategory(category: String) {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            _successMessage.value = null

            val result = repository.deleteCategory(category)
            _isLoading.value = false

            if (result.isSuccess) {
                _successMessage.value = appContext.getString(R.string.category_deleted)
                _selectedCategory.value = CustomEmojiPreferences.BUILTIN_EMOTIONS.first()
            } else {
                result.exceptionOrNull()?.let { ex ->
                    AppLogger.e(TAG, "Failed to delete category: $category", ex)
                } ?: AppLogger.e(TAG, "Failed to delete category: $category")
                _errorMessage.value = appContext.getString(R.string.category_delete_failed)
            }
        }
    }

    /**
     * 
     */
    suspend fun createCategory(categoryName: String): Boolean {
        if (!repository.isValidCategoryName(categoryName)) {
            _errorMessage.value = appContext.getString(R.string.invalid_category_name)
            return false
        }

        if (repository.categoryExists(categoryName)) {
            _errorMessage.value = appContext.getString(R.string.category_already_exists)
            return false
        }

        repository.addCategory(categoryName)

        _selectedCategory.value = categoryName
        _successMessage.value = appContext.getString(R.string.category_created)
        return true
    }

    /**
     */
    fun getEmojiUri(emoji: CustomEmoji): Uri {
        return repository.getEmojiUri(emoji)
    }

    /**
     */
    fun isCustomCategory(_category: String): Boolean {
        return true
    }

    /**
     */
    fun clearErrorMessage() {
        _errorMessage.value = null
    }

    /**
     */
    fun clearSuccessMessage() {
        _successMessage.value = null
    }

    /**
     */
    fun resetToDefault() {
        viewModelScope.launch {
            _isLoading.value = true
            _errorMessage.value = null
            _successMessage.value = null

            try {
                repository.resetToDefault()
                _isLoading.value = false
                _successMessage.value = appContext.getString(R.string.emoji_reset_success)
                _selectedCategory.value = CustomEmojiPreferences.BUILTIN_EMOTIONS.first()
            } catch (e: Exception) {
                _isLoading.value = false
                AppLogger.e(TAG, "Failed to reset emojis", e)
                _errorMessage.value = appContext.getString(R.string.emoji_reset_failed, e.message ?: "Unknown error")
            }
        }
    }
}

