package com.twent.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 */
@Entity(tableName = "prompt_tags")
data class PromptTag(
    @PrimaryKey
    val id: String,
    val name: String,
    val description: String = "",
    val promptContent: String = "", // tagcontent
    val tagType: TagType = TagType.CUSTOM, // tagtype
    val isSystemTag: Boolean = false, // yesnoforsystemtag
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 */
enum class TagType {
    SYSTEM_CHAT,      // universalchat
    SYSTEM_VOICE,     // universal
    SYSTEM_DESKTOP_PET, // universal
    TONE,             // tag
    CHARACTER,        // roletag
    FUNCTION,         // featuretag
    CUSTOM            // customtag
} 