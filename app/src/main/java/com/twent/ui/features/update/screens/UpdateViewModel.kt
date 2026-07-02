package com.twent.ui.features.update.screens

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twent.data.api.GitHubApiService
import com.twent.data.api.GitHubRelease
import com.twent.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

/**
 */
class UpdateViewModel(private val context: Context) : ViewModel() {

    private val _uiState = MutableStateFlow<UpdateUiState>(UpdateUiState.Loading)
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    private val apiService = GitHubApiService(context)

    companion object {
        private const val REPO_OWNER = "AAswordman"
        private const val REPO_NAME = "Twent"
    }

    init {
        loadUpdates()
    }

    /**
     */
    fun loadUpdates() {
        viewModelScope.launch {
            _uiState.value = UpdateUiState.Loading

            apiService.getRepositoryReleases(REPO_OWNER, REPO_NAME, page = 1, perPage = 20)
                .onSuccess { releases ->
                    val updates = releases
                        .filter { !it.draft && !it.prerelease } // throughandrelease
                        .mapIndexed { index, release ->
                            parseReleaseToUpdateInfo(release, isLatest = index == 0)
                        }
                    _uiState.value = UpdateUiState.Success(updates)
                }
                .onFailure { error ->
                    _uiState.value = UpdateUiState.Error(error.message ?: context.getString(R.string.update_unknown_error))
                }
        }
    }

    /**
     */
    private fun parseReleaseToUpdateInfo(release: GitHubRelease, isLatest: Boolean): UpdateInfo {
        val date = try {
            val inputFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.getDefault())
            val outputFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
            val parsedDate = inputFormat.parse(release.published_at)
            parsedDate?.let { outputFormat.format(it) } ?: release.published_at.substring(0, 10)
        } catch (e: Exception) {
            release.published_at.substring(0, 10)
        }

        // parserelease body
        val body = release.body ?: ""

        val title = release.name?.takeIf { it.isNotBlank() } ?: context.getString(R.string.update_version_title)

        // getdownloadlink
        val downloadUrl = release.html_url

        return UpdateInfo(
            version = release.tag_name,
            date = date,
            title = title,
            description = body,
            highlights = emptyList(),
            allChanges = emptyList(),
            isLatest = isLatest,
            downloadUrl = downloadUrl,
            releaseUrl = release.html_url
        )
    }
}

/**
 */
sealed class UpdateUiState {
    object Loading : UpdateUiState()
    data class Success(val updates: List<UpdateInfo>) : UpdateUiState()
    data class Error(val message: String) : UpdateUiState()
}
