package com.twent.ui.features.chat.webview.workspace.editor.language

/**
 */
object LanguageFactory {
    /**
     */
    fun init() {
        JavaScriptSupport
        KotlinSupport
        HtmlSupport
        
        LanguageSupportRegistry.init()
    }
    
    /**
     */
    fun getLanguageSupportForFile(fileName: String): LanguageSupport? {
        return LanguageSupportRegistry.getLanguageSupportForFile(fileName)
    }
    
    /**
     */
    fun getLanguageSupport(language: String): LanguageSupport? {
        return LanguageSupportRegistry.getLanguageSupport(language)
    }
    
    /**
     */
    fun getSupportedLanguages(): Set<String> {
        return LanguageSupportRegistry.getSupportedLanguages()
    }
} 