package com.mgdaas.whartonto.runtime.service;

import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.api.CreateFunnelRunRequest;
import com.mgdaas.whartonto.runtime.api.FunnelRunSummary;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.FunnelRun;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class FunnelRunService {
    private final RuntimeMapper runtimeMapper;
    private final IntegrationMapper integrationMapper;
    private final FunnelPreflightService preflightService;
    private final DatasetVersionService datasetVersionService;
    private final ProjectAuthorizationService authorization;
    private final AuditEventService auditEventService;
    private final FunnelMetrics metrics;

    public FunnelRunService(
            RuntimeMapper runtimeMapper,
            IntegrationMapper integrationMapper,
            FunnelPreflightService preflightService,
            DatasetVersionService datasetVersionService,
            ProjectAuthorizationService authorization,
            AuditEventService auditEventService,
            FunnelMetrics metrics
    ) {
        this.runtimeMapper = runtimeMapper;
        this.integrationMapper = integrationMapper;
        this.preflightService = preflightService;
        this.datasetVersionService = datasetVersionService;
        this.authorization = authorization;
        this.auditEventService = auditEventService;
        this.metrics = metrics;
    }

    @Transactional
    public FunnelRunSummary create(UUID projectId, CreateFunnelRunRequest request) {
        authorization.requirePermission(projectId, ProjectPermission.HYDRATION_RUN);
        runtimeMapper.lockDatasetVersion(projectId, request.datasetVersionId());
        runtimeMapper.findDatasetVersion(projectId, request.datasetVersionId())
                .orElseThrow(() -> new AppException("DATASET_VERSION_NOT_FOUND", "Dataset version not found"));
        return createLocked(projectId, request);
    }

    private FunnelRunSummary createLocked(UUID projectId, CreateFunnelRunRequest request) {
        lockReferencedMapping(projectId, request.mappingId());
        var existing = runtimeMapper.findActiveFunnelRun(projectId, request.datasetVersionId(), request.mappingId());
        if (existing.isPresent()) {
            return FunnelRunSummary.from(existing.get());
        }
        FunnelPreflight preflight = preflightService.validate(projectId, request.datasetVersionId(), request.mappingId());
        datasetVersionService.markHydrating(projectId, request.datasetVersionId());
        FunnelRun run = FunnelRun.pending(
                projectId,
                request.datasetVersionId(),
                request.mappingId(),
                preflight.objectType().getId(),
                preflight.ontologyVersion().getId(),
                runtimeMapper.nextFunnelAttemptNo(request.datasetVersionId(), request.mappingId()),
                CurrentUserContext.requireUserId(),
                LocalDateTime.now()
        );
        runtimeMapper.insertFunnelRun(run);
        auditEventService.record(
                projectId,
                run.getCreatedBy(),
                "FUNNEL_RUN_REQUESTED",
                "FUNNEL_RUN",
                run.getId().toString(),
                "{\"datasetVersionId\":\"%s\",\"mappingId\":\"%s\"}".formatted(
                        run.getDatasetVersionId(),
                        run.getMappingId()
                )
        );
        metrics.recordRequested();
        return FunnelRunSummary.from(run);
    }

    private void lockReferencedMapping(UUID projectId, UUID mappingId) {
        integrationMapper.lockOntologyMapping(projectId, mappingId)
                .orElseThrow(() -> new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found"));
    }

    public FunnelRunSummary get(UUID projectId, UUID runId) {
        authorization.requireAnyPermission(projectId, ProjectPermission.ANALYTICS_READ, ProjectPermission.HYDRATION_RUN);
        FunnelRun run = runtimeMapper.findFunnelRun(projectId, runId)
                .orElseThrow(() -> new AppException("FUNNEL_RUN_NOT_FOUND", "Funnel run not found"));
        return FunnelRunSummary.from(run);
    }

    public List<FunnelRunSummary> list(UUID projectId, UUID datasetVersionId) {
        authorization.requireAnyPermission(projectId, ProjectPermission.ANALYTICS_READ, ProjectPermission.HYDRATION_RUN);
        return runtimeMapper.findFunnelRuns(projectId, datasetVersionId).stream()
                .map(FunnelRunSummary::from)
                .toList();
    }
}
