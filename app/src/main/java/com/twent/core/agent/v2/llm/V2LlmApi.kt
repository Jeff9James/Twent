package com.twent.core.agent.v2.llm

import com.twent.core.agent.llm.LlmMessage
import com.twent.core.agent.llm.MessageRole
import com.twent.core.agent.v2.AgentOutput

interface V2LlmApi {
    suspend fun generateAgentOutput(messages: List<LlmMessage>): AgentOutput?
}
