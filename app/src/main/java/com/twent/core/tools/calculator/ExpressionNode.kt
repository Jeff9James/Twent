package com.twent.core.tools.calculator

sealed interface ExpressionNode {
    fun evaluate(): Double
}

data class NumberNode(val value: Double) : ExpressionNode {
    override fun evaluate(): Double = value
}

/** variablesreferencenode */
data class VariableNode(val name: String) : ExpressionNode {
    override fun evaluate(): Double {
        return ExpressionContext.getVariable(name)
    }
}

data class BinaryOperationNode(
        val left: ExpressionNode,
        val operator: String,
        val right: ExpressionNode
) : ExpressionNode {
    override fun evaluate(): Double {
        val leftValue = left.evaluate()
        val rightValue = right.evaluate()

        return when (operator) {
            "+" -> leftValue + rightValue
            "-" -> leftValue - rightValue
            "*" -> leftValue * rightValue
            "/" -> leftValue / rightValue
            "**", "^" -> Math.pow(leftValue, rightValue)
            "%" -> leftValue % rightValue
            "==" -> if (leftValue == rightValue) 1.0 else 0.0
            "!=" -> if (leftValue != rightValue) 1.0 else 0.0
            ">" -> if (leftValue > rightValue) 1.0 else 0.0
            ">=" -> if (leftValue >= rightValue) 1.0 else 0.0
            "<" -> if (leftValue < rightValue) 1.0 else 0.0
            "<=" -> if (leftValue <= rightValue) 1.0 else 0.0
            "&&" -> if (leftValue != 0.0 && rightValue != 0.0) 1.0 else 0.0
            "||" -> if (leftValue != 0.0 || rightValue != 0.0) 1.0 else 0.0
            else -> throw IllegalArgumentException("Unknown operator: $operator")
        }
    }
}

data class UnaryOperationNode(val operator: String, val operand: ExpressionNode) : ExpressionNode {
    override fun evaluate(): Double {
        val value = operand.evaluate()

        return when (operator) {
            "+" -> value
            "-" -> -value
            "!" -> if (value == 0.0) 1.0 else 0.0
            else -> throw IllegalArgumentException("Unknown unary operator: $operator")
        }
    }
}

data class FunctionCallNode(val name: String, val arguments: List<ExpressionNode>) :
        ExpressionNode {
    override fun evaluate(): Double {
        val evaluatedArgs = arguments.map { it.evaluate() }
        return ExpressionContext.callFunction(name, evaluatedArgs)
    }
}

data class TernaryOperationNode(
        val condition: ExpressionNode,
        val trueExpression: ExpressionNode,
        val falseExpression: ExpressionNode
) : ExpressionNode {
    override fun evaluate(): Double {
        val conditionValue = condition.evaluate()
        return if (conditionValue != 0.0) {
            trueExpression.evaluate()
        } else {
            falseExpression.evaluate()
        }
    }
}

data class AssignmentNode(val variableName: String, val value: ExpressionNode) : ExpressionNode {
    override fun evaluate(): Double {
        val result = value.evaluate()
        ExpressionContext.setVariable(variableName, result)
        return result
    }
}

data class CompoundAssignmentNode(
        val variableName: String,
        val operator: String,
        val value: ExpressionNode
) : ExpressionNode {
    override fun evaluate(): Double {
        val currentValue = ExpressionContext.getVariable(variableName)
        val rightValue = value.evaluate()

        val result =
                when (operator) {
                    "+=" -> currentValue + rightValue
                    "-=" -> currentValue - rightValue
                    "*=" -> currentValue * rightValue
                    "/=" -> currentValue / rightValue
                    else ->
                            throw IllegalArgumentException(
                                    "Unknown compound assignment operator: $operator"
                            )
                }

        ExpressionContext.setVariable(variableName, result)
        return result
    }
}

data class ArrayAccessNode(val array: ExpressionNode, val index: ExpressionNode) : ExpressionNode {
    override fun evaluate(): Double {
        return ExpressionContext.getArrayElement(array, index)
    }
}

/** stringtemplatenode */
data class TemplateStringNode(
        val parts: List<Any> // String or ExpressionNode
) : ExpressionNode {
    override fun evaluate(): Double {
        val result =
                parts.joinToString("") { part ->
                    when (part) {
                        is String -> part
                        is ExpressionNode -> part.evaluate().toString()
                        else -> part.toString()
                    }
                }

        return try {
            result.toDouble()
        } catch (e: NumberFormatException) {
            Double.NaN
        }
    }
}
