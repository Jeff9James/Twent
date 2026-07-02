package com.twent.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.twent.util.AppLogger
import com.twent.util.OperitPaths
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

/**
 */
object ImagePoolManager {
    private const val TAG = "ImagePoolManager"
    
    var maxPoolSize = 20 // defaultmostmanycache20image
        set(value) {
            if (value > 0) {
                field = value
                AppLogger.d(TAG, "largesmallalreadyupdatefor: $value")
            }
        }
    
    private var cacheDir: File? = null

    data class ImageData(
        val base64: String,
        val mimeType: String
    )
    
    /**
     * @param cacheDirPath localcachedirectorypath
     */
    fun initialize(cacheDirPath: File, preloadNow: Boolean = true) {
        cacheDir = OperitPaths.imagePoolDir(cacheDirPath)
        if (!cacheDir!!.exists()) {
            cacheDir!!.mkdirs()
            AppLogger.d(TAG, "createimagecachedirectory: ${cacheDir!!.absolutePath}")
        }
        if (preloadNow) {
            loadAllFromDisk()
        }
    }

    // LRUcache：LinkedHashMap with accessOrder=true
    private val imagePool = object : LinkedHashMap<String, ImageData>(
        16,
        0.75f,
        true // accessOrder = true per
    ) {
        override fun removeEldestEntry(eldest: Map.Entry<String, ImageData>?): Boolean {
            val shouldRemove = size > maxPoolSize
            if (shouldRemove && eldest != null) {
                AppLogger.d(TAG, "alreadyfull，oldestimage: ${eldest.key}")
                deleteFromDisk(eldest.key)
            }
            return shouldRemove
        }
    }

