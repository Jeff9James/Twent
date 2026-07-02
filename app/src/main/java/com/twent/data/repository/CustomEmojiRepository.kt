package com.twent.data.repository

import android.content.Context
import android.net.Uri
import com.twent.R
import com.twent.util.AppLogger
import android.webkit.MimeTypeMap
import com.twent.data.model.CustomEmoji
import com.twent.data.preferences.CustomEmojiPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

/**
 * 
 * - filestoragein filesDir/custom_emoji/{category}/{uuid}.{ext}
 */
class CustomEmojiRepository private constructor(private val context: Context) {

    companion object {
        @Volatile
        private var INSTANCE: CustomEmojiRepository? = null

        fun getInstance(context: Context): CustomEmojiRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: CustomEmojiRepository(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }

        private const val TAG = "CustomEmojiRepository"
        private const val EMOJI_DIR = "custom_emoji"
        
        private val SUPPORTED_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp")
    }

    private val preferences = CustomEmojiPreferences.getInstance(context)

    suspend fun initializeBuiltinEmojis() = withContext(Dispatchers.IO) {
        if (preferences.isBuiltinEmojisInitialized().first()) {
            return@withContext
        }

        copyBuiltinEmojisFromAssets()
        preferences.setBuiltinEmojisInitialized(true)
        AppLogger.d(TAG, "Built-in emojis initialized successfully.")
    }

    /**
     */
    suspend fun resetToDefault() = withContext(Dispatchers.IO) {
        try {
            preferences.clearAllEmojis()
            
            val emojiDir = File(context.filesDir, EMOJI_DIR)
            if (emojiDir.exists()) {
                emojiDir.deleteRecursively()
            }
            
            copyBuiltinEmojisFromAssets()
            preferences.setBuiltinEmojisInitialized(true)
            
            AppLogger.d(TAG, "Reset to default emojis successfully.")
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error resetting to default emojis", e)
            throw e
        }
    }

