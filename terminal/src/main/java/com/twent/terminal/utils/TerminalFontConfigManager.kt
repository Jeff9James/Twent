package com.twent.terminal.utils

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import com.twent.terminal.view.canvas.RenderConfig
import com.twent.terminal.R
import java.io.File

/**
 */
class TerminalFontConfigManager private constructor(context: Context) {
    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(
        "terminal_font_prefs",
        Context.MODE_PRIVATE
    )
    
    companion object {
        private const val KEY_FONT_SIZE = "font_size"
        private const val KEY_FONT_PATH = "font_path"
        private const val KEY_FONT_NAME = "font_name"
        private const val KEY_TARGET_FPS = "target_fps"
        
        private const val DEFAULT_FONT_SIZE = 42f
        private const val DEFAULT_TARGET_FPS = 60
        private const val MIN_TARGET_FPS = 15
        private const val MAX_TARGET_FPS = 120
        
        @Volatile
        private var INSTANCE: TerminalFontConfigManager? = null
        
        fun getInstance(context: Context): TerminalFontConfigManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TerminalFontConfigManager(context.applicationContext).also { 
                    INSTANCE = it 
                }
            }
        }
    }

    /**
     */
    fun loadRenderConfig(): RenderConfig {
        return RenderConfig(
            fontSize = getFontSize(),
            typeface = loadTypeface(),
            targetFps = getTargetFps()
        )
    }

    /**
     *
     */
    private fun loadTypeface(): Typeface {
        val fontPath = getFontPath()
        val fontName = getFontName()

        return try {
            fontPath?.let { path ->
                val file = File(path)
                if (file.exists() && file.isFile) {
                    return Typeface.createFromFile(file)
                }
            }

            fontName?.let { name ->
                return when (name.lowercase()) {
                    "monospace", "mono" -> Typeface.MONOSPACE
                    "serif" -> Typeface.SERIF
                    "sans-serif", "sans" -> Typeface.SANS_SERIF
                    else -> Typeface.create(name, Typeface.NORMAL)
                }
            }

            appContext.resources.getFont(R.font.jetbrains_mono_nerd_font_regular)
        } catch (e: Exception) {
            Typeface.MONOSPACE
        }
    }

    /**
     */
    fun getFontSize(): Float {
        return prefs.getFloat(KEY_FONT_SIZE, DEFAULT_FONT_SIZE)
    }
    
    /**
     */
    fun setFontSize(size: Float) {
        prefs.edit().putFloat(KEY_FONT_SIZE, size).apply()
    }
    
    /**
     */
    fun getFontPath(): String? {
        val path = prefs.getString(KEY_FONT_PATH, null)
        return if (path.isNullOrBlank()) null else path
    }
    
    /**
     */
    fun setFontPath(path: String?) {
        prefs.edit().putString(KEY_FONT_PATH, path).apply()
    }
    
    /**
     */
    fun getFontName(): String? {
        val name = prefs.getString(KEY_FONT_NAME, null)
        return if (name.isNullOrBlank()) null else name
    }
    
    /**
     */
    fun setFontName(name: String?) {
        prefs.edit().putString(KEY_FONT_NAME, name).apply()
    }

    /**
     */
    fun getTargetFps(): Int {
        return prefs.getInt(KEY_TARGET_FPS, DEFAULT_TARGET_FPS)
            .coerceIn(MIN_TARGET_FPS, MAX_TARGET_FPS)
    }

    /**
     */
    fun setTargetFps(fps: Int) {
        prefs.edit()
            .putInt(KEY_TARGET_FPS, fps.coerceIn(MIN_TARGET_FPS, MAX_TARGET_FPS))
            .apply()
    }
    
    /**
     */
    fun resetToDefault() {
        prefs.edit()
            .remove(KEY_FONT_SIZE)
            .remove(KEY_FONT_PATH)
            .remove(KEY_FONT_NAME)
            .remove(KEY_TARGET_FPS)
            .apply()
    }
}

