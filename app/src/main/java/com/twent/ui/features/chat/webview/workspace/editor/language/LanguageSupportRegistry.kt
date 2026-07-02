package com.twent.ui.features.chat.webview.workspace.editor.language

/**
 */
object LanguageSupportRegistry {
    private val languageSupports = mutableMapOf<String, LanguageSupport>()
    private val extensionMap = mutableMapOf<String, String>()
    
    /**
     */
    fun register(languageSupport: LanguageSupport) {
        val name = languageSupport.getName().lowercase()
        languageSupports[name] = languageSupport
        
        for (extension in languageSupport.getFileExtensions()) {
            extensionMap[extension.lowercase()] = name
        }
    }
    
    /**
     */
    fun getLanguageSupport(language: String): LanguageSupport? {
        return languageSupports[language.lowercase()]
    }
    
    /**
     */
    fun getLanguageSupportForFile(fileName: String): LanguageSupport? {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        val language = extensionMap[extension] ?: return null
        return languageSupports[language]
    }
    
    /**
     */
    fun getSupportedLanguages(): Set<String> {
        return languageSupports.keys
    }
    
    /**
     */
    fun init() {
    }
} 