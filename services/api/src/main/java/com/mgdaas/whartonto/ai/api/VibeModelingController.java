package com.mgdaas.whartonto.ai.api;

import com.mgdaas.whartonto.ai.model.AiModelingRequest;
import com.mgdaas.whartonto.ai.model.AiModelingResponse;
import com.mgdaas.whartonto.ai.service.VibeModelingService;
import com.mgdaas.whartonto.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/ai/modeling")
public class VibeModelingController {
    private final VibeModelingService vibeModelingService;

    public VibeModelingController(VibeModelingService vibeModelingService) {
        this.vibeModelingService = vibeModelingService;
    }

    @PostMapping("/agent-turn")
    public ApiResponse<AiModelingResponse> agentTurn(
            @PathVariable UUID projectId,
            @Valid @RequestBody AiModelingRequest request
    ) {
        return ApiResponse.ok(vibeModelingService.agentTurn(projectId, request));
    }
}
