package com.twent.ui.features.chat.webview.workspace.editor

/**
 */
class TimeDelayer(private val delayTime: Long) {
    private var lastTime: Long = 0

    /**
     */
    fun updateLastTime() {
        lastTime = System.currentTimeMillis()
    }

    /**
     */
    fun isExceed(): Boolean {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastTime > delayTime) {
            lastTime = currentTime
            return true
        }
        return false
    }
} 