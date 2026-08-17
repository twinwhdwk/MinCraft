package io.github.zoyluo.aibot.brain;

import java.util.List;

public interface LlmApiClient {
    ChatResponse chat(List<ChatMessage> history, List<ToolDefinition> tools) throws Exception;
}
