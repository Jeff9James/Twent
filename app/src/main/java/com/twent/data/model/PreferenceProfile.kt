package com.twent.data.model

import kotlinx.serialization.Serializable

/**
 */
@Serializable
data class PreferenceProfile(
    val id: String,                // config fileidentify
    val name: String,              // config filename
    val birthDate: Long = 0L,      // completeoutday（whenbetween）
    val gender: String = "",       // 
    val personality: String = "",  // 
    val identity: String = "",     // recognize
    val occupation: String = "",   // 
    val aiStyle: String = "",      // AI
    val isInitialized: Boolean = false  // yesnoalreadyinitialize
) 