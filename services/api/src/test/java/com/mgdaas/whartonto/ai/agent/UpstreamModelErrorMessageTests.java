package com.mgdaas.whartonto.ai.agent;

import io.agentscope.core.model.transport.HttpTransportException;
import io.agentscope.extensions.model.openai.exception.OpenAIException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UpstreamModelErrorMessageTests {
    @Test
    void extractsMessageFromNestedTransportResponse() {
        Throwable failure = new RuntimeException("wrapper", new HttpTransportException(
                "HTTP request failed",
                402,
                "{\"error\":{\"message\":\"  Insufficient Balance  \",\"type\":\"unknown_error\"}}"
        ));

        assertThat(UpstreamModelErrorMessage.from(failure)).isEqualTo("Insufficient Balance");
    }

    @Test
    void extractsMessageFromOpenAiExceptionResponse() {
        Throwable failure = OpenAIException.create(
                402,
                "HTTP transport error during streaming",
                null,
                "{\"error\":{\"message\":\"Insufficient Balance\"}}"
        );

        assertThat(UpstreamModelErrorMessage.from(failure)).isEqualTo("Insufficient Balance");
    }

    @Test
    void fallsBackWithoutExposingInvalidOrUnsupportedBodies() {
        assertThat(UpstreamModelErrorMessage.from(transport("not-json")))
                .isEqualTo("AI model call failed");
        assertThat(UpstreamModelErrorMessage.from(transport("{\"error\":{\"message\":42}}")))
                .isEqualTo("AI model call failed");
        assertThat(UpstreamModelErrorMessage.from(transport("{\"error\":{\"message\":\"   \"}}")))
                .isEqualTo("AI model call failed");
        assertThat(UpstreamModelErrorMessage.from(transport("{}")))
                .isEqualTo("AI model call failed");
        assertThat(UpstreamModelErrorMessage.from(transport(null)))
                .isEqualTo("AI model call failed");
        assertThat(UpstreamModelErrorMessage.from(new RuntimeException("secret raw failure")))
                .isEqualTo("AI model call failed");
    }

    @Test
    void limitsExtractedMessageToFiveHundredCharacters() {
        String message = "x".repeat(501);

        assertThat(UpstreamModelErrorMessage.from(transport(
                "{\"error\":{\"message\":\"" + message + "\"}}"
        )))
                .hasSize(500)
                .isEqualTo("x".repeat(500));
    }

    private HttpTransportException transport(String body) {
        return new HttpTransportException("HTTP request failed", 402, body);
    }
}
