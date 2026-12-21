package com.mgdaas.whartonto;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.common.web.GlobalExceptionHandler;
import com.mgdaas.whartonto.common.web.TraceIdFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTests {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @ParameterizedTest
    @CsvSource({
            "AI_DISABLED, BAD_REQUEST",
            "AI_MODEL_NOT_CONFIGURED, BAD_REQUEST",
            "AI_PROVIDER_CONFIG_INVALID, BAD_REQUEST",
            "AI_TOOL_OUTPUT_INVALID, BAD_REQUEST",
            "AI_CONVERSATION_NOT_FOUND, NOT_FOUND",
            "AI_CONVERSATION_TITLE_INVALID, BAD_REQUEST",
            "AI_MODEL_TIMEOUT, BAD_GATEWAY",
            "AI_MODEL_CALL_FAILED, BAD_GATEWAY"
    })
    void mapsAiErrorCodesToExpectedHttpStatus(String errorCode, HttpStatus expectedStatus) {
        ResponseEntity<ApiResponse<Void>> response = handler.handleAppException(new AppException(errorCode, "message"));

        assertThat(response.getStatusCode()).isEqualTo(expectedStatus);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().errorCode()).isEqualTo(errorCode);
        assertThat(response.getBody().message()).isEqualTo("message");
    }

    @Test
    void logsUnhandledExceptionWithTraceId(CapturedOutput output) {
        MDC.put(TraceIdFilter.TRACE_ID_MDC_KEY, "handler-trace-1");
        try {
            ResponseEntity<ApiResponse<Void>> response = handler.handleException(new RuntimeException("boom"));

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        } finally {
            MDC.remove(TraceIdFilter.TRACE_ID_MDC_KEY);
        }

        assertThat(output).contains("Unhandled API exception traceId=handler-trace-1");
    }
}
