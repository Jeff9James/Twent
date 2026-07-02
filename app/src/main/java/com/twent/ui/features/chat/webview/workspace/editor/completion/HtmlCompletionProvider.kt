package com.twent.ui.features.chat.webview.workspace.editor.completion

/**
 */
class HtmlCompletionProvider : DefaultCompletionProvider() {
    // HTMLtag
    private val htmlTags = listOf(
        "html", "head", "body", "div", "span", "p", "h1", "h2", "h3", "h4", "h5", "h6",
        "a", "img", "ul", "ol", "li", "table", "tr", "td", "th", "form", "input", "button",
        "select", "option", "textarea", "script", "style", "link", "meta", "title", "section",
        "article", "header", "footer", "nav", "aside", "main", "canvas", "video", "audio"
    )
    
    // HTMLproperty
    private val htmlAttributes = listOf(
        "id", "class", "style", "href", "src", "alt", "width", "height", "type", "value",
        "placeholder", "name", "action", "method", "target", "rel", "onclick", "onchange",
        "onsubmit", "onload", "title", "disabled", "checked", "selected", "required", "readonly"
    )
    
    override fun getCompletionItems(text: CharSequence, position: Int): List<CompletionItem> {
        val prefix = getPrefix(text, position)
        if (prefix.isEmpty()) return emptyList()
        
        val completions = mutableListOf<CompletionItem>()
        
        val isInTagContext = isInTagContext(text, position)
        val isInAttributeContext = isInAttributeContext(text, position)
        
        when {
            isInTagContext && !isInAttributeContext -> {
                htmlTags.filter { it.startsWith(prefix) }.forEach {
                    completions.add(CompletionItem(
                        label = it,
                        insertText = it,
                        kind = CompletionItemKind.KEYWORD
                    ))
                }
            }
            
            isInAttributeContext -> {
                htmlAttributes.filter { it.startsWith(prefix) }.forEach {
                    completions.add(CompletionItem(
                        label = it,
                        insertText = "$it=\"$1\"",
                        kind = CompletionItemKind.PROPERTY
                    ))
                }
            }
            
            else -> {
                htmlTags.filter { it.startsWith(prefix) }.forEach {
                    completions.add(CompletionItem(
                        label = it,
                        insertText = "<$it>$1</$it>",
                        kind = CompletionItemKind.SNIPPET
                    ))
                }
                
                val idAndClasses = extractIdAndClasses(text.toString())
                idAndClasses.filter { it.startsWith(prefix) }.forEach {
                    completions.add(CompletionItem(
                        label = it,
                        insertText = it,
                        kind = CompletionItemKind.VARIABLE
                    ))
                }
            }
        }
        
        return completions
    }
    
    /**
     * e.g.: <div |> backtrue
     */
    private fun isInTagContext(text: CharSequence, position: Int): Boolean {
        if (position <= 0) return false
        
        var start = position - 1
        var foundOpenBracket = false
        
        while (start >= 0) {
            when (text[start]) {
                '>' -> return false // toendendtag，notintaginternal
                '<' -> {
                    foundOpenBracket = true
                    break
                }
            }
            start--
        }
        
        return foundOpenBracket
    }
    
    /**
     * e.g.: <div cl|> backtrue
     */
    private fun isInAttributeContext(text: CharSequence, position: Int): Boolean {
        if (position <= 0) return false
        if (!isInTagContext(text, position)) return false
        
        var start = position - 1
        
        while (start >= 0) {
            val c = text[start]
            if (c == '<') return false // totagstart，descriptionalsointagmedium
            if (c == ' ') return true // tonull，descriptioninpropertycontextmedium
            start--
        }
        
        return false
    }
    
    /**
     */
    private fun extractIdAndClasses(text: String): List<String> {
        val result = mutableListOf<String>()
        
        val idPattern = "id=[\"']([^\"']+)[\"']".toRegex()
        idPattern.findAll(text).forEach { matchResult ->
            val id = matchResult.groupValues[1]
            if (id.isNotEmpty()) {
                result.add(id)
                result.add("#$id") // addCSSselect
            }
        }
        
        val classPattern = "class=[\"']([^\"']+)[\"']".toRegex()
        classPattern.findAll(text).forEach { matchResult ->
            val classNames = matchResult.groupValues[1].split(" ")
            classNames.forEach { className ->
                if (className.isNotEmpty()) {
                    result.add(className)
                    result.add(".$className") // addCSSselect
                }
            }
        }
        
        return result
    }
    
    override fun getTriggerCharacters(): Set<Char> = setOf('<', ' ', '"', '\'', '.')
    
    override fun getPrefix(text: CharSequence, position: Int): String {
        if (position <= 0) return ""
        
        var start = position - 1
        while (start >= 0 && (text[start].isLetterOrDigit() || text[start] == '_' || text[start] == '-' || text[start] == '#' || text[start] == '.')) {
            start--
        }
        
        return if (start < position - 1) {
            text.subSequence(start + 1, position).toString()
        } else {
            ""
        }
    }
} 