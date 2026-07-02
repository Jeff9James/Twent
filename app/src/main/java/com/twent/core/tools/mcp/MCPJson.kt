package com.twent.core.tools.mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.contextual
import kotlinx.serialization.serializer

/**
 */
val McpJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    isLenient = true
}

// Use a simpler approach without contextual serializers
// This will avoid the need for complex serialization setup 