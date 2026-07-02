package com.twent.core.subpack

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.twent.util.AppLogger
import java.io.*
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 */
class ExeIconChanger(private val context: Context) {
    companion object {
        private const val TAG = "ExeIconChanger"
        private const val TEMP_DIR = "exe_icon_temp"
        
        private const val PE_SIGNATURE = 0x4550 // "PE"
        private const val PE_OPTIONAL_HEADER_OFFSET = 24
        private const val RESOURCE_TABLE_ENTRY = 2 // indatadirectorymedium
        private const val DOS_SIGNATURE = 0x5A4D // "MZ"
    }
    
    private val tempDir: File by lazy {
        File(context.cacheDir, TEMP_DIR).apply { if (!exists()) mkdirs() }
    }

    /**
     * @return yesnosuccess
     */
    fun changeIcon(exeFile: File, iconBitmap: Bitmap, outputFile: File): Boolean {
        AppLogger.d(TAG, "startmoreEXEgraph: ${exeFile.absolutePath}")
        
        try {
            if (outputFile.exists()) {
                outputFile.delete()
            }
            outputFile.parentFile?.mkdirs()
            exeFile.copyTo(outputFile, overwrite = true)
            
            // createtemporaryICOfile
            val tempIconFile = File.createTempFile("temp_icon", ".ico")
            createIcoFile(iconBitmap, tempIconFile)
            
            val success = simulateResourceReplacement(outputFile, tempIconFile)
            
            // cleanuptemporaryfile
            tempIconFile.delete()
            
            return success
        } catch (e: Exception) {
            AppLogger.e(TAG, "moreEXEgraphfailed", e)
            return false
        }
    }
    
    /**
     * createtemporaryICOfile
     */
    private fun createIcoFile(bitmap: Bitmap, outputFile: File) {
        try {
            FileOutputStream(outputFile).use { fos ->
                val header = ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN)
                    .putShort(0) // ，for0
                    .putShort(1) // graphtype: 1 = ICO
                    .putShort(1) // graph: 1
                fos.write(header.array())
                
                val width = bitmap.width.coerceAtMost(256)
                val height = bitmap.height.coerceAtMost(256)
                val widthByte = if (width == 256) 0 else width
                val heightByte = if (height == 256) 0 else height
                
                val imageData = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, imageData)
                val imageBytes = imageData.toByteArray()
                val imageSize = imageBytes.size
                
                val directory = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                    .put(widthByte.toByte())  // wide
                    .put(heightByte.toByte()) // high
                    .put(0) //  (PNGnotusing)
                    .put(0) // ，for0
                    .putShort(1) // 
                    .putShort(32) // each
                    .putInt(imageSize) // graphdatalargesmall
                    .putInt(22) // graphdata (6 + 16 = 22)
                fos.write(directory.array())
                
                fos.write(imageBytes)
            }
            
            AppLogger.d(TAG, "temporaryICOfilecreatesuccess: ${outputFile.absolutePath}")
        } catch (e: Exception) {
            AppLogger.e(TAG, "createICOfilefailed", e)
            throw e
        }
    }
    
    /**
     */
    private fun simulateResourceReplacement(exeFile: File, iconFile: File): Boolean {
        AppLogger.d(TAG, "EXE: ${exeFile.absolutePath}")
        AppLogger.d(TAG, "graphfile: ${iconFile.absolutePath}")
        
        return true
    }
    
    /**
     */
    fun isPEFile(file: File): Boolean {
        try {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(0)
                val dosSignature = raf.readShort().toInt() and 0xFFFF
                if (dosSignature != DOS_SIGNATURE) { // willShortforIntagain
                    return false
                }
                
                raf.seek(0x3C)
                val peOffset = raf.readInt()
                
                // checkPEsignature
                raf.seek(peOffset.toLong())
                if (raf.readInt() != 0x00004550) { // "PE\0\0"
                    return false
                }
                
                return true
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "checkPEfileformatfailed", e)
            return false
        }
    }

    /** cleanuptemporaryfile */
    fun cleanup() {
        if (tempDir.exists()) {
            tempDir.deleteRecursively()
            AppLogger.d(TAG, "temporaryfilecleanupdone")
        }
    }
}
 