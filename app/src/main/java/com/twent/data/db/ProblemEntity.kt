package com.twent.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.twent.api.chat.library.ProblemLibraryTool
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Entity(tableName = "problem_records")
@TypeConverters(StringListConverter::class)
data class ProblemEntity(
        @PrimaryKey val uuid: String,
        val query: String,
        val solution: String,
        val tools: List<String>,
        val summary: String = "",
        val timestamp: Long = System.currentTimeMillis(),
        val vectorData: ByteArray? = null // used forstoragedata
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as ProblemEntity

        if (uuid != other.uuid) return false
        if (query != other.query) return false
        if (solution != other.solution) return false
        if (tools != other.tools) return false
        if (summary != other.summary) return false
        if (timestamp != other.timestamp) return false
        if (vectorData != null) {
            if (other.vectorData == null) return false
            if (!vectorData.contentEquals(other.vectorData)) return false
        } else if (other.vectorData != null) return false

        return true
    }

    override fun hashCode(): Int {
        var result = uuid.hashCode()
        result = 31 * result + query.hashCode()
        result = 31 * result + solution.hashCode()
        result = 31 * result + tools.hashCode()
        result = 31 * result + summary.hashCode()
        result = 31 * result + timestamp.hashCode()
        result = 31 * result + (vectorData?.contentHashCode() ?: 0)
        return result
    }

    fun toProblemRecord(): ProblemLibraryTool.ProblemRecord {
        return ProblemLibraryTool.ProblemRecord(
                uuid = uuid,
                query = query,
                solution = solution,
                tools = tools,
                summary = summary,
                timestamp = timestamp
        )
    }

    companion object {
        fun fromProblemRecord(
            record: ProblemLibraryTool.ProblemRecord,
            vectorData: ByteArray? = null
        ): ProblemEntity {
            return ProblemEntity(
                    uuid = record.uuid,
                    query = record.query,
                    solution = record.solution,
                    tools = record.tools,
                    summary = record.summary,
                    timestamp = record.timestamp,
                    vectorData = vectorData
            )
        }
    }
}

class StringListConverter {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter
    fun fromStringList(value: List<String>?): String {
        return value?.let { json.encodeToString(it) } ?: "[]"
    }

    @TypeConverter
    fun toStringList(value: String): List<String> {
        return try {
            json.decodeFromString(value)
        } catch (e: Exception) {
            emptyList()
        }
    }
}
