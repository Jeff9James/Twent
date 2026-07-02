package com.twent.core.subpack

import android.content.Context
import com.twent.R
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.twent.util.AssetCopyUtils
import java.io.File
import java.io.InputStream

class ExeEditor
private constructor(
        private val context: Context,
        private val exeFile: File,
        private val exeIconChanger: ExeIconChanger
) {
    companion object {
        private const val TAG = "ExeEditor"

        /**
         * @param context context
         */
        @JvmStatic
        fun fromAsset(context: Context, assetPath: String): ExeEditor {
            val fileName = assetPath.substringAfterLast('/')
            val outputFile = File(context.cacheDir, "exe_editor_$fileName")
            val exeFile = AssetCopyUtils.copyAssetToFile(context, assetPath, outputFile, overwrite = true)
            val exeIconChanger = ExeIconChanger(context)
            return ExeEditor(context, exeFile, exeIconChanger)
        }

        /**
         * @param context context
         * @param exeFile EXEfile
         */
        @JvmStatic
        fun fromFile(context: Context, exeFile: File): ExeEditor {
            val exeIconChanger = ExeIconChanger(context)
            return ExeEditor(context, exeFile, exeIconChanger)
        }

        /**
         * @param context context
         * @param exeFilePath EXEfile path
         */
        @JvmStatic
        fun fromPath(context: Context, exeFilePath: String): ExeEditor {
            val exeFile = File(exeFilePath)
            return fromFile(context, exeFile)
        }

        /**
         * @param context context
         * @return cachefile
         */
    }

    private var newIconBitmap: Bitmap? = null
    private var outputFile: File? = null

    /**
     */
    fun changeIcon(iconBitmap: Bitmap): ExeEditor {
        this.newIconBitmap = iconBitmap
        return this
    }

    /**
     */
    fun changeIcon(iconInputStream: InputStream): ExeEditor {
        val bitmap = BitmapFactory.decodeStream(iconInputStream)
        return changeIcon(bitmap)
    }

    /**
     */
    fun changeIconFromAsset(iconAssetPath: String): ExeEditor {
        context.assets.open(iconAssetPath).use { input ->
            return changeIcon(input)
        }
    }

    /**
     * settingsoutputfile
     * @param outputFile outputfile
     */
    fun setOutput(outputFile: File): ExeEditor {
        this.outputFile = outputFile
        return this
    }

    /**
     * settingsoutputfile path
     * @param outputPath outputfile path
     */
    fun setOutput(outputPath: String): ExeEditor {
        return setOutput(File(outputPath))
    }

    /**
     */
    fun process(): File {
        if (newIconBitmap == null) {
            throw IllegalStateException(context.getString(R.string.exe_editor_change_icon_first))
        }

        // confirmoutputfile
        val outputExeFile =
                if (outputFile != null) {
                    outputFile!!
                } else {
                    File(context.cacheDir, "modified_${exeFile.name}")
                }

        if (!exeIconChanger.changeIcon(exeFile, newIconBitmap!!, outputExeFile)) {
            throw RuntimeException(context.getString(R.string.exe_editor_change_icon_failed))
        }

        return outputExeFile
    }

    /** cleanuptemporaryfile */
    fun cleanup() {
        exeIconChanger.cleanup()
        newIconBitmap?.recycle()
        newIconBitmap = null
    }
}
