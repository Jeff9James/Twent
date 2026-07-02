package com.twent.data.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.util.Date

/**
 */
object DateSerializer : KSerializer<Date> {
    override val descriptor: SerialDescriptor = 
        PrimitiveSerialDescriptor("Date", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Date) {
        encoder.encodeLong(value.time)
    }

    override fun deserialize(decoder: Decoder): Date {
        return Date(decoder.decodeLong())
    }
}

/**
 */
@Serializable
data class SerializableMemory(
    val uuid: String,
    val title: String,
    val content: String,
    val contentType: String,
    val source: String,
    val credibility: Float,
    val importance: Float,
    val folderPath: String?,
    @Serializable(with = DateSerializer::class)
    val createdAt: Date,
    @Serializable(with = DateSerializer::class)
    val updatedAt: Date,
    val tagNames: List<String> // tagnamelist
)

/**
 */
@Serializable
data class SerializableLink(
    val sourceUuid: String,
    val targetUuid: String,
    val type: String,
    val weight: Float,
    val description: String
)

/**
 */
@Serializable
data class MemoryExportData(
    val memories: List<SerializableMemory>,
    val links: List<SerializableLink>,
    @Serializable(with = DateSerializer::class)
    val exportDate: Date,
    val version: String = "1.0" // dataformatversion
)

/**
 */
enum class ImportStrategy {
    /**
     */
    SKIP,
    
    /**
     */
    UPDATE,
    
    /**
     */
    CREATE_NEW
}

/**
 */
data class MemoryImportResult(
    val newMemories: Int = 0,      // newcreate
    val updatedMemories: Int = 0,  // update
    val skippedMemories: Int = 0,  // skip
    val newLinks: Int = 0          // newcreatelink
)

