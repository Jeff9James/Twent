package com.twent.ui.features.chat.webview.workspace.editor

import android.graphics.Paint
import java.util.HashMap

/**
 */
object TextUtil {
    private val fontMaps = HashMap<String, HashMap<Float, Float>>()
    
    /**
     */
    fun measureText(paint: Paint, c: String): Float {
        var map = fontMaps[c]
        if (map == null) {
            map = HashMap()
            fontMaps[c] = map
        }
        
        val textSize = paint.textSize
        if (map.containsKey(textSize)) {
            return map[textSize]!!
        } else {
            val len = paint.measureText(c)
            map[textSize] = len
            return len
        }
    }
} 