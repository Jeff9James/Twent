package com.twent.ui.features.chat.webview.workspace.editor.completion

import com.twent.ui.features.chat.webview.workspace.editor.language.LanguageFactory

/**
 */
class JavaScriptCompletionProvider : DefaultCompletionProvider() {
    private val languageSupport = LanguageFactory.getLanguageSupport("javascript")
    
    private val commonMethods = mapOf(
        "console" to listOf("log", "error", "warn", "info", "debug", "trace", "time", "timeEnd"),
        "document" to listOf("getElementById", "getElementsByClassName", "querySelector", "querySelectorAll", "createElement", "addEventListener"),
        "array" to listOf("push", "pop", "shift", "unshift", "slice", "splice", "map", "filter", "reduce", "forEach", "find", "some", "every")
    )
    
    override fun getCompletionItems(text: CharSequence, position: Int): List<CompletionItem> {
        val prefix = getPrefix(text, position)
        
        val context = getContext(text, position)
        
        return when {
            context.contains(".") -> {
                val objectName = context.substringBefore(".").trim().lowercase()
                val methodPrefix = context.substringAfter(".").trim()
                
                val methods = commonMethods[objectName] ?: return emptyList()
                
                methods.filter { it.startsWith(methodPrefix) }
                    .map { 
                        CompletionItem(
                            label = it,
                            insertText = it,
                            kind = CompletionItemKind.METHOD
                        )
                    }
            }
            
            prefix.isNotEmpty() -> {
                val completions = mutableListOf<CompletionItem>()
                
                languageSupport?.getKeywords()?.filter { it.startsWith(prefix) }?.forEach {
                    completions.add(CompletionItem(
                        label = it,
                        insertText = it,
                        kind = CompletionItemKind.KEYWORD
                    ))
                }
                
                // addbuilt-infunction
                languageSupport?.getBuiltInFunctions()?.filter { it.startsWith(prefix) }?.forEach {
                    completions.add(CompletionItem(
                        label = it,
                        insertText = it,
                        kind = CompletionItemKind.FUNCTION
                    ))
                }
                
                // addbuilt-invariables
                languageSupport?.getBuiltInVariables()?.filter { it.startsWith(prefix) }?.forEach {
                    completions.add(CompletionItem(
                        label = it,
                        insertText = it,
                        kind = CompletionItemKind.VARIABLE
                    ))
                }
                
                if ("fun".startsWith(prefix)) {
                    completions.add(CompletionItem(
                        label = "function",
                        insertText = "function ${1}(${2}) {\n  ${3}\n}",
                        kind = CompletionItemKind.SNIPPET
                    ))
                }
                
                if ("if".startsWith(prefix)) {
                    completions.add(CompletionItem(
                        label = "if",
                        insertText = "if (${1}) {\n  ${2}\n}",
                        kind = CompletionItemKind.SNIPPET
                    ))
                }
                
                val variables = extractVariables(text.toString())
                variables.filter { it.startsWith(prefix) }.forEach {
                    completions.add(CompletionItem(
                        label = it,
                        insertText = it,
                        kind = CompletionItemKind.VARIABLE
                    ))
                }
                
                completions
            }
            
            else -> emptyList()
        }
    }
    
    /**
     * getcurrentcontext
     */
    private fun getContext(text: CharSequence, position: Int): String {
        if (position <= 0) return ""
        
        var start = position - 1
        while (start >= 0 && text[start] != ' ' && text[start] != '\n' && text[start] != ';') {
            start--
        }
        
        return if (start < position - 1) {
            text.subSequence(start + 1, position).toString()
        } else {
            ""
        }
    }
    
    override fun getTriggerCharacters(): Set<Char> = setOf('.', '(')
    
    /**
     */
    override fun extractVariables(text: String): List<String> {
        val variables = mutableListOf<String>()
        
        val varPattern = "\\b(var|let|const)\\s+([a-zA-Z_$][a-zA-Z0-9_$]*)".toRegex()
        varPattern.findAll(text).forEach { matchResult ->
            val varName = matchResult.groupValues[2]
            if (varName.isNotEmpty()) {
                variables.add(varName)
            }
        }
        
        val funcPattern = "\\bfunction\\s+([a-zA-Z_$][a-zA-Z0-9_$]*)".toRegex()
        funcPattern.findAll(text).forEach { matchResult ->
            val funcName = matchResult.groupValues[1]
            if (funcName.isNotEmpty()) {
                variables.add(funcName)
            }
        }
        
        // functionparametersmode: function name(param1, param2)
        val paramPattern = "\\bfunction\\s+(?:[a-zA-Z_$][a-zA-Z0-9_$]*)?\\s*\\(([^)]*)\\)".toRegex()
        paramPattern.findAll(text).forEach { matchResult ->
            val params = matchResult.groupValues[1].split(",")
            params.forEach { param ->
                val trimmedParam = param.trim()
                if (trimmedParam.isNotEmpty() && trimmedParam.matches("[a-zA-Z_$][a-zA-Z0-9_$]*".toRegex())) {
                    variables.add(trimmedParam)
                }
            }
        }
        
        return variables
    }
} 