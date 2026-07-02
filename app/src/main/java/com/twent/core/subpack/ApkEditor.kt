package com.twent.core.subpack

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.twent.R
import com.twent.util.AppLogger
import com.twent.util.AssetCopyUtils
import java.io.File
import java.io.InputStream

class ApkEditor
private constructor(
        private val context: Context,
        private val apkFile: File,
        private val apkReverseEngineer: ApkReverseEngineer
) {
    companion object {
        private const val TAG = "ApkEditor"

        /**
         * @param context context
         */
        @JvmStatic
        fun fromAsset(context: Context, assetPath: String): ApkEditor {
            val fileName = assetPath.substringAfterLast('/')
            val outputFile = File(context.cacheDir, "apk_editor_$fileName")
            val apkFile = AssetCopyUtils.copyAssetToFile(context, assetPath, outputFile, overwrite = true)
            val apkReverseEngineer = ApkReverseEngineer(context)
            return ApkEditor(context, apkFile, apkReverseEngineer)
        }

        /**
         * @param context context
         * @param apkFile APKfile
         */
        @JvmStatic
        fun fromFile(context: Context, apkFile: File): ApkEditor {
            val apkReverseEngineer = ApkReverseEngineer(context)
            return ApkEditor(context, apkFile, apkReverseEngineer)
        }

        /**
         * @param context context
         * @param apkFilePath APKfile path
         */
        @JvmStatic
        fun fromPath(context: Context, apkFilePath: String): ApkEditor {
            val apkFile = File(apkFilePath)
            return fromFile(context, apkFile)
        }

        /**
         * @param context context
         * @return cachefile
         */
    }

    private var newPackageName: String? = null
    private var newAppName: String? = null
    private var newVersionName: String? = null
    private var newVersionCode: String? = null
    private var newIconBitmap: Bitmap? = null

    private var keyStoreFile: File? = null
    private var keyStorePassword: String? = null
    private var keyAlias: String? = null
    private var keyPassword: String? = null

    private var outputFile: File? = null

    /**
     */
    fun changePackageName(packageName: String): ApkEditor {
        this.newPackageName = packageName
        return this
    }

    /**
     * @param appName newappname
     */
    fun changeAppName(appName: String): ApkEditor {
        this.newAppName = appName
        return this
    }

    /**
     */
    fun changeVersionName(versionName: String): ApkEditor {
        this.newVersionName = versionName
        return this
    }

    /**
     */
    fun changeVersionCode(versionCode: String): ApkEditor {
        this.newVersionCode = versionCode
        return this
    }

    /**
     */
    fun changeIcon(iconBitmap: Bitmap): ApkEditor {
        this.newIconBitmap = iconBitmap
        return this
    }

    /**
     */
    fun changeIcon(iconInputStream: InputStream): ApkEditor {
        val bitmap = BitmapFactory.decodeStream(iconInputStream)
        return changeIcon(bitmap)
    }

    /**
     */
    fun changeIconFromAsset(iconAssetPath: String): ApkEditor {
        context.assets.open(iconAssetPath).use { input ->
            return changeIcon(input)
        }
    }

    /**
     * settingssignatureinformation
     * @param keyPassword keypassword
     */
    fun withSignature(
            keyStoreFile: File,
            keyStorePassword: String,
            keyAlias: String,
            keyPassword: String
    ): ApkEditor {
        this.keyStoreFile = keyStoreFile
        this.keyStorePassword = keyStorePassword
        this.keyAlias = keyAlias
        this.keyPassword = keyPassword
        return this
    }

    /**
     * settingsoutputfile
     * @param outputFile outputfile
     */
    fun setOutput(outputFile: File): ApkEditor {
        this.outputFile = outputFile
        return this
    }

    /**
     * settingsoutputfile path
     * @param outputPath outputfile path
     */
    fun setOutput(outputPath: String): ApkEditor {
        return setOutput(File(outputPath))
    }

    /**
     */
    fun repackWithWebContent(webContentDir: File): File {
        if (!webContentDir.exists() || !webContentDir.isDirectory) {
            throw IllegalArgumentException("webContentDir is missing or not a directory: ${webContentDir.absolutePath}")
        }

        val unsignedOutputFile =
                if (outputFile != null) {
                    outputFile!!
                } else {
                    File(context.cacheDir, "unsigned_${apkFile.name}")
                }

        if (!apkReverseEngineer.repackageApkWithWebContent(
                        apkFile,
                        unsignedOutputFile,
                        webContentDir,
                        newPackageName,
                        newAppName,
                        newVersionName,
                        newVersionCode,
                        newIconBitmap
                )
        ) {
            throw RuntimeException(context.getString(R.string.apk_editor_repack_failed))
        }

        return unsignedOutputFile
    }

    /**
     */
    fun repackAndSignWithWebContent(webContentDir: File): File {
        val unsignedApk = repackWithWebContent(webContentDir)

        AppLogger.d(TAG, "notsignatureAPKdonesuccess: ${unsignedApk.absolutePath}, filelargesmall: ${unsignedApk.length()}")

        if (!unsignedApk.exists() || unsignedApk.length() == 0L) {
            throw RuntimeException(context.getString(R.string.apk_editor_unsigned_apk_not_found, unsignedApk.absolutePath))
        }

        if (keyStoreFile == null ||
                        keyStorePassword == null ||
                        keyAlias == null ||
                        keyPassword == null
        ) {
            throw IllegalStateException(context.getString(R.string.apk_editor_signature_incomplete))
        }

        val signedOutputFile = if (outputFile != null) {
            File(unsignedApk.parentFile, "to_sign_${System.currentTimeMillis()}_${unsignedApk.name}")
        } else {
            File(context.cacheDir, "signed_${apkFile.name}")
        }

        AppLogger.d(TAG, "startsignatureAPK，input: ${unsignedApk.absolutePath}, output: ${signedOutputFile.absolutePath}")

        val signResult = apkReverseEngineer.signApk(
                unsignedApk,
                keyStoreFile!!,
                keyStorePassword!!,
                keyAlias!!,
                keyPassword!!,
                signedOutputFile
        )

        if (!signResult.first) {
            val errorMessage = signResult.second ?: context.getString(R.string.apk_editor_unknown_sign_error)
            throw RuntimeException(context.getString(R.string.apk_editor_sign_failed, errorMessage))
        }

        val finalOutputFile = if (outputFile != null && signedOutputFile.exists()) {
            outputFile!!.parentFile?.mkdirs()

            if (outputFile!!.exists()) {
                outputFile!!.delete()
            }

            signedOutputFile.inputStream().use { input ->
                outputFile!!.outputStream().use { output -> input.copyTo(output) }
            }

            signedOutputFile.delete()

            AppLogger.d(TAG, "alreadywillsignaturebackAPKfromtemporaryfilecopytooutput: ${outputFile!!.absolutePath}")
            outputFile!!
        } else {
            signedOutputFile
        }

        AppLogger.d(TAG, "APKsignaturedone: ${finalOutputFile.absolutePath}, filelargesmall: ${finalOutputFile.length()}section")
        return finalOutputFile
    }

    /** cleanuptemporaryfile */
    fun cleanup() {
        newIconBitmap?.recycle()
        newIconBitmap = null
    }
}
