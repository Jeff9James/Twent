package com.twent.core.tools.calculator

/**
 *
 */
class CalculatorTest {
    companion object {
        fun runTests() {
            testExpression("2 + 3 * 4", "14")
            testExpression("(2 + 3) * 4", "20")
            testExpression("10 / 2 - 3", "2")

            // JavaScriptfeature
            testExpression("2 ** 3", "8") // 
            testExpression("true ? 10 : 20", "10") // 
            testExpression("false ? 10 : 20", "20")
            testExpression("Math.sin(Math.PI / 2)", "1") // Mathfunction

            // variables
            JsCalculator.setVariable("x", 5.0)
            testExpression("x + 10", "15")
            testExpression("x *= 2", "10") // complexvalue
            testExpression("x", "10") // checkvariablesvalueyesnoalreadyupdate

            // templatestring
            testExpression("\${10 + 20}", "30")

            testExpression("now() > 0", "1") // currentwhenbetweenlargeat0

            // cleanup
            JsCalculator.clearVariables()

            println("testdone!")
        }

        private fun testExpression(expression: String, expected: String) {
            try {
                val result = JsCalculator.calc(expression)
                if (result == expected) {
                    println("testvia: $expression = $result")
                } else {
                    println("testfailed: $expression = $result, value: $expected")
                }
            } catch (e: Exception) {
                println("testoutwrong: $expression, error: ${e.message}")
                e.printStackTrace()
            }
        }

        @JvmStatic
        fun main(args: Array<String>) {
            runTests()
        }
    }
}
