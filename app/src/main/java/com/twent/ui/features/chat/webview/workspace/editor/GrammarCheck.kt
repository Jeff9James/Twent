package com.twent.ui.features.chat.webview.workspace.editor

import android.graphics.Paint

/**
 */
interface GrammarCheck {
    /**
     * errorshowclass
     */
    class ShowError {
        var point: Int = 0
        var message: String = ""
    }

    /**
     */
    interface Check {
        /**
         */
        fun publicTest(msg: String)

        /**
         * geterrorinformation
         */
        fun getError(): ShowError?

        /**
         */
        fun prepare(complete: Boolean)

        /**
         */
        fun setPaint(s: String, fontWidths: Float, mPaint: Paint)

        /**
         */
        fun nextLine(xOffset: Float, lbaseline: Float)
    }

    /**
     */
    interface JSON : Check {
        /**
         */
        fun getSurface(text: CharSequence): String
    }
} 