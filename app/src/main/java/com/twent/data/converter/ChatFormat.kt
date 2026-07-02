package com.twent.data.converter

/**
 */
enum class ChatFormat {
    OPERIT,
    
    /** ChatGPT conversations.json format */
    CHATGPT,
    
    /** ChatBox exportformat */
    CHATBOX,
    
    /** Claude exportformat */
    CLAUDE,
    
    /** Markdown format */
    MARKDOWN,
    
    GENERIC_JSON,
    
    /** CSV format */
    CSV,
    
    PLAIN_TEXT,
    
    /** unknownformat */
    UNKNOWN
}

/**
 * exportformat
 */
enum class ExportFormat {
    JSON,
    
    /** Markdown format */
    MARKDOWN,
    
    /** HTML format */
    HTML,
    
    TXT,
    
    /** CSV format */
    CSV
}
