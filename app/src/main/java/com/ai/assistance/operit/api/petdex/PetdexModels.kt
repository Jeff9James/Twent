package com.ai.assistance.operit.api.petdex

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Top-level manifest response from /api/manifest
 */
@Serializable
data class ManifestResponse(
    @SerialName("generatedAt") val generatedAt: String = "",
    @SerialName("total") val total: Int = 0,
    @SerialName("pets") val pets: List<ManifestPet> = emptyList()
)

/**
 * PetDex manifest pet entry
 */
@Serializable
data class ManifestPet(
    val slug: String,
    @SerialName("displayName") val displayName: String,
    val kind: String = "creature",
    @SerialName("submittedBy") val submittedBy: String? = null,
    @SerialName("spritesheetUrl") val spritesheetUrl: String,
    @SerialName("petJsonUrl") val petJsonUrl: String,
    @SerialName("zipUrl") val zipUrl: String = ""
)

/**
 * PetDex pet.json metadata
 */
@Serializable
data class PetJson(
    val slug: String = "",
    @SerialName("displayName") val displayName: String = "",
    val description: String = "",
    val kind: String = "creature",
    val vibes: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    @SerialName("frameWidth") val frameWidth: Int = 192,
    @SerialName("frameHeight") val frameHeight: Int = 208,
    val columns: Int = 8,
    val states: List<PetState> = emptyList(),
    val animations: List<PetAnimation> = emptyList()
)

@Serializable
data class PetState(
    val name: String = "",
    val row: Int = 0,
    val frames: Int = 8,
    val duration: Int = 800
)

@Serializable
data class PetAnimation(
    val name: String = "",
    val row: Int = 0,
    val frames: Int = 8,
    val duration: Int = 800
)

/**
 * Known PetDex spritesheet states (rows 0-8)
 */
object PetDexStates {
    const val IDLE = "idle"
    const val RUNNING_RIGHT = "running-right"
    const val RUNNING_LEFT = "running-left"
    const val WAVING = "waving"
    const val JUMPING = "jumping"
    const val FAILED = "failed"
    const val WAITING = "waiting"
    const val RUNNING = "running"
    const val REVIEW = "review"

    val ALL = listOf(IDLE, RUNNING_RIGHT, RUNNING_LEFT, WAVING, JUMPING, FAILED, WAITING, RUNNING, REVIEW)
}
