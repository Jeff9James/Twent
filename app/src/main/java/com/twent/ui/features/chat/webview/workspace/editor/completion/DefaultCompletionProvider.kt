package com.twent.ui.features.chat.webview.workspace.editor.completion

/**
 */
open class DefaultCompletionProvider : CompletionProvider {
    override fun getCompletionItems(text: CharSequence, position: Int): List<CompletionItem> {
        val prefix = getPrefix(text, position)
        if (prefix.isEmpty()) return emptyList()
        
        val variables = extractVariables(text.toString())
        
        return variables
            .filter { it.startsWith(prefix) }
            .map { 
                CompletionItem(
                    label = it,
                    insertText = it,
                    kind = CompletionItemKind.VARIABLE
                )
            }
    }
    
    /**
     */
    protected open fun extractVariables(text: String): List<String> {
        val variables = mutableListOf<String>()
        val variablePattern = "\\b(var|let|const|val)\\s+([a-zA-Z_][a-zA-Z0-9_]*)".toRegex()
        
        variablePattern.findAll(text).forEach { matchResult ->
            val variableName = matchResult.groupValues[2]
            if (variableName.isNotEmpty()) {
                variables.add(variableName)
            }
        }
        
        return variables
    }
} 