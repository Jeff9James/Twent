package com.twent.core.agent.llm

import com.twent.core.agent.model.AgentOutput

interface LlmApi {
    suspend fun generateAgentOutput(messages: List<LlmMessage>): AgentOutput?
}

data class LlmMessage(
    val role: MessageRole,
    val content: String
)

enum class MessageRole {
    SYSTEM,
    USER,
    ASSISTANT
}