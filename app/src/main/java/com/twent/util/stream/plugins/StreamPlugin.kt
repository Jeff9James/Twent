package com.twent.util.stream.plugins

/**
 * The possible states of a stream processing plugin.
 */
enum class PluginState {
    /** The plugin is inactive and not matching any pattern. */
    IDLE,
    /** The plugin has matched the beginning of a potential pattern and is consuming more characters to verify a full match. */
    TRYING,
    /** The plugin has confirmed a full pattern match and is actively processing the content of that pattern. */
    PROCESSING,
    /** 
     * The plugin is in a waiting state, accumulating characters that may need to be returned to the processor.
     * If the next character confirms the pattern, it continues as PROCESSING; otherwise, returns all accumulated characters.
     */
    WAITFOR
}

/**
 * streamprocessplugininterface
 */
interface StreamPlugin {
    /**
     * The current state of the plugin. This replaces the previous boolean flags
     * for better state management.
     */
    val state: PluginState
    
    /**
     */
    fun processChar(c: Char, atStartOfLine: Boolean): Boolean
    
    /**
     * initializeplugin
     * @return yesnoinitializesuccess
     */
    fun initPlugin(): Boolean
    
    /**
     */
    fun destroy()
    
    /**
     */
    fun reset()
} 