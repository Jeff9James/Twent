package com.twent.core.tools.calculator

import java.util.Date

/**
 *
 */
class JsCalculator {
    companion object {
        /**
         *
         */
        fun evaluate(expression: String): Double {
            try {
                val parser = ExpressionParser(expression)
                val expressionTree = parser.parse()
                return expressionTree.evaluate()
            } catch (e: Exception) {
                throw IllegalArgumentException("Error evaluating expression: ${e.message}", e)
            }
        }

        /**
         *
         */
        fun formatResult(result: Double): String {
            return ExpressionContext.formatResult(result)
        }

        /**
         *
         */
        fun calc(expression: String): String {
            val result = evaluate(expression)
            return formatResult(result)
        }

        /**
         * settingsvariablesvalue
         *
         * @param value variablesvalue
         */
        fun setVariable(name: String, value: Double) {
            ExpressionContext.setVariable(name, value)
        }

        /**
         * getvariablesvalue
         *
         * @return variablesvalue
         */
        fun getVariable(name: String): Double {
            return ExpressionContext.getVariable(name)
        }

        fun clearVariables() {
            ExpressionContext.clearVariables()
        }

        /**
         *
         * @param format formatstring
         */
        fun formatDate(date: Date, format: String): String {
            val formatter = java.text.SimpleDateFormat(format, java.util.Locale.getDefault())
            return formatter.format(date)
        }

        fun getSupportedUnits(): Map<String, List<String>> {
            return mapOf(
                    "Temperature" to listOf("c (Celsius)", "f (Fahrenheit)", "k (Kelvin)"),
                    "Length" to
                            listOf(
                                    "km (kilometers)",
                                    "mi (miles)",
                                    "m (meters)",
                                    "ft (feet)",
                                    "cm (centimeters)",
                                    "in (inches)"
                            ),
                    "Weight" to listOf("kg (kilograms)", "lb (pounds)", "g (grams)", "oz (ounces)"),
                    "Volume" to
                            listOf(
                                    "l (liters)",
                                    "gal (gallons)",
                                    "ml (milliliters)",
                                    "oz (fluid ounces)"
                            ),
                    "Speed" to listOf("kph (kilometers per hour)", "mph (miles per hour)")
            )
        }

        fun getSupportedDateFunctions(): List<String> {
            return listOf(
                    "today() - Current date",
                    "now() - Current timestamp in milliseconds",
                    "date(2023-01-01) - Parse date string",
                    "date_diff(date1, date2) - Days between dates",
                    "date_add(date, days) - Add days to date",
                    "weekday(date) - Get day of week (1-7)",
                    "month(date) - Get month (1-12)",
                    "year(date) - Get year",
                    "day(date) - Get day of month"
            )
        }

        fun getSupportedStatFunctions(): List<String> {
            return listOf(
                    "stats.mean(values...) - Calculate average",
                    "stats.median(values...) - Find middle value",
                    "stats.min(values...) - Find minimum value",
                    "stats.max(values...) - Find maximum value",
                    "stats.sum(values...) - Sum values",
                    "stats.stdev(values...) - Calculate standard deviation"
            )
        }

        fun getSupportedJsFeatures(): List<String> {
            return listOf(
                    "condition ? value1 : value2 - Ternary operator",
                    "Math.sin(), Math.cos() - Math functions",
                    "\${a + b} - Template string",
                    "true, false, null, NaN - JavaScript keywords",
                    "a = 5; a += 2 - Assignment operators",
                    "2 ** 3 or 2 ^ 3 - Exponentiation",
                    "\"string\"[0] - String index",
                    "array.length - Length property"
            )
        }
    }
}
