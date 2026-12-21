package com.mgdaas.whartonto.ai.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.agent.ModelingTurnEvent;
import com.mgdaas.whartonto.ai.model.AiModelingRequest;
import com.mgdaas.whartonto.ai.service.VibeModelingService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/ai/modeling")
public class VibeModelingStreamController {
    private final VibeModelingService vibeModelingService;
    private final ObjectMapper objectMapper;

    public VibeModelingStreamController(VibeModelingService vibeModelingService, ObjectMapper objectMapper) {
        this.vibeModelingService = vibeModelingService;
        this.objectMapper = objectMapper;
    }

    @PostMapping(value = "/agent-turn/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> agentTurnStream(
            @PathVariable UUID projectId,
            @Valid @RequestBody AiModelingRequest request
    ) {
        return vibeModelingService.agentTurnStream(projectId, request)
                .map(event -> ServerSentEvent.<String>builder()
                        .event(event.type())
                        .data(toJson(event))
                        .build());
    }

    private String toJson(ModelingTurnEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", event.type());
        switch (event.type()) {
            case "assistant_delta" -> payload.put("delta", event.delta());
            case "tool_call" -> payload.put("toolName", event.toolName());
            case "tool_result" -> payload.put("toolEvent", event.toolEvent());
            case "turn_completed" -> {
                payload.put("runId", event.runId());
                payload.put("conversationId", event.conversationId());
                payload.put("assistantMessage", event.result().assistantMessage());
                payload.put("toolEvents", event.result().toolEvents());
                payload.put("warnings", event.result().warnings());
                payload.put("usage", event.result().usage());
            }
            case "error" -> {
                payload.put("runId", event.runId());
                payload.put("conversationId", event.conversationId());
                payload.put("assistantMessage", event.result().assistantMessage());
                payload.put("toolEvents", event.result().toolEvents());
                payload.put("errorCode", event.errorCode());
                payload.put("message", event.message());
            }
            default -> {
            }
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            return "{\"type\":\"error\",\"errorCode\":\"AI_MODEL_CALL_FAILED\",\"message\":\"AI model call failed\"}";
        }
    }
}
