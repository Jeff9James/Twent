package com.twent.api.chat.local

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Phase 4: HF search view-model, ported from PocketPal HfStore / hfResolve flow.
 * UI binds to [state]; search is debounced in the screen, not here.
 */
class HfSearchViewModel : ViewModel() {
    data class State(
        val query: String = "",
        val loading: Boolean = false,
        val results: List<Map<String, Any>> = emptyList(),
        val error: String? = null,
        val hfToken: String? = null
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    fun setToken(token: String?) { _state.value = _state.value.copy(hfToken = token) }

    fun search(query: String) {
        if (query.isBlank()) return
        _state.value = _state.value.copy(query = query, loading = true, error = null)
        viewModelScope.launch {
            val res = HfApi.searchModels(query, hfToken = _state.value.hfToken)
            _state.value = if (res.isSuccess) {
                val raw = res.getOrNull() ?: emptyList()
                // Keep raw JSONObjects as maps for Compose simplicity
                _state.value.copy(loading = false, results = raw.map { it.toMap() })
            } else {
                _state.value.copy(loading = false, error = res.exceptionOrNull()?.message)
            }
        }
    }

    private fun org.json.JSONObject.toMap(): Map<String, Any> {
        val m = mutableMapOf<String, Any>()
        keys().forEach { k -> m[k] = opt(k) ?: "" }
        return m
    }
}
