package com.twent.util

import com.twent.util.AppLogger
import java.io.File

/**
 */
object SyntaxCheckUtil {
    private const val TAG = "SyntaxCheckUtil"

    /**
     */
    data class SyntaxError(
        val line: Int,
        val column: Int,
        val message: String,
        val severity: Severity = Severity.ERROR
    ) {
        enum class Severity {
            ERROR,
            WARNING
        }

        override fun toString(): String {
            return "Line $line:$column - ${severity.name}: $message"
        }
    }

    /**
     */
    data class SyntaxCheckResult(
        val filePath: String,
        val fileType: String,
        val errors: List<SyntaxError>,
        val hasErrors: Boolean = errors.any { it.severity == SyntaxError.Severity.ERROR }
    ) {
        override fun toString(): String {
            if (errors.isEmpty()) {
                return "✓ $filePath: No syntax errors found"
            }

            val sb = StringBuilder()
            sb.appendLine("Syntax check for $filePath ($fileType):")
            sb.appendLine("Found ${errors.size} issue(s):")
            errors.forEach { error ->
                sb.appendLine("  ${error}")
            }
            return sb.toString()
        }
    }

    /**
     * @param filePath file path
     * @param content filecontent
     */
    fun checkSyntax(filePath: String, content: String): SyntaxCheckResult? {
        val file = File(filePath)
        val extension = file.extension.lowercase()

        return when (extension) {
            "js", "mjs", "cjs", "jsx" -> checkJavaScript(filePath, content)
            "html", "htm" -> checkHtml(filePath, content)
            else -> null
        }
    }

    /**
     */
    fun checkJavaScript(filePath: String, content: String): SyntaxCheckResult {
        val errors = mutableListOf<SyntaxError>()
        val lines = content.lines()

        checkBracketMatching(lines, errors)

        checkQuoteMatching(lines, errors)

        checkCommentMatching(lines, errors)

        checkCommonJsErrors(lines, errors)

        return SyntaxCheckResult(filePath, "JavaScript", errors)
    }

    /**
     */
    fun checkHtml(filePath: String, content: String): SyntaxCheckResult {
        val errors = mutableListOf<SyntaxError>()
        val lines = content.lines()

        checkHtmlTagMatching(lines, errors)

        checkHtmlComments(lines, errors)

        checkHtmlAttributeQuotes(lines, errors)

        return SyntaxCheckResult(filePath, "HTML", errors)
    }

    /**
     */
    private fun checkBracketMatching(lines: List<String>, errors: MutableList<SyntaxError>) {
        val stack = mutableListOf<Pair<Char, Pair<Int, Int>>>() // (bracket, (line, col))
        val bracketPairs = mapOf('(' to ')', '[' to ']', '{' to '}')

        var inString = false
        var stringChar = ' '
        var inMultiLineComment = false

        lines.forEachIndexed { lineIndex, line ->
            var inSingleLineComment = false
            var i = 0

            while (i < line.length) {
                val char = line[i]

                if (!inString && !inSingleLineComment && i < line.length - 1) {
                    if (line[i] == '/' && line[i + 1] == '*') {
                        inMultiLineComment = true
                        i += 2
                        continue
                    }
                    if (inMultiLineComment && line[i] == '*' && line[i + 1] == '/') {
                        inMultiLineComment = false
                        i += 2
                        continue
                    }
                }

                if (!inString && !inMultiLineComment && i < line.length - 1 && line[i] == '/' && line[i + 1] == '/') {
                    inSingleLineComment = true
                    break
                }

                // checkyesnoinstringmedium
                if (!inMultiLineComment && !inSingleLineComment && (char == '"' || char == '\'' || char == '`')) {
                    var isEscaped = false
                    var escapeCount = 0
                    var j = i - 1
                    while (j >= 0 && line[j] == '\\') {
                        escapeCount++
                        j--
                    }
                    isEscaped = escapeCount % 2 == 1

                    if (!isEscaped) {
                        if (!inString) {
                            inString = true
                            stringChar = char
                        } else if (char == stringChar) {
                            inString = false
                        }
                    }
                }

                if (!inString && !inSingleLineComment && !inMultiLineComment) {
                    if (char in bracketPairs.keys) {
                        stack.add(char to (lineIndex + 1 to i + 1))
                    } else if (char in bracketPairs.values) {
                        if (stack.isEmpty()) {
                            errors.add(
                                SyntaxError(
                                    lineIndex + 1,
                                    i + 1,
                                    "Unexpected closing bracket '$char'"
                                )
                            )
                        } else {
                            val (openBracket, _) = stack.last()
                            if (bracketPairs[openBracket] == char) {
                                stack.removeAt(stack.size - 1)
                            } else {
                                errors.add(
                                    SyntaxError(
                                        lineIndex + 1,
                                        i + 1,
                                        "Mismatched bracket: expected '${bracketPairs[openBracket]}', found '$char'"
                                    )
                                )
                            }
                        }
                    }
                }

                i++
            }

            if (inString && stringChar != '`') {
                inString = false
            }
        }

        stack.forEach { (bracket, position) ->
            errors.add(
                SyntaxError(
                    position.first,
                    position.second,
                    "Unclosed bracket '$bracket'"
                )
            )
        }

        if (inMultiLineComment) {
            errors.add(
                SyntaxError(
                    lines.size,
                    1,
                    "Unclosed multi-line comment"
                )
            )
        }

        if (inString && stringChar == '`') {
            errors.add(
                SyntaxError(
                    lines.size,
                    1,
                    "Unclosed template string"
                )
            )
        }
    }

