package com.twent.core.tools.calculator

/**
 *
 */
class ExpressionParser(private val expression: String) {
    private var position = 0
    private var currentToken = ""
    private var currentTokenType = TokenType.NONE

    enum class TokenType {
        NONE,
        NUMBER,
        IDENTIFIER,
        OPERATOR,
        LEFT_PAREN,
        RIGHT_PAREN,
        LEFT_BRACKET,
        RIGHT_BRACKET,
        COMMA,
        STRING,
        TEMPLATE_START,
        TEMPLATE_MIDDLE,
        TEMPLATE_END,
        EOF
    }

    fun parse(): ExpressionNode {
        nextToken()
        val result = parseExpression()

        if (currentTokenType != TokenType.EOF) {
            throw IllegalArgumentException("Unexpected token: $currentToken")
        }

        return result
    }

    private fun parseExpression(): ExpressionNode {
        return parseTernary()
    }

    private fun parseTernary(): ExpressionNode {
        val condition = parseAssignment()

        if (currentToken == "?") {
            nextToken()
            val trueExpr = parseAssignment()

            if (currentToken != ":") {
                throw IllegalArgumentException("Expected ':' in ternary operator")
            }
            nextToken()

            val falseExpr = parseAssignment()
            return TernaryOperationNode(condition, trueExpr, falseExpr)
        }

        return condition
    }

    private fun parseAssignment(): ExpressionNode {
        if (currentTokenType == TokenType.IDENTIFIER) {
            val variableName = currentToken
            val nextPos = position
            val nextChar = if (position < expression.length) expression[position] else ' '

            if (nextChar == '=') {
                val followingChar =
                        if (position + 1 < expression.length) expression[position + 1] else ' '

                if (followingChar == '=') {
                    return parseLogicalOr()
                }

                nextToken() // skip=
                nextToken() // getdowntoken

                val valueExpr = parseAssignment() // parseright
                return AssignmentNode(variableName, valueExpr)
            } else if (nextChar == '+' || nextChar == '-' || nextChar == '*' || nextChar == '/') {
                if (position + 1 < expression.length && expression[position + 1] == '=') {
                    val operator = nextChar.toString() + "="
                    position += 2 // skip
                    nextToken()

                    val valueExpr = parseAssignment()
                    return CompoundAssignmentNode(variableName, operator, valueExpr)
                }
            }
        }

        return parseLogicalOr()
    }

    private fun parseLogicalOr(): ExpressionNode {
        var left = parseLogicalAnd()

        while (currentToken == "||") {
            val operator = currentToken
            nextToken()
            val right = parseLogicalAnd()
            left = BinaryOperationNode(left, operator, right)
        }

        return left
    }

    private fun parseLogicalAnd(): ExpressionNode {
        var left = parseEquality()

        while (currentToken == "&&") {
            val operator = currentToken
            nextToken()
            val right = parseEquality()
            left = BinaryOperationNode(left, operator, right)
        }

        return left
    }

    private fun parseEquality(): ExpressionNode {
        var left = parseComparison()

        while (currentToken == "==" || currentToken == "!=") {
            val operator = currentToken
            nextToken()
            val right = parseComparison()
            left = BinaryOperationNode(left, operator, right)
        }

        return left
    }

    private fun parseComparison(): ExpressionNode {
        var left = parseAdditive()

        while (currentToken == ">" ||
                currentToken == ">=" ||
                currentToken == "<" ||
                currentToken == "<=") {
            val operator = currentToken
            nextToken()
            val right = parseAdditive()
            left = BinaryOperationNode(left, operator, right)
        }

        return left
    }

    private fun parseAdditive(): ExpressionNode {
        var left = parseMultiplicative()

        while (currentToken == "+" || currentToken == "-") {
            val operator = currentToken
            nextToken()
            val right = parseMultiplicative()
            left = BinaryOperationNode(left, operator, right)
        }

        return left
    }

    private fun parseMultiplicative(): ExpressionNode {
        var left = parseExponential()

        while (currentToken == "*" || currentToken == "/" || currentToken == "%") {
            val operator = currentToken
            nextToken()
            val right = parseExponential()
            left = BinaryOperationNode(left, operator, right)
        }

        return left
    }

    private fun parseExponential(): ExpressionNode {
        var left = parseUnary()

        while (currentToken == "**" || currentToken == "^") {
            val operator = currentToken
            nextToken()
            val right = parseUnary()
            left = BinaryOperationNode(left, operator, right)
        }

        return left
    }

