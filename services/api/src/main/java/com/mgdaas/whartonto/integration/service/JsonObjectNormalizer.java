package com.mgdaas.whartonto.integration.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.common.error.AppException;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
class JsonObjectNormalizer {
    private final ObjectMapper objectMapper;

    JsonObjectNormalizer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    String normalize(String value, String errorCode, String nonObjectMessage, String invalidJsonMessage) {
        if (value == null || value.isBlank()) {
            return "{}";
        }
        try {
            JsonNode jsonNode = objectMapper.readTree(value);
            if (!jsonNode.isObject()) {
                throw new AppException(errorCode, nonObjectMessage);
            }
            return objectMapper.writeValueAsString(jsonNode);
        } catch (JsonProcessingException exception) {
            throw new AppException(errorCode, invalidJsonMessage);
        }
    }

    String write(Map<String, String> value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("JSON object serialization failed", exception);
        }
    }
}
