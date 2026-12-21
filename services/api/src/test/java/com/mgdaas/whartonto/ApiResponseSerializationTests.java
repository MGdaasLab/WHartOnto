package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.common.api.ApiResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ApiResponseSerializationTests {
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void preservesNullFieldsInSuccessfulResponses() throws Exception {
        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(ApiResponse.ok(null)));

        assertThat(json.has("data")).isTrue();
        assertThat(json.get("data").isNull()).isTrue();
        assertThat(json.has("errorCode")).isTrue();
        assertThat(json.get("errorCode").isNull()).isTrue();
        assertThat(json.has("message")).isTrue();
        assertThat(json.get("message").isNull()).isTrue();
    }

    @Test
    void preservesNullDataInErrorResponses() throws Exception {
        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsString(ApiResponse.error("TEST_ERROR", "failed")));

        assertThat(json.has("data")).isTrue();
        assertThat(json.get("data").isNull()).isTrue();
    }
}
