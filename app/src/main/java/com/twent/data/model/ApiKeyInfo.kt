package com.twent.data.model

import kotlinx.serialization.Serializable

/**
 * API Keydetailedinformation
 * @property key APIkey
 * @property name usercustomname
 * @property isEnabled yesnoenable
 */
@Serializable
enum class ApiKeyAvailabilityStatus {
    UNTESTED,
    AVAILABLE,
    UNAVAILABLE
}

/**
 * API Keydetailedinformation
 * @property key APIkey
 * @property name usercustomname
 * @property isEnabled yesnoenable
 */
@Serializable
data class ApiKeyInfo(
    val id: String,
    val key: String,
    val name: String = "",
    val isEnabled: Boolean = true,
    val availabilityStatus: ApiKeyAvailabilityStatus = ApiKeyAvailabilityStatus.UNTESTED,
    val usageCount: Long = 0,
    val lastUsed: Long = 0,
    val errorCount: Long = 0
)