    private suspend fun copyBuiltinEmojisFromAssets() {
        try {
            val emojiAssetsDir = "emoji"
            val categories = context.assets.list(emojiAssetsDir)

            if (categories.isNullOrEmpty()) {
                AppLogger.w(TAG, "No built-in emoji categories found in assets.")
                return
            }

            preferences.addCategories(categories.toList())

            categories.forEach { category ->
                val files = context.assets.list("$emojiAssetsDir/$category")
                files?.forEach { fileName ->
                    val extension = fileName.substringAfterLast('.', "")
                    if (extension.lowercase() in SUPPORTED_EXTENSIONS) {
                        val targetFileName = "${UUID.randomUUID()}.$extension"
                        val targetDir = File(context.filesDir, "$EMOJI_DIR/$category")
                        if (!targetDir.exists()) {
                            targetDir.mkdirs()
                        }
                        val targetFile = File(targetDir, targetFileName)

                        // Copy from assets to internal storage
                        context.assets.open("$emojiAssetsDir/$category/$fileName").use { input ->
                            FileOutputStream(targetFile).use { output ->
                                input.copyTo(output)
                            }
                        }

                        // Create and save metadata
                        val emoji = CustomEmoji(
                            emotionCategory = category,
                            fileName = targetFileName,
                            isBuiltInCategory = true
                        )
                        preferences.addCustomEmoji(emoji)
                    }
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error copying built-in emojis from assets", e)
            throw e
        }
    }

    /**
     * 
     */
    suspend fun addCustomEmoji(category: String, sourceUri: Uri): Result<CustomEmoji> = withContext(Dispatchers.IO) {
        try {
            val extension = getFileExtension(sourceUri) ?: return@withContext Result.failure(
                IllegalArgumentException(context.getString(R.string.emoji_cannot_determine_extension))
            )
            
            if (extension.lowercase() !in SUPPORTED_EXTENSIONS) {
                return@withContext Result.failure(
                    IllegalArgumentException(context.getString(R.string.emoji_unsupported_image_format, extension))
                )
            }

            val fileName = "${UUID.randomUUID()}.$extension"

            val categoryDir = File(context.filesDir, "$EMOJI_DIR/$category")
            if (!categoryDir.exists()) {
                categoryDir.mkdirs()
            }

            val targetFile = File(categoryDir, fileName)
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext Result.failure(
                IllegalStateException(context.getString(R.string.emoji_cannot_read_source))
            )

            val isBuiltInCategory = category in CustomEmojiPreferences.BUILTIN_EMOTIONS
            val emoji = CustomEmoji(
                emotionCategory = category,
                fileName = fileName,
                isBuiltInCategory = isBuiltInCategory
            )

            preferences.addCustomEmoji(emoji)

            AppLogger.d(TAG, "Successfully added emoji: $fileName to category: $category")
            Result.success(emoji)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error adding custom emoji", e)
            Result.failure(e)
        }
    }

    /**
     * 
     * @return Result<Unit> successorfailed
     */
    suspend fun deleteCustomEmoji(emojiId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val emoji = preferences.getCustomEmojisFlow().first()
                .find { it.id == emojiId }
                ?: return@withContext Result.failure(
                    IllegalArgumentException(context.getString(R.string.emoji_not_exist, emojiId))
                )

            // 2. deletefile
            val file = getEmojiFile(emoji)
            if (file.exists()) {
                file.delete()
                AppLogger.d(TAG, "Deleted file: ${file.absolutePath}")
            }

            preferences.deleteCustomEmoji(emojiId)

            AppLogger.d(TAG, "Successfully deleted emoji: $emojiId")
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error deleting custom emoji", e)
            Result.failure(e)
        }
    }

    /**
     * 
     * @return Result<Unit> successorfailed
     */
    suspend fun deleteCategory(category: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val emojis = preferences.getEmojisForCategory(category).first()

            emojis.forEach { emoji ->
                val file = getEmojiFile(emoji)
                if (file.exists()) {
                    file.delete()
                }
            }

            // 3. deletedirectory
            val categoryDir = File(context.filesDir, "$EMOJI_DIR/$category")
            if (categoryDir.exists()) {
                categoryDir.deleteRecursively()
            }

            preferences.deleteCategory(category)

            AppLogger.d(TAG, "Successfully deleted category: $category")
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error deleting category", e)
            Result.failure(e)
        }
    }

    /**
     * 
     * @return File fileobject
     */
    fun getEmojiFile(emoji: CustomEmoji): File {
        return File(context.filesDir, "$EMOJI_DIR/${emoji.emotionCategory}/${emoji.fileName}")
    }

    /**
     * 
     * @return Uri file:// URI
     */
    fun getEmojiUri(emoji: CustomEmoji): Uri {
        return Uri.fromFile(getEmojiFile(emoji))
    }

    /**
     */
    fun getEmojisForCategory(category: String): Flow<List<CustomEmoji>> {
        return preferences.getEmojisForCategory(category)
    }

    /**
     */
    fun getAllCategories(): Flow<List<String>> {
        return preferences.getAllCategories()
    }

    /**
     */
    fun getAllEmojis(): Flow<List<CustomEmoji>> {
        return preferences.getCustomEmojisFlow()
    }

    /**
     */
    suspend fun addCategory(categoryName: String) {
        preferences.addCategory(categoryName)
    }

    /**
     */
    private fun getFileExtension(uri: Uri): String? {
        return try {
            if ("content" == uri.scheme) {
                val mimeType = context.contentResolver.getType(uri)
                MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
            } else {
                val path = uri.path
                path?.substringAfterLast('.', "")?.takeIf { it.isNotEmpty() }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error getting file extension", e)
            null
        }
    }

    /**
     * 
     * @return true ifvalid
     */
    fun isValidCategoryName(categoryName: String): Boolean {
        return categoryName.matches(Regex("^[a-z0-9_]+$"))
    }

    /**
     */
    suspend fun categoryExists(categoryName: String): Boolean {
        return getAllCategories().first().contains(categoryName)
    }
}

