package com.twent.data.model

import io.objectbox.annotation.Convert
import io.objectbox.annotation.Entity
import io.objectbox.annotation.Id
import io.objectbox.relation.ToOne
import java.io.Serializable

/**
 */
@Entity
data class DocumentChunk(
    @Id var id: Long = 0,

    var content: String = "",

    var chunkIndex: Int = 0,

    @Convert(converter = EmbeddingConverter::class, dbType = ByteArray::class)
    var embedding: Embedding? = null
) {
    lateinit var memory: ToOne<Memory>
} 