    /**
     * @param filePath imagefile path
     * @return imageID（UUIDformat），iffailedback"error"
     */
    @Synchronized
    fun addImage(filePath: String): String {
        try {
            val file = File(filePath)
            if (!file.exists() || !file.isFile) {
                AppLogger.e(TAG, "filenotinornotyesfile: $filePath")
                return "error"
            }

            val mimeType = getMimeTypeFromFile(file)
            if (mimeType == null) {
                AppLogger.e(TAG, "noneidentifyimageformat: $filePath")
                return "error"
            }

            val fileBytes = try {
                FileInputStream(file).use { it.readBytes() }
            } catch (e: Exception) {
                AppLogger.e(TAG, "filefailed", e)
                return "error"
            }

            val supportedMimeTypes = listOf("image/jpeg", "image/png", "image/gif", "image/webp")

            val (finalBytes, finalMimeType) = if (!supportedMimeTypes.contains(mimeType)) {
                AppLogger.d(TAG, "convertnotsupportimageformat: $mimeType -> image/png")
                try {
                    val bitmap = BitmapFactory.decodeByteArray(fileBytes, 0, fileBytes.size)
                    if (bitmap == null) {
                        AppLogger.e(TAG, "nonewillfiledecodeforgraph: $filePath")
                        return "error"
                    }
                    ByteArrayOutputStream().use { outputStream ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, outputStream)
                        val pngBytes = outputStream.toByteArray()
                        bitmap.recycle()
                        Pair(pngBytes, "image/png")
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "imageconvertfailed: $filePath", e)
                    return "error"
                }
            } else {
                Pair(fileBytes, mimeType)
            }

            val base64 = Base64.encodeToString(finalBytes, Base64.NO_WRAP)

            val id = UUID.randomUUID().toString()
            val imageData = ImageData(base64, finalMimeType)
            imagePool[id] = imageData
            
            saveToDisk(id, imageData)

            AppLogger.d(TAG, "successaddimageto: $id, MIMEtype: $finalMimeType, largesmall: ${base64.length} ")
            return id
        } catch (e: Exception) {
            AppLogger.e(TAG, "addimagewhenexception: $filePath", e)
            return "error"
        }
    }

    @Synchronized
    fun addImageFromBase64(base64: String, mimeType: String): String {
        return try {
            val id = UUID.randomUUID().toString()
            val imageData = ImageData(base64, mimeType)
            imagePool[id] = imageData
            saveToDisk(id, imageData)
            AppLogger.d(TAG, "successfrombase64addimageto: $id, MIMEtype: $mimeType, largesmall: ${base64.length} ")
            id
        } catch (e: Exception) {
            AppLogger.e(TAG, "frombase64addimagewhenexception", e)
            "error"
        }
    }

    /**
     * @param id imageID
     */
    @Synchronized
    fun getImage(id: String): ImageData? {
        var imageData = imagePool[id]
        if (imageData != null) {
            AppLogger.d(TAG, "frommemorycachegetimage: $id")
            return imageData
        }
        
        imageData = loadFromDisk(id)
        if (imageData != null) {
            AppLogger.d(TAG, "fromcacheimagetomemory: $id")
            imagePool[id] = imageData
            return imageData
        }
        
        AppLogger.w(TAG, "imagenotin: $id")
        return null
    }

    /**
     * @param id imageID
     */
    @Synchronized
    fun getImageMimeType(id: String): String? {
        return imagePool[id]?.mimeType
    }

    /**
     * @param id imageID
     */
    @Synchronized
    fun removeImage(id: String) {
        if (imagePool.remove(id) != null) {
            AppLogger.d(TAG, "frommemorycacheimage: $id")
        }
        deleteFromDisk(id)
    }

    /**
     */
    @Synchronized
    fun clear() {
        imagePool.clear()
        clearDiskCache()
        AppLogger.d(TAG, "clearnullimageandcache")
    }

    /**
     */
    @Synchronized
    fun size(): Int = imagePool.size

    /**
     * fromfilegetMIMEtype
     */
    private fun getMimeTypeFromFile(file: File): String? {
        val extension = file.extension.lowercase()
        return when (extension) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "ico" -> "image/x-ico"
            else -> {
                try {
                    val options = BitmapFactory.Options().apply {
                        inJustDecodeBounds = true
                    }
                    BitmapFactory.decodeFile(file.absolutePath, options)
                    options.outMimeType
                } catch (e: Exception) {
                    AppLogger.e(TAG, "noneviafileidentifyMIMEtype", e)
                    null
                }
            }
        }
    }

    /**
     */
    private fun convertFileToBase64(file: File): String? {
        return try {
            FileInputStream(file).use { inputStream ->
                val bytes = inputStream.readBytes()
                Base64.encodeToString(bytes, Base64.NO_WRAP)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "filefailed", e)
            null
        }
    }
    
    /**
     */
    private fun saveToDisk(id: String, imageData: ImageData) {
        if (cacheDir == null) {
            AppLogger.w(TAG, "cachedirectorynotinitialize，skipsave")
            return
        }
        
        try {
            val dataFile = File(cacheDir, "$id.dat")
            val metaFile = File(cacheDir, "$id.meta")
            
            // savebase64data
            FileOutputStream(dataFile).use { it.write(imageData.base64.toByteArray()) }
            // saveMIMEtype
            FileOutputStream(metaFile).use { it.write(imageData.mimeType.toByteArray()) }
            
            AppLogger.d(TAG, "imagealreadysaveto: $id")
        } catch (e: Exception) {
            AppLogger.e(TAG, "saveimagetofailed: $id", e)
        }
    }
    
    /**
     */
    private fun loadFromDisk(id: String): ImageData? {
        if (cacheDir == null) return null
        
        try {
            val dataFile = File(cacheDir, "$id.dat")
            val metaFile = File(cacheDir, "$id.meta")
            
            if (!dataFile.exists() || !metaFile.exists()) {
                return null
            }
            
            val base64 = FileInputStream(dataFile).use { String(it.readBytes()) }
            val mimeType = FileInputStream(metaFile).use { String(it.readBytes()) }
            
            return ImageData(base64, mimeType)
        } catch (e: Exception) {
            AppLogger.e(TAG, "fromimagefailed: $id", e)
            return null
        }
    }
    
    /**
     */
    @Synchronized
    fun preloadFromDisk() {
        loadAllFromDisk()
    }

    @Synchronized
    private fun loadAllFromDisk() {
        if (cacheDir == null || !cacheDir!!.exists()) return
        
        try {
            val files = cacheDir!!.listFiles { file -> file.extension == "dat" } ?: return
            
            var loadedCount = 0
            for (file in files) {
                val id = file.nameWithoutExtension
                val imageData = loadFromDisk(id)
                if (imageData != null) {
                    imagePool[id] = imageData
                    loadedCount++
                }
            }
            
            AppLogger.d(TAG, "from $loadedCount imagetomemory")
        } catch (e: Exception) {
            AppLogger.e(TAG, "fromimagefailed", e)
        }
    }
    
    /**
     */
    private fun deleteFromDisk(id: String) {
        if (cacheDir == null) return
        
        try {
            val dataFile = File(cacheDir, "$id.dat")
            val metaFile = File(cacheDir, "$id.meta")
            
            dataFile.delete()
            metaFile.delete()
            
            AppLogger.d(TAG, "fromdeleteimage: $id")
        } catch (e: Exception) {
            AppLogger.e(TAG, "fromdeleteimagefailed: $id", e)
        }
    }
    
    /**
     */
    private fun clearDiskCache() {
        if (cacheDir == null || !cacheDir!!.exists()) return
        
        try {
            cacheDir!!.listFiles()?.forEach { it.delete() }
            AppLogger.d(TAG, "alreadyclearnullcache")
        } catch (e: Exception) {
            AppLogger.e(TAG, "clearnullcachefailed", e)
        }
    }
}