    /**
     */
    private fun checkQuoteMatching(lines: List<String>, errors: MutableList<SyntaxError>) {
        var inString = false
        var stringChar = ' '
        var stringStartLine = -1
        var stringStartCol = -1
        var inMultiLineComment = false

        lines.forEachIndexed { lineIndex, line ->
            var inSingleLineComment = false
            var i = 0

            while (i < line.length) {
                if (!inString && !inSingleLineComment && i < line.length - 1) {
                    if (line[i] == '/' && line[i + 1] == '*') {
                        inMultiLineComment = true
                        i += 2
                        continue
                    }
                    if (inMultiLineComment && line[i] == '*' && line[i + 1] == '/') {
                        inMultiLineComment = false
                        i += 2
                        continue
                    }
                }

                if (!inString && !inMultiLineComment && i < line.length - 1 && line[i] == '/' && line[i + 1] == '/') {
                    inSingleLineComment = true
                    break
                }

                // checkstring
                if (!inMultiLineComment && !inSingleLineComment && line[i] in listOf('"', '\'', '`')) {
                    var escapeCount = 0
                    var j = i - 1
                    while (j >= 0 && line[j] == '\\') {
                        escapeCount++
                        j--
                    }
                    val isEscaped = escapeCount % 2 == 1

                    if (!isEscaped) {
                        if (!inString) {
                            inString = true
                            stringChar = line[i]
                            stringStartLine = lineIndex + 1
                            stringStartCol = i + 1
                        } else if (line[i] == stringChar) {
                            inString = false
                        }
                    }
                }

                i++
            }

            if (inString && stringChar != '`') {
                errors.add(
                    SyntaxError(
                        stringStartLine,
                        stringStartCol,
                        "Unclosed string literal (single/double quotes cannot span multiple lines)",
                        SyntaxError.Severity.WARNING
                    )
                )
                inString = false
            }
        }

        if (inString && stringChar == '`') {
            errors.add(
                SyntaxError(
                    stringStartLine,
                    stringStartCol,
                    "Unclosed template string literal",
                    SyntaxError.Severity.WARNING
                )
            )
        }
    }

    /**
     */
    private fun checkCommentMatching(lines: List<String>, errors: MutableList<SyntaxError>) {
        val content = lines.joinToString("\n")
        var inMultiLineComment = false
        var commentStartLine = -1
        var commentStartCol = -1

        lines.forEachIndexed { lineIndex, line ->
            var i = 0
            while (i < line.length - 1) {
                if (!inMultiLineComment && line[i] == '/' && line[i + 1] == '*') {
                    inMultiLineComment = true
                    commentStartLine = lineIndex + 1
                    commentStartCol = i + 1
                    i += 2
                    continue
                }

                if (inMultiLineComment && line[i] == '*' && line[i + 1] == '/') {
                    inMultiLineComment = false
                    i += 2
                    continue
                }

                i++
            }
        }

        if (inMultiLineComment) {
            errors.add(
                SyntaxError(
                    commentStartLine,
                    commentStartCol,
                    "Unclosed multi-line comment"
                )
            )
        }
    }