    private fun parseUnary(): ExpressionNode {
        if (currentToken == "+" || currentToken == "-" || currentToken == "!") {
            val operator = currentToken
            nextToken()
            val operand = parseUnary()
            return UnaryOperationNode(operator, operand)
        }

        return parseArrayAccess()
    }

    private fun parseArrayAccess(): ExpressionNode {
        var expr = parsePrimary()

        while (true) {
            if (currentToken == "[") {
                nextToken() // skip[
                val index = parseExpression()

                if (currentToken != "]") {
                    throw IllegalArgumentException("Expected ']' in array access")
                }
                nextToken() // skip]

                expr = ArrayAccessNode(expr, index)
            } else if (currentToken == "." && peekNextToken() == "length") {
                nextToken() // skip.
                nextToken() // skiplength

                expr = FunctionCallNode("length", listOf(expr))
            } else {
                break
            }
        }

        return expr
    }

    private fun parsePrimary(): ExpressionNode {
        when (currentTokenType) {
            TokenType.NUMBER -> {
                val value = currentToken.toDouble()
                nextToken()
                return NumberNode(value)
            }
            TokenType.IDENTIFIER -> {
                val identifier = currentToken
                nextToken()

                if (currentToken == "(") {
                    nextToken() // skip(
                    val args = mutableListOf<ExpressionNode>()

                    if (currentToken != ")") {
                        args.add(parseExpression())

                        while (currentToken == ",") {
                            nextToken() // skip,
                            args.add(parseExpression())
                        }
                    }

                    if (currentToken != ")") {
                        throw IllegalArgumentException("Expected ')' in function call")
                    }
                    nextToken() // skip)

                    if (identifier.equals("convert", ignoreCase = true) && args.size >= 3) {
                        val fromUnit =
                                (args[1] as? VariableNode)?.name ?: args[1].evaluate().toString()
                        val toUnit =
                                (args[2] as? VariableNode)?.name ?: args[2].evaluate().toString()

                        ExpressionContext.setVariable("_convert_from", 0.0) // willbytypeconvertforstring
                        ExpressionContext.setVariable("_convert_to", 0.0) // up

                        return FunctionCallNode(identifier, listOf(args[0]))
                    }

                    return FunctionCallNode(identifier, args)
                }

                if (identifier == "Math" && currentToken == ".") {
                    nextToken() // skip.
                    val methodName = currentToken
                    nextToken()

                    if (currentToken != "(") {
                        throw IllegalArgumentException("Expected '(' after Math.$methodName")
                    }
                    nextToken() // skip(

                    val args = mutableListOf<ExpressionNode>()
                    if (currentToken != ")") {
                        args.add(parseExpression())

                        while (currentToken == ",") {
                            nextToken() // skip,
                            args.add(parseExpression())
                        }
                    }

                    if (currentToken != ")") {
                        throw IllegalArgumentException("Expected ')' in Math.$methodName call")
                    }
                    nextToken() // skip)

                    return FunctionCallNode("Math.$methodName", args)
                }

                // variablesreference
                return VariableNode(identifier)
            }
            TokenType.LEFT_PAREN -> {
                nextToken() // skip(
                val expr = parseExpression()

                if (currentToken != ")") {
                    throw IllegalArgumentException("Expected ')'")
                }
                nextToken() // skip)

                return expr
            }
            TokenType.LEFT_BRACKET -> {
                nextToken() // skip[
                val elements = mutableListOf<ExpressionNode>()

                if (currentToken != "]") {
                    elements.add(parseExpression())

                    while (currentToken == ",") {
                        nextToken() // skip,
                        elements.add(parseExpression())
                    }
                }

                if (currentToken != "]") {
                    throw IllegalArgumentException("Expected ']'")
                }
                nextToken() // skip]

                return FunctionCallNode("array", elements)
            }
            TokenType.STRING -> {
                val value = currentToken
                nextToken()
                return VariableNode(value)
            }
            TokenType.TEMPLATE_START -> {
                return parseTemplate()
            }
            else -> {
                throw IllegalArgumentException("Unexpected token: $currentToken")
            }
        }
    }

    /** parsetemplatestring */
    private fun parseTemplate(): ExpressionNode {
        val parts = mutableListOf<Any>()

        parts.add(currentToken.substring(1)) // start"
        nextToken()

        while (currentTokenType == TokenType.TEMPLATE_MIDDLE ||
                currentTokenType == TokenType.TEMPLATE_END) {
            if (currentTokenType == TokenType.TEMPLATE_MIDDLE) {
                val expr = parseExpression()
                parts.add(expr)
            } else { // TEMPLATE_END
                parts.add(currentToken.substring(0, currentToken.length - 1)) // endend"
                nextToken()
                break
            }
        }

        return TemplateStringNode(parts)
    }

