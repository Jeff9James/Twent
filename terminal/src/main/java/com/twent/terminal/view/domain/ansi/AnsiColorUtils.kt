package com.twent.terminal.view.domain.ansi

import android.graphics.Color

/**
 */
object AnsiColorUtils {
    
    /**
     */
    fun getAnsiColor(index: Int): Int = when(index) {
        0 -> Color.parseColor("#000000") // Black
        1 -> Color.parseColor("#CD0000") // Red
        2 -> Color.parseColor("#00CD00") // Green
        3 -> Color.parseColor("#CDCD00") // Yellow
        4 -> Color.parseColor("#0000EE") // Blue
        5 -> Color.parseColor("#CD00CD") // Magenta
        6 -> Color.parseColor("#00CDCD") // Cyan
        7 -> Color.parseColor("#E5E5E5") // White
        else -> Color.WHITE
    }
    
    /**
     */
    fun getAnsiBrightColor(index: Int): Int = when(index) {
        0 -> Color.parseColor("#7F7F7F") // Bright Black (Gray)
        1 -> Color.parseColor("#FF0000") // Bright Red
        2 -> Color.parseColor("#00FF00") // Bright Green
        3 -> Color.parseColor("#FFFF00") // Bright Yellow
        4 -> Color.parseColor("#5C5CFF") // Bright Blue
        5 -> Color.parseColor("#FF00FF") // Bright Magenta
        6 -> Color.parseColor("#00FFFF") // Bright Cyan
        7 -> Color.parseColor("#FFFFFF") // Bright White
        else -> Color.WHITE
    }
    
    /**
     * 
     */
    fun getXterm256Color(colorIndex: Int): Int {
        if (colorIndex < 0 || colorIndex > 255) return Color.WHITE
        
        if (colorIndex < 16) {
            val baseColors = intArrayOf(
                0x000000, 0x800000, 0x008000, 0x808000, 
                0x000080, 0x800080, 0x008080, 0xc0c0c0,
                0x808080, 0xff0000, 0x00ff00, 0xffff00, 
                0x0000ff, 0xff00ff, 0x00ffff, 0xffffff
            )
            return baseColors[colorIndex] or 0xFF000000.toInt()
        }
        
        if (colorIndex < 232) {
            val i = colorIndex - 16
            val r = (i / 36) * 51
            val g = ((i % 36) / 6) * 51
            val b = (i % 6) * 51
            return Color.rgb(r, g, b)
        }
        
        val gray = (colorIndex - 232) * 10 + 8
        return Color.rgb(gray, gray, gray)
    }
    
    /**
     * @param params SGR parameterslist
     */
    fun parseColorFromSgr(params: List<Int>, startIndex: Int): Pair<Int, Int>? {
        if (startIndex >= params.size) return null
        
        val firstParam = params[startIndex]
        
        if (firstParam == 5 && startIndex + 1 < params.size) {
            val colorIndex = params[startIndex + 1]
            return Pair(getXterm256Color(colorIndex), 2)
        }
        
        // RGB mode: 38;2;r;g;b or 48;2;r;g;b
        if (firstParam == 2 && startIndex + 3 < params.size) {
            val r = params[startIndex + 1].coerceIn(0, 255)
            val g = params[startIndex + 2].coerceIn(0, 255)
            val b = params[startIndex + 3].coerceIn(0, 255)
            return Pair(Color.rgb(r, g, b), 4)
        }
        
        return null
    }
} 