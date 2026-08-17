package io.github.zoyluo.aibot.brain;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import io.github.zoyluo.aibot.AIBotConfig;
import io.github.zoyluo.aibot.log.BotLog;
import io.github.zoyluo.aibot.log.LogCategory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Claude (Anthropic Messages API) brain client. Non-streaming, mirroring {@link DeepSeekApiClient}'s
 * request/retry shape so both clients are interchangeable behind {@link LlmApiClient}. The wire
 * format differs from DeepSeek's OpenAI-compatible shape: system prompt is a top-level field (not a
 * "system"-role message), tool results are "user" messages carrying tool_result content blocks
 * instead of "tool"-role messages, and tool_use input is a native JSON object rather than a
 * function.arguments string — {@link ChatToolCall#arguments()} still stores it serialized as a
 * string so the shared ChatMessage/ChatToolCall records stay provider-neutral.
 */
public final class AnthropicApiClient implements LlmApiClient {
    private static final String API_VERSION = "2023-06-01";
    private static final Gson GSON = new Gson();

    private final AIBotConfig.Anthropic config;
    private final HttpClient httpClient;

    public AnthropicApiClient(AIBotConfig.Anthropic config) {
        this.config = config;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    @Override
    public ChatResponse chat(List<ChatMessage> history, List<ToolDefinition> tools) throws AnthropicApiException {
        if (config.apiKey() == null || config.apiKey().isBlank()) {
            throw new AnthropicApiException("anthropic_api_key_missing");
        }

        JsonObject body = new JsonObject();
        body.addProperty("model", config.model());
        body.addProperty("max_tokens", config.maxTokens());
        String systemPrompt = extractSystemPrompt(history);
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            body.addProperty("system", systemPrompt);
        }
        if (tools != null && !tools.isEmpty()) {
            body.add("tools", serializeTools(tools));
        }
        body.add("messages", serializeMessages(history));
        BotLog.api(null, "api_request",
                "model", config.model(),
                "msg_count", history.size(),
                "tools_count", tools == null ? 0 : tools.size(),
                "max_tokens", config.maxTokens());

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(normalizedBaseUrl() + "/v1/messages"))
                .timeout(Duration.ofSeconds(config.timeoutSeconds()))
                .header("x-api-key", config.apiKey())
                .header("anthropic-version", API_VERSION)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = sendWithRetry(request);
        if (response.statusCode() != 200) {
            throw new AnthropicApiException(classifyStatus(response.statusCode(), response.body()));
        }
        if (response.body() == null || response.body().isBlank()) {
            throw new AnthropicApiException("empty_response");
        }
        return parseResponse(response.body());
    }

    private HttpResponse<String> sendWithRetry(HttpRequest request) throws AnthropicApiException {
        int attempts = Math.max(0, config.retryCount()) + 1;
        long backoffMs = Math.max(1, config.retryBackoffMs());
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if ((status == 429 || status >= 500) && attempt < attempts) {
                    BotLog.warn(LogCategory.API, null, "api_retry", "attempt", attempt, "reason", status, "backoff_ms", backoffMs);
                    sleep(backoffMs);
                    backoffMs *= 2;
                    continue;
                }
                return response;
            } catch (HttpTimeoutException exception) {
                if (attempt >= attempts) {
                    BotLog.error("api_timeout", exception, "attempt", attempt);
                    throw new AnthropicApiException("api_timeout: " + exception.getMessage(), exception);
                }
                BotLog.warn(LogCategory.API, null, "api_retry", "attempt", attempt, "reason", "api_timeout", "backoff_ms", backoffMs);
                sleep(backoffMs);
                backoffMs *= 2;
            } catch (IOException exception) {
                if (attempt >= attempts) {
                    BotLog.error("api_io_error", exception, "attempt", attempt);
                    throw new AnthropicApiException("io_error: " + exception.getMessage(), exception);
                }
                BotLog.warn(LogCategory.API, null, "api_retry", "attempt", attempt, "reason", "io_error", "backoff_ms", backoffMs);
                sleep(backoffMs);
                backoffMs *= 2;
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new AnthropicApiException("interrupted", exception);
            }
        }
        throw new AnthropicApiException("retry_exhausted");
    }

    private static void sleep(long millis) throws AnthropicApiException {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AnthropicApiException("interrupted", exception);
        }
    }

    private String normalizedBaseUrl() {
        String base = config.baseUrl();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    private static String classifyStatus(int status, String body) {
        String excerpt = body == null ? "" : body.substring(0, Math.min(200, body.length()));
        if (status == 429) {
            return "rate_limited: status=429 body=" + excerpt;
        }
        if (status == 408) {
            return "api_timeout: status=408 body=" + excerpt;
        }
        if (status >= 500) {
            return "server_error: status=" + status + " body=" + excerpt;
        }
        if (status == 401 || status == 403) {
            return "auth_error: status=" + status + " body=" + excerpt;
        }
        return "http_error: status=" + status + " body=" + excerpt;
    }

    /** The first history entry is always the conversation's system message (see BrainCoordinator). */
    private static String extractSystemPrompt(List<ChatMessage> history) {
        if (history.isEmpty()) {
            return null;
        }
        ChatMessage first = history.get(0);
        return "system".equals(first.role()) ? first.content() : null;
    }

    private static JsonArray serializeMessages(List<ChatMessage> history) {
        JsonArray messages = new JsonArray();
        for (ChatMessage message : history) {
            if ("system".equals(message.role())) {
                continue; // hoisted into the top-level "system" field
            }
            JsonObject object = new JsonObject();
            if ("tool".equals(message.role())) {
                object.addProperty("role", "user");
                JsonArray content = new JsonArray();
                JsonObject toolResult = new JsonObject();
                toolResult.addProperty("type", "tool_result");
                toolResult.addProperty("tool_use_id", message.toolCallId());
                toolResult.addProperty("content", message.content() == null ? "" : message.content());
                content.add(toolResult);
                object.add("content", content);
            } else if ("assistant".equals(message.role())) {
                object.addProperty("role", "assistant");
                JsonArray content = new JsonArray();
                if (message.content() != null && !message.content().isBlank()) {
                    JsonObject text = new JsonObject();
                    text.addProperty("type", "text");
                    text.addProperty("text", message.content());
                    content.add(text);
                }
                if (message.toolCalls() != null) {
                    for (ChatToolCall call : message.toolCalls()) {
                        JsonObject toolUse = new JsonObject();
                        toolUse.addProperty("type", "tool_use");
                        toolUse.addProperty("id", call.id());
                        toolUse.addProperty("name", call.name());
                        toolUse.add("input", parseArguments(call.arguments()));
                        content.add(toolUse);
                    }
                }
                object.add("content", content);
            } else {
                object.addProperty("role", "user");
                object.addProperty("content", message.content() == null ? "" : message.content());
            }
            messages.add(object);
        }
        return messages;
    }

    private static JsonObject parseArguments(String arguments) {
        if (arguments == null || arguments.isBlank()) {
            return new JsonObject();
        }
        try {
            JsonElement parsed = JsonParser.parseString(arguments);
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
        } catch (JsonSyntaxException exception) {
            return new JsonObject();
        }
    }

    private static JsonArray serializeTools(List<ToolDefinition> tools) {
        JsonArray array = new JsonArray();
        for (ToolDefinition tool : tools) {
            JsonObject definition = new JsonObject();
            definition.addProperty("name", tool.name());
            definition.addProperty("description", tool.description());
            definition.add("input_schema", tool.parametersSchema());
            array.add(definition);
        }
        return array;
    }

    static ChatResponse parseResponse(String body) throws AnthropicApiException {
        try {
            JsonObject root = JsonParser.parseString(body).getAsJsonObject();
            JsonArray blocks = root.has("content") && root.get("content").isJsonArray()
                    ? root.getAsJsonArray("content")
                    : new JsonArray();
            StringBuilder text = new StringBuilder();
            List<ChatToolCall> toolCalls = new ArrayList<>();
            for (JsonElement element : blocks) {
                JsonObject block = element.getAsJsonObject();
                String type = nullableString(block.get("type"));
                if ("text".equals(type)) {
                    if (!text.isEmpty()) {
                        text.append('\n');
                    }
                    text.append(nullableString(block.get("text")));
                } else if ("tool_use".equals(type)) {
                    JsonElement input = block.get("input");
                    toolCalls.add(new ChatToolCall(
                            nullableString(block.get("id")),
                            nullableString(block.get("name")),
                            input == null ? "{}" : GSON.toJson(input)));
                }
            }
            String stopReason = nullableString(root.get("stop_reason"));
            String finishReason = switch (stopReason == null ? "" : stopReason) {
                case "tool_use" -> "tool_calls";
                case "end_turn" -> "stop";
                default -> stopReason;
            };

            JsonObject usage = root.has("usage") && root.get("usage").isJsonObject() ? root.getAsJsonObject("usage") : new JsonObject();
            int promptTokens = intField(usage, "input_tokens");
            int completionTokens = intField(usage, "output_tokens");
            int cacheHitTokens = intField(usage, "cache_read_input_tokens");
            BotLog.api(null, "api_response_received",
                    "tokens_in", promptTokens,
                    "tokens_out", completionTokens,
                    "cache_hit", cacheHitTokens,
                    "finish_reason", finishReason);

            String content = text.isEmpty() ? null : text.toString();
            return new ChatResponse(content, toolCalls, finishReason, promptTokens, completionTokens, cacheHitTokens);
        } catch (RuntimeException exception) {
            BotLog.error("api_parse_error", exception, "body_excerpt", body.substring(0, Math.min(200, body.length())));
            throw new AnthropicApiException("bad_response: " + exception.getMessage(), exception);
        }
    }

    private static String nullableString(JsonElement element) {
        return element == null || element.isJsonNull() ? null : element.getAsString();
    }

    private static int intField(JsonObject object, String name) {
        return object.has(name) && !object.get(name).isJsonNull() ? object.get(name).getAsInt() : 0;
    }
}
