    private fun parseTriggerSpec(triggerType: TriggerType, json: String): TriggerSpec {
        val obj = kotlinx.serialization.json.Json
            .decodeFromString<kotlinx.serialization.json.JsonObject>(json)
        return when (triggerType) {
            TriggerType.MANUAL -> TriggerSpec.None
            TriggerType.SCHEDULED -> TriggerSpec.Schedule(
                cronExpression = obj["cronExpression"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: throw IllegalArgumentException("missing field: cronExpression"),
                timezone = obj["timezone"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: "UTC",
            )
            TriggerType.WEBHOOK -> TriggerSpec.Webhook(
                path = obj["path"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: throw IllegalArgumentException("missing field: path"),
                secret = obj["secret"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: "",
            )
            TriggerType.MCP_EVENT -> TriggerSpec.McpEvent(
                mcpServerId = obj["mcpServerId"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: throw IllegalArgumentException("missing field: mcpServerId"),
                eventName = obj["eventName"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: throw IllegalArgumentException("missing field: eventName"),
            )
            TriggerType.COMPOSIO_EVENT -> TriggerSpec.ComposioEvent(
                toolkit = obj["toolkit"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: throw IllegalArgumentException("missing field: toolkit"),
                triggerName = obj["triggerName"]
                    ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                    ?: throw IllegalArgumentException("missing field: triggerName"),
            )
        }
    }

    private companion object {
        private const val TAG = "BotTools"
    }
