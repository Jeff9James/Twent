package com.twent.core.tools.mcp

import kotlinx.serialization.Serializable
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Represents a parameter for an MCP tool */
@Serializable
data class MCPToolParameter(
        val name: String,
        val type: String,
        val description: String,
        val required: Boolean = false,
        val defaultValue: String? = null
) {
    /**
     *
     */
    fun convertParameterValue(value: Any): Any {
        if (value !is String) return value

        return when (type.lowercase()) {
            "number" -> {
                try {
                    if (value.contains(".")) value.toDouble() else value.toLong()
                } catch (e: Exception) {
                    value // noneconvertwhenbackoriginalvalue
                }
            }
            "boolean" -> value.lowercase() == "true"
            "integer" -> {
                try {
                    value.toInt()
                } catch (e: Exception) {
                    value
                }
            }
            "float", "double" -> {
                try {
                    value.toDouble()
                } catch (e: Exception) {
                    value
                }
            }
            "array" -> {
                Companion.parseArray(value)
            }
            "object" -> {
                Companion.parseObject(value)
            }
            else -> value // othertype
        }
    }

    companion object {
        /**
         *
         * @param typeName typename
         */
        fun smartConvert(value: Any, typeName: String?): Any {
            if (value is List<*>) {
                return value.map { element -> 
                    if (element != null) smartConvert(element, null) else null 
                }
            }
            
            if (value !is String) return value

            return when (typeName?.lowercase()) {
                "number" -> {
                    try {
                        if (value.contains(".")) value.toDouble() else value.toLong()
                    } catch (e: Exception) {
                        value
                    }
                }
                "boolean" -> value.lowercase() == "true"
                "integer" -> {
                    try {
                        value.toInt()
                    } catch (e: Exception) {
                        value
                    }
                }
                "float", "double" -> {
                    try {
                        value.toDouble()
                    } catch (e: Exception) {
                        value
                    }
                }
                "array" -> {
                    parseArray(value)
                }
                "object" -> {
                    parseObject(value)
                }
                else -> {
                    when {
                        value.trimStart().startsWith("{") && value.trimEnd().endsWith("}") -> {
                            parseObject(value)
                        }
                        value.trimStart().startsWith("[") && value.trimEnd().endsWith("]") -> {
                            parseArray(value)
                        }
                        value.matches(Regex("-?\\d+(\\.\\d+)?")) -> {
                            try {
                                if (value.contains(".")) value.toDouble() else value.toLong()
                            } catch (e: Exception) {
                                value
                            }
                        }
                        value.lowercase() == "true" || value.lowercase() == "false" -> {
                            value.lowercase() == "true"
                        }
                        else -> value
                    }
                }
            }
        }

        /**
         *
         * @param value stringvalue
         */
        private fun parseArray(value: String): Any {
            val trimmed = value.trim()
            
            try {
                val jsonArray = JSONArray(trimmed)
                val result = mutableListOf<Any>()
                
                for (i in 0 until jsonArray.length()) {
                    val element = when {
                        jsonArray.isNull(i) -> null
                        else -> {
                            val rawValue = jsonArray.get(i)
                            when (rawValue) {
                                is JSONArray -> {
                                    parseArray(rawValue.toString())
                                }
                                is JSONObject -> {
                                    parseObject(rawValue.toString())
                                }
                                is Number -> rawValue
                                is Boolean -> rawValue
                                is String -> {
                                    smartConvert(rawValue, null)
                                }
                                else -> rawValue
                            }
                        }
                    }
                    if (element != null) {
                        result.add(element)
                    }
                }
                
                return result
            } catch (e: JSONException) {
                if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                    try {
                        val content = trimmed.substring(1, trimmed.length - 1).trim()
                        
                        if (content.matches(Regex("[\\w\\s,_-]+"))) {
                            val elements = content.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                            
                            return elements.map { element -> 
                                if (element.matches(Regex("\\d+"))) {
                                    element.toLongOrNull() ?: element
                                } else if (element.matches(Regex("\\d+\\.\\d+"))) {
                                    element.toDoubleOrNull() ?: element
                                } else {
                                    element // forstring
                                }
                            }
                        }
                        
                        val elements = content.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        return elements.map { element -> smartConvert(element, null) }
                    } catch (ex: Exception) {
                        // fixfailed，backoriginalvalue
                        return value
                    }
                }
                
                return value
            } catch (e: Exception) {
                return value
            }
        }
        
        /**
         * parseobjectstring，support JSON format
         *
         * @param value stringvalue
         */
        private fun parseObject(value: String): Any {
            val trimmed = value.trim()
            
            try {
                val jsonObject = JSONObject(trimmed)
                val result = mutableMapOf<String, Any>()
                
                val keys = jsonObject.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val rawValue = jsonObject.get(key)
                    
                    val convertedValue = when (rawValue) {
                        is JSONObject -> {
                            parseObject(rawValue.toString())
                        }
                        is JSONArray -> {
                            parseArray(rawValue.toString())
                        }
                        is Number -> rawValue
                        is Boolean -> rawValue
                        is String -> {
                            smartConvert(rawValue, null)
                        }
                        else -> rawValue
                    }
                    
                    result[key] = convertedValue
                }
                
                return result
            } catch (e: JSONException) {
                // JSON parsefailed，backoriginalvalue
                return value
            } catch (e: Exception) {
                return value
            }
        }
    }
}
