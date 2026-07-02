package com.twent.util.vector

import com.github.jelmerk.hnswlib.core.DistanceFunctions
import com.github.jelmerk.hnswlib.core.Item
import com.github.jelmerk.hnswlib.core.hnsw.HnswIndex
import java.io.File
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.IOException

/**
 */
class VectorIndexManager<T : Item<Id, FloatArray>, Id : Any>(
    private val dimensions: Int,
    private val maxElements: Int,
    private val indexFile: File? = null
) {
    private var index: HnswIndex<Id, FloatArray, T, Float>? = null

    init {
        initIndex()
    }

    fun initIndex() {
        index = if (indexFile != null && indexFile.exists()) {
            try {
                ObjectInputStream(indexFile.inputStream()).use { it.readObject() as HnswIndex<Id, FloatArray, T, Float> }
            } catch (e: Exception) {
                com.twent.util.AppLogger.e("VectorIndexManager", "Failed to load index, creating new one.", e)
                indexFile.delete()
                HnswIndex
                    .newBuilder(dimensions, DistanceFunctions.FLOAT_COSINE_DISTANCE, maxElements)
                    .build()
            }
        } else {
            HnswIndex
                .newBuilder(dimensions, DistanceFunctions.FLOAT_COSINE_DISTANCE, maxElements)
                .build()
        }
    }

    fun addItem(item: T) {
        index?.add(item)
    }

    fun findNearest(query: FloatArray, k: Int): List<T> {
        return index?.findNearest(query, k)?.map { it.item() } ?: emptyList()
    }

    fun save() {
        if (indexFile != null && index != null) {
            try {
                indexFile.parentFile?.mkdirs()
                ObjectOutputStream(indexFile.outputStream()).use { it.writeObject(index) }
            } catch (e: IOException) {
                com.twent.util.AppLogger.e("VectorIndexManager", "Failed to save index to ${indexFile.absolutePath}", e)
            }
        }
    }

    fun close() {
        index = null
    }
} 