package com.twent.core.tools.calculator

import java.util.Date

class Calculator {
    companion object {
        fun evalExpression(expression: String): Double {
            return JsCalculator.evaluate(expression)
        }

        /** getvariablesvalue */
        fun getVariable(name: String): Double? {
            return try {
                JsCalculator.getVariable(name)
            } catch (e: Exception) {
                null
            }
        }

        /** settingsvariablesvalue */
        fun setVariable(name: String, value: Double) {
            JsCalculator.setVariable(name, value)
        }

        fun clearVariables() {
            JsCalculator.clearVariables()
        }

        fun formatDate(date: Date, format: String): String {
            return JsCalculator.formatDate(date, format)
        }

        /** formatresult */
        fun formatResult(result: Double): String {
            return JsCalculator.formatResult(result)
        }

        fun getSupportedUnits(): Map<String, List<String>> {
            return JsCalculator.getSupportedUnits()
        }

        fun getSupportedDateFunctions(): List<String> {
            return JsCalculator.getSupportedDateFunctions()
        }

        fun getSupportedStatFunctions(): List<String> {
            return JsCalculator.getSupportedStatFunctions()
        }

        fun getSupportedJsFeatures(): List<String> {
            return JsCalculator.getSupportedJsFeatures()
        }
    }
}
