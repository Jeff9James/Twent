package com.twent.data.model

import io.objectbox.annotation.Backlink
import io.objectbox.annotation.Convert
import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id
import io.objectbox.annotation.Index
import io.objectbox.relation.ToMany
import io.objectbox.relation.ToOne
import java.util.Date
import java.util.UUID

/**
 */
@Entity
data class Memory(
    @Id var id: Long = 0,
    var uuid: String = UUID.randomUUID().toString(),

    var title: String = "", // simpleshorttitle/want
    var content: String = "", // detailedcontent (canwithyestext、JSON、file pathetc.)
    var contentType: String = "text/plain", // contenttype (e.g., "text/plain", "image/jpeg", "application/json")

    var source: String = "unknown", //  (e.g., "user_input", "chat_summary", "web_scrape")
    var credibility: Float = 0.5f, // can (0.0 to 1.0)
    var importance: Float = 0.5f,  // important (0.0 to 1.0)

    var documentPath: String? = null,
    var isDocumentNode: Boolean = false,
    var chunkIndexFilePath: String? = null,

    @Index
    var folderPath: String? = null,

    @Convert(converter = EmbeddingConverter::class, dbType = ByteArray::class)
    var embedding: Embedding? = null,

    var createdAt: Date = Date(),
    var updatedAt: Date = Date(),
    var lastAccessedAt: Date = Date()
) {
    lateinit var tags: ToMany<MemoryTag>
    
    // TwBrain bridge: holds tags as plain strings (non-ObjectBox entities)
    var userTagNames: List<String> = emptyList()

    lateinit var properties: ToMany<MemoryProperty>

    lateinit var links: ToMany<MemoryLink>

    @Backlink(to = "target")
    lateinit var backlinks: ToMany<MemoryLink>

    @Backlink(to = "memory")
    lateinit var documentChunks: ToMany<DocumentChunk>
}

/**
 */
@Entity
data class MemoryTag(
    @Id var id: Long = 0,
    var name: String = "" // tagname
) {
    lateinit var parent: ToOne<MemoryTag>

    @Backlink(to = "tags")
    lateinit var memories: ToMany<Memory>
}

/**
 */
@Entity
data class MemoryLink(
    @Id var id: Long = 0,
    var type: String = "related", // offtype (e.g., "causes", "explains", "part_of")
    var weight: Float = 1.0f, // off (0.0 to 1.0)
    var description: String = "" // offdetaileddescription
) {
    lateinit var source: ToOne<Memory>
    lateinit var target: ToOne<Memory>
}

/**
 */
@Entity
data class MemoryProperty(
    @Id var id: Long = 0,
    var key: String = "",
    var value: String = ""
) 