package com.twent.data.model

/**
 */
data class PromptProfile(
    val id: String,
    val name: String,
    val introPrompt: String,
    val tonePrompt: String,
    val isActive: Boolean = false,
    val isDefault: Boolean = false
) 