package com.twent.data.model

import com.google.gson.annotations.SerializedName
import java.io.Serializable

/**
 */
data class OperitNodeInfo(
    @SerializedName("children")
    val children: List<OperitNodeInfo> = emptyList(),

    @SerializedName("className")
    val className: String?,

    @SerializedName("packageName")
    val packageName: String?,

    @SerializedName("text")
    val text: String?,

    @SerializedName("content-desc")
    val contentDescription: String?,

    @SerializedName("resource-id")
    val viewIdResourceName: String?,

    @SerializedName("bounds")
    val boundsInScreen: String?, // e.g., "[0,0][1080,2220]"

    @SerializedName("clickable")
    val isClickable: Boolean,

    @SerializedName("visible")
    val isVisibleToUser: Boolean,
    
    @SerializedName("focused")
    val isFocused: Boolean,
    
    @SerializedName("checked")
    val isChecked: Boolean
) : Serializable {

    fun getBounds(): android.graphics.Rect? {
        if (boundsInScreen == null) return null
        return try {
            val parts = boundsInScreen.replace("[", "").replace("]", ",").split(",")
            android.graphics.Rect(parts[0].toInt(), parts[1].toInt(), parts[2].toInt(), parts[3].toInt())
        } catch (e: Exception) {
            null
        }
    }
} 