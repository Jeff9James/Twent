package com.twent.data.model

import kotlinx.serialization.Serializable

data class ModelParameter<T>(
        val id: String, // parametersID
        val name: String, // parametersshowname
        val apiName: String, // APImediumparameters
        val description: String = "", // parametersdescription
        val defaultValue: T, // parametersdefaultvalue
        val currentValue: T, // parameterscurrentvalue
        val isEnabled: Boolean, // parametersyesnoenable
        val valueType: ParameterValueType, // parametersvaluetype
        val minValue: Any? = null, // mostsmallvalue(used forvaluetype)
        val maxValue: Any? = null, // mostlargevalue(used forvaluetype)
        val category: ParameterCategory = ParameterCategory.OTHER, // parametersclass
        val isCustom: Boolean = false // yesnoforcustomparameters
)

enum class ParameterValueType {
    INT,
    FLOAT,
    STRING,
    BOOLEAN,
    OBJECT
}

enum class ParameterCategory {
    GENERATION, // doneparameters
    CREATIVITY, // parameters
    REPETITION, // repeatparameters
    OTHER // otherparameters
}

@Serializable
data class CustomParameterData(
        val id: String,
        val name: String,
        val apiName: String,
        val description: String = "",
        val defaultValue: String,
        val currentValue: String,
        val isEnabled: Boolean,
        val valueType: String,
        val minValue: String? = null,
        val maxValue: String? = null,
        val category: String = "OTHER"
)