    private fun nextToken() {
        while (position < expression.length && Character.isWhitespace(expression[position])) {
            position++
        }

        if (position >= expression.length) {
            currentToken = ""
            currentTokenType = TokenType.EOF
            return
        }

        val c = expression[position]

        when {
            c.isDigit() ||
                    (c == '.' &&
                            position + 1 < expression.length &&
                            expression[position + 1].isDigit()) -> {
                scanNumber()
            }
            c.isLetter() || c == '_' -> {
                scanIdentifier()
            }
            c == '"' || c == '\'' -> {
                scanString(c)
            }
            c == '`' -> {
                scanTemplateString()
            }
            c == '(' -> {
                currentToken = "("
                currentTokenType = TokenType.LEFT_PAREN
                position++
            }
            c == ')' -> {
                currentToken = ")"
                currentTokenType = TokenType.RIGHT_PAREN
                position++
            }
            c == '[' -> {
                currentToken = "["
                currentTokenType = TokenType.LEFT_BRACKET
                position++
            }
            c == ']' -> {
                currentToken = "]"
                currentTokenType = TokenType.RIGHT_BRACKET
                position++
            }
            c == ',' -> {
                currentToken = ","
                currentTokenType = TokenType.COMMA
                position++
            }
            c == '+' ||
                    c == '-' ||
                    c == '*' ||
                    c == '/' ||
                    c == '%' ||
                    c == '^' ||
                    c == '=' ||
                    c == '!' ||
                    c == '>' ||
                    c == '<' ||
                    c == '&' ||
                    c == '|' ||
                    c == '?' ||
                    c == ':' ||
                    c == '.' -> {
                scanOperator()
            }
            else -> {
                throw IllegalArgumentException("Invalid character: $c")
            }
        }
    }

    private fun scanNumber() {
        val start = position
        var hasDot = false

        while (position < expression.length) {
            val c = expression[position]
            if (c.isDigit()) {
                position++
            } else if (c == '.' && !hasDot) {
                hasDot = true
                position++
            } else {
                break
            }
        }

        currentToken = expression.substring(start, position)
        currentTokenType = TokenType.NUMBER
    }

    private fun scanIdentifier() {
        val start = position

        while (position < expression.length) {
            val c = expression[position]
            if (c.isLetterOrDigit() || c == '_') {
                position++
            } else {
                break
            }
        }

        currentToken = expression.substring(start, position)
        currentTokenType = TokenType.IDENTIFIER
    }

    private fun scanString(quoteChar: Char) {
        val start = position
        position++ // skipstart

        while (position < expression.length) {
            val c = expression[position]
            position++

            if (c == quoteChar) {
                break
            } else if (c == '\\' && position < expression.length) {
                position++
            }
        }

        currentToken = expression.substring(start, position)
        currentTokenType = TokenType.STRING
    }

    private fun scanTemplateString() {
        val start = position
        position++ // skipstart `

        while (position < expression.length) {
            if (position + 1 < expression.length &&
                            expression[position] == '$' &&
                            expression[position + 1] == '{'
            ) {
                currentToken = expression.substring(start, position)
                currentTokenType = TokenType.TEMPLATE_START
                position += 2 // skip ${
                return
            } else if (expression[position] == '`') {
                currentToken = expression.substring(start, position + 1)
                currentTokenType = TokenType.TEMPLATE_END
                position++ // skipendend `
                return
            }
            position++
        }

        throw IllegalArgumentException("Unclosed template string")
    }

    private fun scanOperator() {
        val start = position
        val c = expression[position]
        position++

        if (position < expression.length) {
            val nextChar = expression[position]

            if ((c == '+' ||
                            c == '-' ||
                            c == '*' ||
                            c == '/' ||
                            c == '=' ||
                            c == '!' ||
                            c == '>' ||
                            c == '<') && nextChar == '='
            ) {
                position++
            } else if (c == '*' && nextChar == '*') {
                position++
            } else if (c == '&' && nextChar == '&') {
                position++
            } else if (c == '|' && nextChar == '|') {
                position++
            }
        }

        currentToken = expression.substring(start, position)
        currentTokenType = TokenType.OPERATOR
    }

    private fun peekNextToken(): String {
        val savedPosition = position
        val savedToken = currentToken
        val savedType = currentTokenType

        nextToken()
        val nextToken = currentToken

        // resumestate
        position = savedPosition
        currentToken = savedToken
        currentTokenType = savedType

        return nextToken
    }
}