    /**
     */
    private fun checkCommonJsErrors(lines: List<String>, errors: MutableList<SyntaxError>) {
        lines.forEachIndexed { lineIndex, line ->
            val trimmed = line.trim()

            if (trimmed.matches(Regex(".*;\\s*;"))) {
                errors.add(
                    SyntaxError(
                        lineIndex + 1,
                        line.indexOf(";;") + 1,
                        "Double semicolon detected",
                        SyntaxError.Severity.WARNING
                    )
                )
            }

            if (trimmed == "return" && lineIndex < lines.size - 1) {
                val nextLine = lines[lineIndex + 1].trim()
                if (nextLine.isNotEmpty() && !nextLine.startsWith("//") && !nextLine.startsWith("/*")) {
                    errors.add(
                        SyntaxError(
                            lineIndex + 1,
                            line.indexOf("return") + 1,
                            "Return statement should have value on same line",
                            SyntaxError.Severity.WARNING
                        )
                    )
                }
            }
        }
    }

    /**
     */
    private fun checkHtmlTagMatching(lines: List<String>, errors: MutableList<SyntaxError>) {
        val stack = mutableListOf<Pair<String, Pair<Int, Int>>>() // (tagName, (line, col))
        val selfClosingTags = setOf(
            "area", "base", "br", "col", "embed", "hr", "img", "input",
            "link", "meta", "param", "source", "track", "wbr"
        )

        val content = lines.joinToString("\n")
        
        val cleanedContent = removeHtmlCommentsAndScriptContent(content)
        
        val tagPattern = Regex("<(/?)([a-zA-Z][a-zA-Z0-9]*)(\\s[^>]*)?>")

        tagPattern.findAll(cleanedContent).forEach { match ->
            val isClosing = match.groupValues[1] == "/"
            val tagName = match.groupValues[2].lowercase()
            
            val position = match.range.first
            var line = 1
            var col = 1
            var currentPos = 0
            
            for ((lineIndex, lineContent) in lines.withIndex()) {
                if (currentPos + lineContent.length >= position) {
                    line = lineIndex + 1
                    col = position - currentPos + 1
                    break
                }
                currentPos += lineContent.length + 1 // +1 for newline
            }

            if (isClosing) {
                if (stack.isEmpty()) {
                    errors.add(
                        SyntaxError(
                            line,
                            col,
                            "Unexpected closing tag </$tagName>"
                        )
                    )
                } else {
                    val (openTag, _) = stack.last()
                    if (openTag == tagName) {
                        stack.removeAt(stack.size - 1)
                    } else {
                        errors.add(
                            SyntaxError(
                                line,
                                col,
                                "Mismatched tag: expected </$openTag>, found </$tagName>"
                            )
                        )
                    }
                }
            } else {
                // processstarttag
                if (tagName !in selfClosingTags && !match.value.endsWith("/>")) {
                    stack.add(tagName to (line to col))
                }
            }
        }

        stack.forEach { (tagName, position) ->
            errors.add(
                SyntaxError(
                    position.first,
                    position.second,
                    "Unclosed tag <$tagName>"
                )
            )
        }
    }
    
    /**
     */
    private fun removeHtmlCommentsAndScriptContent(content: String): String {
        val result = StringBuilder()
        var i = 0
        
        while (i < content.length) {
            if (content.startsWith("<!--", i)) {
                val commentEnd = content.indexOf("-->", i + 4)
                if (commentEnd != -1) {
                    result.append(" ".repeat(commentEnd + 3 - i))
                    i = commentEnd + 3
                    continue
                }
            }
            
            // checkscripttag
            val scriptMatch = Regex("<script(\\s[^>]*)?>", RegexOption.IGNORE_CASE).matchAt(content, i)
            if (scriptMatch != null) {
                val openingTag = scriptMatch.value
                result.append(openingTag)
                i += openingTag.length
                
                val scriptContentEnd = findScriptEnd(content, i)
                result.append(" ".repeat(scriptContentEnd - i))
                i = scriptContentEnd
                
                // add</script>tag
                if (content.startsWith("</script>", i, ignoreCase = true)) {
                    result.append(content.substring(i, i + 9))
                    i += 9
                }
                continue
            }
            
            // checkstyletag
            val styleMatch = Regex("<style(\\s[^>]*)?>", RegexOption.IGNORE_CASE).matchAt(content, i)
            if (styleMatch != null) {
                val openingTag = styleMatch.value
                result.append(openingTag)
                i += openingTag.length
                
                val styleEnd = content.indexOf("</style>", i, ignoreCase = true)
                if (styleEnd != -1) {
                    result.append(" ".repeat(styleEnd - i))
                    result.append(content.substring(styleEnd, styleEnd + 8))
                    i = styleEnd + 8
                    continue
                }
            }
            
            result.append(content[i])
            i++
        }
        
        return result.toString()
    }
    
