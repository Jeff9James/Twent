package com.twent.util

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.twent.data.preferences.preferencesManager
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

object LocaleUtils {

    const val AUTO_LANGUAGE_CODE = "system"

    /**
     */
    data class Language(val code: String, val displayName: String, val nativeName: String)

    fun getSupportedLanguages(): List<Language> {
        return listOf(
                Language(AUTO_LANGUAGE_CODE, "Follow system", "follow system"),
                Language("zh", "Chinese", "Chinese"),
                Language("en", "English", "English")
                )
    }

    /**
     *
     */
    fun getLocalizedContext(context: Context): Context {
        val lang = getCurrentLanguage(context)
        val locale = if (lang.isNotEmpty() && lang != AUTO_LANGUAGE_CODE) {
            Locale(lang)
        } else {
            val systemLanguage = getCurrentSystemLanguage(context)
            Locale(systemLanguage)
        }

        val configuration = Configuration(context.resources.configuration)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            configuration.setLocale(locale)
            val localeList = LocaleList(locale)
            configuration.setLocales(localeList)
        } else {
            @Suppress("DEPRECATION")
            configuration.setLocale(locale)
        }

        return context.createConfigurationContext(configuration)
    }

    /**
     * @param context context
     */
    fun getCurrentLanguage(context: Context): String {
        try {
            val manager = runCatching { preferencesManager }.getOrNull()
            if (manager != null) {
                val savedLanguage = manager.getCurrentLanguage()
                if (savedLanguage.isNotEmpty() && savedLanguage != AUTO_LANGUAGE_CODE) {
                    return savedLanguage
                }
            }
        } catch (e: Exception) {
        }

        return getCurrentSystemLanguage(context)
    }

    private fun getCurrentSystemLanguage(context: Context): String {
        val currentLocale =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    context.resources.configuration.locales.get(0)
                } else {
                    context.resources.configuration.locale
                }

        return currentLocale.language
    }

    /**
     * @param context context
     */
    fun setAppLanguage(context: Context, languageCode: String) {
        
        try {
            val manager = runCatching { preferencesManager }.getOrNull()
            if (manager != null) {
                runBlocking(Dispatchers.IO) {
                    manager.saveAppLanguage(languageCode)
                }
            }
        } catch (e: Exception) {
        }

        val localeToSet = if (languageCode == AUTO_LANGUAGE_CODE) {
            val systemLanguage = getCurrentSystemLanguage(context)
            Locale(systemLanguage)
        } else {
            Locale(languageCode)
        }
        
        Locale.setDefault(localeToSet)
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Android 13+ usingAppCompatDelegate API
            val localeList = LocaleListCompat.create(localeToSet)
            AppCompatDelegate.setApplicationLocales(localeList)
        } else {
            try {
                val config = Configuration(context.resources.configuration)
                
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    val localeList = LocaleList(localeToSet)
                    LocaleList.setDefault(localeList)
                    config.setLocales(localeList)
                } else {
                    config.locale = localeToSet
                }
                
                @Suppress("DEPRECATION")
                context.resources.updateConfiguration(config, context.resources.displayMetrics)
                
                try {
                    val ctx = context.applicationContext
                    if (ctx is ContextWrapper) {
                        val baseContext = ctx.baseContext
                        if (baseContext != null) {
                            @Suppress("DEPRECATION")
                            baseContext.resources.updateConfiguration(
                                config, 
                                baseContext.resources.displayMetrics
                            )
                        }
                    }
                } catch (e: Exception) {
                }
            } catch (e: Exception) {
            }
        }
    }
}
