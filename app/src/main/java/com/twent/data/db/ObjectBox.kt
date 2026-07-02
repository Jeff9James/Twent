package com.twent.data.db

import android.content.Context
import com.twent.data.model.MyObjectBox
import io.objectbox.BoxStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object ObjectBoxManager {
    private val stores = ConcurrentHashMap<String, BoxStore>()

    fun get(context: Context, profileId: String): BoxStore {
        return stores.getOrPut(profileId) {
            val dbName = if (profileId == "default") "objectbox" else "objectbox_$profileId"
            val dbDir = File(context.filesDir, dbName)

            MyObjectBox.builder()
                .androidContext(context.applicationContext)
                .directory(dbDir)
                .build()
        }
    }

    fun close(profileId: String) {
        stores.remove(profileId)?.close()
    }

    /**
     */
    fun delete(context: Context, profileId: String) {
        close(profileId) // off
        val dbName = if (profileId == "default") "objectbox" else "objectbox_$profileId"
        val dbDir = File(context.filesDir, dbName)
        if (dbDir.exists()) {
            dbDir.deleteRecursively()
        }
    }

    fun closeAll() {
        stores.values.forEach { it.close() }
        stores.clear()
    }
} 