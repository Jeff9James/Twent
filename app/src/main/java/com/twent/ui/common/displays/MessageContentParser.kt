package com.twent.ui.common.displays

import com.twent.util.ChatMarkupRegex

/**
 * A utility class to parse message content with XML markup.
 * Extracts tool requests, executions, and results from message content.
 */
class MessageContentParser {
    companion object {
        // XML markup patterns
        public val xmlStatusPattern = ChatMarkupRegex.xmlStatusPattern
        public val xmlToolResultPattern = ChatMarkupRegex.xmlToolResultPattern
        private val xmlToolRequestPattern = ChatMarkupRegex.xmlToolRequestPattern

        public val namePattern = ChatMarkupRegex.namePattern
        public val toolParamPattern = ChatMarkupRegex.toolParamPattern
    }
}