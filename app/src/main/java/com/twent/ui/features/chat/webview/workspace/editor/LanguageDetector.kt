package com.twent.ui.features.chat.webview.workspace.editor

/**
 */
object LanguageDetector {
    /**
     */
    fun detectLanguage(fileName: String): String {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        
        return when (extension) {
            // Kotlin
            "kt", "kts" -> "kotlin"
            
            // Java
            "java" -> "java"
            
            // JavaScript
            "js", "mjs" -> "javascript"
            
            // TypeScript
            "ts", "tsx" -> "typescript"
            
            // HTML
            "html", "htm", "xhtml" -> "html"
            
            // CSS
            "css", "scss", "sass", "less" -> "css"
            
            // XML
            "xml", "svg", "xsd", "xsl" -> "xml"
            
            // JSON
            "json" -> "json"
            
            // Markdown
            "md", "markdown" -> "markdown"
            
            // Python
            "py", "pyw", "pyc" -> "python"
            
            // C/C++
            "c", "cpp", "cc", "h", "hpp" -> "cpp"
            
            // C#
            "cs" -> "csharp"
            
            // PHP
            "php", "phtml" -> "php"
            
            // Ruby
            "rb", "rbw" -> "ruby"
            
            // Go
            "go" -> "go"
            
            // Rust
            "rs" -> "rust"
            
            // Swift
            "swift" -> "swift"
            
            // Dart
            "dart" -> "dart"
            
            // Shell
            "sh", "bash", "zsh" -> "shell"
            
            // SQL
            "sql" -> "sql"
            
            // YAML
            "yml", "yaml" -> "yaml"
            
            // other
            else -> "text"
        }
    }
} 