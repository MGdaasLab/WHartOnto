package com.mgdaas.whartonto.ai.api;

import com.mgdaas.whartonto.ai.model.AiConversationSnapshot;
import com.mgdaas.whartonto.ai.model.AiConversationSummary;
import com.mgdaas.whartonto.ai.service.AiConversationService;
import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.service.ProjectService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/ai/modeling/conversations")
public class AiConversationController {
    private final ProjectService projectService;
    private final AiConversationService conversationService;

    public AiConversationController(
            ProjectService projectService,
            AiConversationService conversationService
    ) {
        this.projectService = projectService;
        this.conversationService = conversationService;
    }

    @GetMapping
    public ApiResponse<List<AiConversationSummary>> list(
            @PathVariable UUID projectId,
            @RequestParam UUID branchId
    ) {
        requireOntologyEdit(projectId);
        return ApiResponse.ok(conversationService.listConversations(projectId, branchId));
    }

    @GetMapping("/latest")
    public ApiResponse<AiConversationSnapshot> latest(
            @PathVariable UUID projectId,
            @RequestParam UUID branchId
    ) {
        requireOntologyEdit(projectId);
        return ApiResponse.ok(conversationService.latestConversation(projectId, branchId).orElse(null));
    }

    @GetMapping("/{conversationId}")
    public ApiResponse<AiConversationSnapshot> get(
            @PathVariable UUID projectId,
            @PathVariable UUID conversationId,
            @RequestParam UUID branchId
    ) {
        requireOntologyEdit(projectId);
        return ApiResponse.ok(conversationService.getConversation(projectId, branchId, conversationId));
    }

    @PatchMapping("/{conversationId}")
    public ApiResponse<AiConversationSummary> rename(
            @PathVariable UUID projectId,
            @PathVariable UUID conversationId,
            @RequestBody UpdateAiConversationRequest request
    ) {
        requireOntologyEdit(projectId);
        return ApiResponse.ok(conversationService.renameConversation(projectId, conversationId, request.title()));
    }

    @DeleteMapping("/{conversationId}")
    public ApiResponse<Void> delete(
            @PathVariable UUID projectId,
            @PathVariable UUID conversationId
    ) {
        requireOntologyEdit(projectId);
        conversationService.deleteConversation(projectId, conversationId);
        return ApiResponse.ok(null);
    }

    private void requireOntologyEdit(UUID projectId) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
    }
}
