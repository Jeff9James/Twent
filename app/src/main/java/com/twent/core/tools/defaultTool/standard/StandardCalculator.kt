package com.twent.core.tools.defaultTool.standard

import com.twent.core.tools.CalculationResultData
import com.twent.core.tools.DateResultData
import com.twent.core.tools.calculator.Calculator as CalcImpl
import java.util.Date

class StandardCalculator {
    companion object {
        fun evalExpression(expression: String): Double {
            return CalcImpl.evalExpression(expression)
        }

        fun calculateExpression(expression: String): CalculationResultData {
            val result = CalcImpl.evalExpression(expression)
            val formattedResult = CalcImpl.formatResult(result)
            val variables = getVariablesMap()

            return CalculationResultData(
                    expression = expression,
                    result = result,
                    formattedResult = formattedResult,
                    variables = variables
            )
        }

        private fun getVariablesMap(): Map<String, Double> {
            val commonVars = listOf("ans", "pi", "e")
            val result = mutableMapOf<String, Double>()

            for (varName in commonVars) {
                val value = getVariable(varName)
                if (value != null) {
                    result[varName] = value
                }
            }

            return result
        }

        /** getvariablesvalue */
        fun getVariable(name: String): Double? {
            return CalcImpl.getVariable(name)
        }

        /** settingsvariablesvalue */
        fun setVariable(name: String, value: Double) {
            CalcImpl.setVariable(name, value)
        }

        fun clearVariables() {
            CalcImpl.clearVariables()
        }

        fun formatDate(date: Date, format: String): String {
            return CalcImpl.formatDate(date, format)
        }

        fun formatDateStructured(date: Date, format: String): DateResultData {
            val formattedDate = CalcImpl.formatDate(date, format)
            return DateResultData(
                    date = date.toString(),
                    format = format,
                    formattedDate = formattedDate
            )
        }

        /** formatresult */
        fun formatResult(result: Double): String {
            return CalcImpl.formatResult(result)
        }

        fun getSupportedUnits(): Map<String, List<String>> {
            return CalcImpl.getSupportedUnits()
        }

        fun getSupportedDateFunctions(): List<String> {
            return CalcImpl.getSupportedDateFunctions()
        }

        fun getSupportedStatFunctions(): List<String> {
            return CalcImpl.getSupportedStatFunctions()
        }

        fun getSupportedJsFeatures(): List<String> {
            return CalcImpl.getSupportedJsFeatures()
        }
    }
}
