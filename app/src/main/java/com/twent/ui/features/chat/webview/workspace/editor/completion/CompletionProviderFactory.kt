package com.twent.ui.features.chat.webview.workspace.editor.completion

/**
 */
object CompletionProviderFactory {
    /**
     */
    fun getProvider(language: String): CompletionProvider {
        return when (language.lowercase()) {
            "javascript" -> JavaScriptCompletionProvider()
            "kotlin" -> KotlinCompletionProvider()
            "html" -> HtmlCompletionProvider()
            else -> DefaultCompletionProvider()
        }
    }
} 