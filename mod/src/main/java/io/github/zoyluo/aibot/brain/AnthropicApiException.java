package io.github.zoyluo.aibot.brain;

public class AnthropicApiException extends Exception {
    public AnthropicApiException(String message) {
        super(message);
    }

    public AnthropicApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
