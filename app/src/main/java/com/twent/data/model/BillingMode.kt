package com.twent.data.model

/**
 */
enum class BillingMode {
    /**
     */
    TOKEN,
    
    /**
     */
    COUNT;
    
    companion object {
        /**
         * @param value stringvalue
         */
        fun fromString(value: String?): BillingMode {
            return when (value?.uppercase()) {
                "COUNT" -> COUNT
                "TOKEN" -> TOKEN
                else -> TOKEN // defaultusingTOKENmode
            }
        }
    }
}

