package com.mgdaas.whartonto.ai.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.agentscope.core.model.transport.HttpTransportException;
import io.agentscope.extensions.model.openai.exception.OpenAIException;

final class UpstreamModelErrorMessage {
    static final String FALLBACK = "AI model call failed";
    private static final int MAX_LENGTH = 500;
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private UpstreamModelErrorMessage() {
    }

    static String from(Throwable throwable) {
        for (Throwable current = throwable; current != null; current = current.getCause()) {
            if (current instanceof HttpTransportException transport) {
                return fromResponseBody(transport.getResponseBody());
            }
            if (current instanceof OpenAIException openAiException) {
                return fromResponseBody(openAiException.getResponseBody());
            }
        }
        return FALLBACK;
    }

    private static String fromResponseBody(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return FALLBACK;
        }
        try {
            JsonNode messageNode = OBJECT_MAPPER.readTree(responseBody).at("/error/message");
            if (!messageNode.isTextual()) {
                return FALLBACK;
            }
            String message = messageNode.textValue().trim();
            if (message.isEmpty()) {
                return FALLBACK;
            }
            return message.length() <= MAX_LENGTH ? message : message.substring(0, MAX_LENGTH);
        } catch (Exception ignored) {
            return FALLBACK;
        }
    }
}
