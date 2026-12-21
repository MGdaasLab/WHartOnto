package com.mgdaas.whartonto.ai.service;

import com.mgdaas.whartonto.ai.agent.ModelingAgentRunner;
import com.mgdaas.whartonto.ai.agent.ModelingTurnEvent;
import com.mgdaas.whartonto.ai.agent.TurnCommand;
import com.mgdaas.whartonto.ai.agent.TurnResult;
import com.mgdaas.whartonto.ai.config.ResolvedModelGatewayConfig;
import com.mgdaas.whartonto.ai.model.AiChatMessage;
import com.mgdaas.whartonto.ai.model.AiConversation;
import com.mgdaas.whartonto.ai.model.AiModelingRequest;
import com.mgdaas.whartonto.ai.model.AiModelingResponse;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.model.OntologyBranch;
import com.mgdaas.whartonto.ontology.service.OntologyWorkflowService;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.service.ProjectService;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import reactor.core.publisher.Flux;

@Service
public class VibeModelingService {
    private final ModelGatewayConfigProvider configProvider;
    private final ProjectService projectService;
    private final OntologyWorkflowService workflowService;
    private final ModelingAgentRunner modelingAgentRunner;
    private final AuditEventService auditEventService;
    private final AiConversationService conversationService;

    public VibeModelingService(
            ModelGatewayConfigProvider configProvider,
            ProjectService projectService,
            OntologyWorkflowService workflowService,
            ModelingAgentRunner modelingAgentRunner,
            AuditEventService auditEventService,
            AiConversationService conversationService
    ) {
        this.configProvider = configProvider;
        this.projectService = projectService;
        this.workflowService = workflowService;
        this.modelingAgentRunner = modelingAgentRunner;
        this.auditEventService = auditEventService;
        this.conversationService = conversationService;
    }

    public AiModelingResponse agentTurn(UUID projectId, AiModelingRequest request) {
        Preflight preflight = preflight(projectId, request);
        ResolvedModelGatewayConfig config = preflight.config();
        OntologyBranch branch = preflight.branch();
        String runId = UUID.randomUUID().toString();
        UUID userId = CurrentUserContext.requireUserId();
        AiConversation conversation = resolveConversation(projectId, request, userId);
        List<AiChatMessage> history = conversation == null ? request.messages() : conversationService.history(conversation.getId());
        TurnResult result = modelingAgentRunner.runTurn(new TurnCommand(
                projectId,
                config,
                request.message(),
                history,
                request.context()
        ));
        if (conversation != null) {
            conversationService.appendTurn(conversation.getId(), request.message(), result);
        }
        auditTurn(projectId, userId, branch, config, runId, result.toolEvents().size());
        Map<String, Object> usage = withToolEventCount(result);

        return new AiModelingResponse(
                runId,
                result.assistantMessage(),
                result.toolEvents(),
                result.warnings(),
                usage,
                conversation == null ? null : conversation.getId().toString()
        );
    }

    public Flux<ModelingTurnEvent> agentTurnStream(UUID projectId, AiModelingRequest request) {
        Preflight preflight = preflight(projectId, request);
        String runId = UUID.randomUUID().toString();
        UUID userId = CurrentUserContext.requireUserId();
        AiConversation conversation = resolveConversation(projectId, request, userId);
        List<AiChatMessage> history = conversation == null ? request.messages() : conversationService.history(conversation.getId());
        TurnCommand command = new TurnCommand(
                projectId,
                preflight.config(),
                request.message(),
                history,
                request.context()
        );
        return modelingAgentRunner.streamTurn(command)
                .map(event -> {
                    if (!"turn_completed".equals(event.type()) && !"error".equals(event.type())) {
                        return event;
                    }
                    TurnResult result = event.result();
                    TurnResult resultWithUsage = new TurnResult(
                            result.assistantMessage(),
                            result.toolEvents(),
                            result.warnings(),
                            withToolEventCount(result),
                            result.segments()
                    );
                    ModelingTurnEvent terminalEvent = "turn_completed".equals(event.type())
                            ? ModelingTurnEvent.completed(resultWithUsage)
                            : ModelingTurnEvent.error(event.errorCode(), event.message(), resultWithUsage);
                    return terminalEvent
                            .withRunId(runId)
                            .withConversationId(conversation == null ? null : conversation.getId().toString());
                })
                .doOnNext(event -> {
                    boolean terminal = "turn_completed".equals(event.type()) || "error".equals(event.type());
                    if (terminal && conversation != null) {
                        conversationService.appendTurn(conversation.getId(), request.message(), event.result());
                    }
                    if ("turn_completed".equals(event.type())) {
                        auditTurn(projectId, userId, preflight.branch(), preflight.config(), runId,
                                event.result().toolEvents().size());
                    }
                });
    }

    private Preflight preflight(UUID projectId, AiModelingRequest request) {
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_EDIT);
        OntologyBranch branch = workflowService.getBranch(projectId, request.branchId());
        if (!"OPEN".equals(branch.getStatus())) {
            throw new AppException("ONTOLOGY_BRANCH_NOT_OPEN", "Branch must be OPEN for AI modeling");
        }
        ResolvedModelGatewayConfig config = configProvider.resolve(projectId, request.modelId());
        if (!config.enabled()) {
            throw new AppException("AI_MODEL_NOT_CONFIGURED", "AI model is not configured");
        }
        return new Preflight(branch, config);
    }

    private AiConversation resolveConversation(UUID projectId, AiModelingRequest request, UUID userId) {
        boolean serverSession = request.conversationId() != null || request.messages().isEmpty();
        if (!serverSession) {
            return null;
        }
        return conversationService.getOrCreate(projectId, request.branchId(), request.conversationId(), userId, request.message());
    }

    private void auditTurn(
            UUID projectId,
            OntologyBranch branch,
            ResolvedModelGatewayConfig config,
            String runId,
            int toolEventCount
    ) {
        auditTurn(projectId, CurrentUserContext.requireUserId(), branch, config, runId, toolEventCount);
    }

    private void auditTurn(
            UUID projectId,
            UUID userId,
            OntologyBranch branch,
            ResolvedModelGatewayConfig config,
            String runId,
            int toolEventCount
    ) {
        auditEventService.record(
                projectId,
                userId,
                "AI_MODELING_AGENT_TURN",
                "ontology_branch",
                branch.getId().toString(),
                "{\"runId\":\"" + runId + "\",\"providerId\":\"" + config.providerId()
                        + "\",\"modelId\":\"" + config.modelId()
                        + "\",\"toolEventCount\":" + toolEventCount + "}"
        );
    }

    private Map<String, Object> withToolEventCount(TurnResult result) {
        Map<String, Object> usage = new LinkedHashMap<>(result.usage());
        usage.put("toolEventCount", result.toolEvents().size());
        return usage;
    }

    private record Preflight(OntologyBranch branch, ResolvedModelGatewayConfig config) {
    }
}