    /**
     */
    private fun findScriptEnd(content: String, startIndex: Int): Int {
        var i = startIndex
        var inString = false
        var stringChar = ' '
        var inSingleLineComment = false
        var inMultiLineComment = false
        
        while (i < content.length) {
            val char = content[i]
            
            if (!inString && !inSingleLineComment && i < content.length - 1) {
                if (content[i] == '/' && content[i + 1] == '*') {
                    inMultiLineComment = true
                    i += 2
                    continue
                }
                if (inMultiLineComment && content[i] == '*' && content[i + 1] == '/') {
                    inMultiLineComment = false
                    i += 2
                    continue
                }
            }
            
            if (!inString && !inMultiLineComment && i < content.length - 1 && content[i] == '/' && content[i + 1] == '/') {
                inSingleLineComment = true
                i += 2
                continue
            }
            
            if (inSingleLineComment && char == '\n') {
                inSingleLineComment = false
                i++
                continue
            }
            
            // processstring
            if (!inMultiLineComment && !inSingleLineComment && (char == '"' || char == '\'' || char == '`')) {
                var escapeCount = 0
                var j = i - 1
                while (j >= 0 && content[j] == '\\') {
                    escapeCount++
                    j--
                }
                val isEscaped = escapeCount % 2 == 1
                
                if (!isEscaped) {
                    if (!inString) {
                        inString = true
                        stringChar = char
                    } else if (char == stringChar) {
                        inString = false
                    }
                }
            }
            
            if (!inString && !inSingleLineComment && !inMultiLineComment && 
                content.startsWith("</script>", i, ignoreCase = true)) {
                return i
            }
            
            i++
        }
        
        return content.length
    }

    /**
     */
    private fun checkHtmlComments(lines: List<String>, errors: MutableList<SyntaxError>) {
        val content = lines.joinToString("\n")
        var inComment = false
        var commentStartLine = -1
        var commentStartCol = -1
        var currentLine = 1
        var currentCol = 1

        var i = 0
        for ((lineIndex, line) in lines.withIndex()) {
            var col = 0
            while (col < line.length) {
                if (!inComment && line.substring(col).startsWith("<!--")) {
                    inComment = true
                    commentStartLine = lineIndex + 1
                    commentStartCol = col + 1
                    col += 4
                    continue
                }

                if (inComment && line.substring(col).startsWith("-->")) {
                    inComment = false
                    col += 3
                    continue
                }

                col++
            }
        }

        if (inComment) {
            errors.add(
                SyntaxError(
                    commentStartLine,
                    commentStartCol,
                    "Unclosed HTML comment"
                )
            )
        }
    }

    /**
     */
    private fun checkHtmlAttributeQuotes(lines: List<String>, errors: MutableList<SyntaxError>) {
        val tagContentPattern = Regex("""<[^>]*>""")

        lines.forEachIndexed { lineIndex, line ->
            tagContentPattern.findAll(line).forEach { tagMatch ->
                val tagContent = tagMatch.value
                var i = 0
                
                while (i < tagContent.length) {
                    while (i < tagContent.length && tagContent[i].isWhitespace()) i++
                    if (i >= tagContent.length) break
                    
                    val attrNameStart = i
                    while (i < tagContent.length && (tagContent[i].isLetterOrDigit() || tagContent[i] in setOf('-', '_', ':'))) i++
                    if (i >= tagContent.length || tagContent[i] != '=') {
                        i++
                        continue
                    }
                    
                    val attrName = tagContent.substring(attrNameStart, i)
                    i++ // skip '='
                    
                    if (i < tagContent.length) {
                        val quoteChar = tagContent[i]
                        if (quoteChar == '"' || quoteChar == '\'') {
                            i++ // skipstart
                            while (i < tagContent.length && tagContent[i] != quoteChar) {
                                if (tagContent[i] == '\\' && i + 1 < tagContent.length) {
                                    i += 2 // skip
                                } else {
                                    i++
                                }
                            }
                            if (i < tagContent.length) i++ // skipendend
                        } else {
                            val valueStart = i
                            while (i < tagContent.length && !tagContent[i].isWhitespace() && tagContent[i] != '>') i++
                            val attrValue = tagContent.substring(valueStart, i)
                            
                            errors.add(
                                SyntaxError(
                                    lineIndex + 1,
                                    tagMatch.range.first + valueStart + 1,
                                    "Attribute '$attrName' value should be quoted",
                                    SyntaxError.Severity.WARNING
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}

