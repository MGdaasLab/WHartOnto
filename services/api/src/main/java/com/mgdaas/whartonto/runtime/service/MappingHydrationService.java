package com.mgdaas.whartonto.runtime.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.UserAccount;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.MappingStatus;
import com.mgdaas.whartonto.integration.model.OntologyMapping;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.api.CreateFunnelRunRequest;
import com.mgdaas.whartonto.runtime.api.DatasetVersionSummary;
import com.mgdaas.whartonto.runtime.api.FunnelRunSummary;
import com.mgdaas.whartonto.runtime.api.MappingHydrationRunSummary;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.DatasetBatchMode;
import com.mgdaas.whartonto.runtime.model.DatasetVersion;
import com.mgdaas.whartonto.runtime.model.DatasetVersionStatus;
import com.mgdaas.whartonto.runtime.model.FunnelRun;
import com.mgdaas.whartonto.runtime.model.FunnelRunStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class MappingHydrationService {
    private final IntegrationMapper integrationMapper;
    private final RuntimeMapper runtimeMapper;
    private final DatasetVersionService datasetVersionService;
    private final FunnelRunService funnelRunService;
    private final AuditEventService auditEventService;
    private final ProjectAuthorizationService authorization;
    private final UserAccountMapper userAccountMapper;
    private final ObjectMapper objectMapper;

    public MappingHydrationService(
            IntegrationMapper integrationMapper,
            RuntimeMapper runtimeMapper,
            DatasetVersionService datasetVersionService,
            FunnelRunService funnelRunService,
            AuditEventService auditEventService,
            ProjectAuthorizationService authorization,
            UserAccountMapper userAccountMapper,
            ObjectMapper objectMapper
    ) {
        this.integrationMapper = integrationMapper;
        this.runtimeMapper = runtimeMapper;
        this.datasetVersionService = datasetVersionService;
        this.funnelRunService = funnelRunService;
        this.auditEventService = auditEventService;
        this.authorization = authorization;
        this.userAccountMapper = userAccountMapper;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public MappingHydrationRunSummary create(UUID projectId, UUID mappingId) {
        authorization.requirePermission(projectId, ProjectPermission.HYDRATION_RUN);
        return createLocked(projectId, requireReadyMapping(projectId, mappingId));
    }

    private MappingHydrationRunSummary createLocked(UUID projectId, OntologyMapping mapping) {
        DatasetBatchMode mode = mapping.getOperationFieldId() == null
                ? DatasetBatchMode.FULL_SNAPSHOT
                : DatasetBatchMode.UPSERT_DELTA;
        UUID predecessor = mode == DatasetBatchMode.UPSERT_DELTA
                ? runtimeMapper.findLatestConsumableDatasetVersion(projectId, mapping.getDatasetId())
                        .map(DatasetVersion::getId).orElse(null)
                : null;
        DatasetVersionSummary committed = datasetVersionService.createCommittedForDirectHydration(
                projectId, mapping.getDatasetId(), mapping.getSchemaSnapshotId(), mode, predecessor
        );
        FunnelRunSummary funnel = funnelRunService.create(
                projectId, new CreateFunnelRunRequest(committed.id(), mapping.getId())
        );
        auditEventService.record(
                projectId, CurrentUserContext.requireUserId(), "MAPPING_HYDRATION_REQUESTED",
                "DATASET_VERSION", committed.id().toString(), auditPayload(mapping, committed, funnel)
        );
        return reload(projectId, mapping, committed.id());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<MappingHydrationRunSummary> list(UUID projectId, UUID mappingId, int limit) {
        authorization.requireAnyPermission(
                projectId, ProjectPermission.ANALYTICS_READ, ProjectPermission.HYDRATION_RUN
        );
        OntologyMapping mapping = requireMapping(projectId, mappingId);
        List<DatasetVersion> versions = runtimeMapper.findDirectHydrationVersions(projectId, mappingId, limit);
        return summaries(projectId, mapping, versions);
    }

    @Transactional
    public MappingHydrationRunSummary retry(UUID projectId, UUID mappingId, UUID versionId) {
        authorization.requirePermission(projectId, ProjectPermission.HYDRATION_RUN);
        OntologyMapping mapping = requireReadyMapping(projectId, mappingId);
        requireLatestFailedDirectRun(projectId, mapping, versionId);
        FunnelRunSummary funnel = funnelRunService.create(
                projectId, new CreateFunnelRunRequest(versionId, mappingId)
        );
        auditRecovery("MAPPING_HYDRATION_RETRIED", mapping, versionId, funnel.id(), null);
        return reload(projectId, mapping, versionId);
    }

    @Transactional
    public MappingHydrationRunSummary restart(UUID projectId, UUID mappingId, UUID versionId) {
        authorization.requirePermission(projectId, ProjectPermission.HYDRATION_RUN);
        OntologyMapping mapping = requireReadyMapping(projectId, mappingId);
        runtimeMapper.lockDataset(projectId, mapping.getDatasetId());
        requireLatestFailedDirectRun(projectId, mapping, versionId);
        datasetVersionService.abandonCommittedDirectHydration(projectId, versionId);
        MappingHydrationRunSummary replacement = createLocked(projectId, mapping);
        auditRecovery(
                "MAPPING_HYDRATION_RESTARTED", mapping, replacement.id(),
                replacement.latestFunnelRun().id(), versionId
        );
        return replacement;
    }

    private OntologyMapping requireMapping(UUID projectId, UUID mappingId) {
        return integrationMapper.findOntologyMapping(projectId, mappingId)
                .orElseThrow(() -> new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found"));
    }

    private OntologyMapping requireReadyMapping(UUID projectId, UUID mappingId) {
        OntologyMapping mapping = requireMapping(projectId, mappingId);
        if (mapping.getStatus() != MappingStatus.ACTIVE
                || mapping.getDatasetId() == null
                || mapping.getSchemaSnapshotId() == null) {
            throw new AppException("FUNNEL_MAPPING_NOT_READY", "Mapping is not hydration-ready");
        }
        return mapping;
    }

    private MappingHydrationRunSummary reload(
            UUID projectId, OntologyMapping mapping, UUID datasetVersionId
    ) {
        DatasetVersion version = runtimeMapper.findDatasetVersion(projectId, datasetVersionId)
                .orElseThrow(() -> new AppException("DATASET_VERSION_NOT_FOUND", "Dataset version not found"));
        return summaries(projectId, mapping, List.of(version)).getFirst();
    }

    private void requireLatestFailedDirectRun(
            UUID projectId, OntologyMapping mapping, UUID datasetVersionId
    ) {
        runtimeMapper.lockDatasetVersion(projectId, datasetVersionId);
        DatasetVersion version = runtimeMapper.findDatasetVersion(projectId, datasetVersionId)
                .orElseThrow(() -> new AppException("DATASET_VERSION_NOT_FOUND", "Dataset version not found"));
        if (version.getStatus() != DatasetVersionStatus.COMMITTED
                || !Integer.valueOf(1).equals(version.getActiveSlot())) {
            throw invalidState();
        }
        DatasetVersion latestVersion = runtimeMapper
                .findDirectHydrationVersions(projectId, mapping.getId(), 1).stream()
                .findFirst()
                .orElse(null);
        FunnelRun latestAttempt = runtimeMapper.findFunnelRuns(projectId, datasetVersionId).stream()
                .filter(run -> mapping.getId().equals(run.getMappingId()))
                .findFirst()
                .orElse(null);
        if (latestVersion == null
                || !datasetVersionId.equals(latestVersion.getId())
                || latestAttempt == null
                || latestAttempt.getStatus() != FunnelRunStatus.FAILED) {
            throw invalidState();
        }
    }

    private void auditRecovery(
            String eventType,
            OntologyMapping mapping,
            UUID datasetVersionId,
            UUID funnelRunId,
            UUID replacedDatasetVersionId
    ) {
        FunnelRun funnel = runtimeMapper.findFunnelRun(mapping.getProjectId(), funnelRunId)
                .orElseThrow(() -> new AppException("FUNNEL_RUN_NOT_FOUND", "Funnel run not found"));
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("mappingId", mapping.getId().toString());
        payload.put("datasetVersionId", datasetVersionId.toString());
        payload.put("funnelRunId", funnelRunId.toString());
        payload.put("attemptNo", funnel.getAttemptNo());
        if (replacedDatasetVersionId != null) {
            payload.put("replacedDatasetVersionId", replacedDatasetVersionId.toString());
        }
        auditEventService.record(
                mapping.getProjectId(), CurrentUserContext.requireUserId(), eventType,
                "DATASET_VERSION", datasetVersionId.toString(), serializeAuditPayload(payload)
        );
    }

    private List<MappingHydrationRunSummary> summaries(
            UUID projectId, OntologyMapping mapping, List<DatasetVersion> versions
    ) {
        if (versions.isEmpty()) {
            return List.of();
        }
        List<UUID> versionIds = versions.stream().map(DatasetVersion::getId).toList();
        Map<UUID, FunnelRun> latestFunnelByVersionId = runtimeMapper
                .findLatestFunnelRunsByDatasetVersionIdsAndMappingId(projectId, versionIds, mapping.getId()).stream()
                .collect(Collectors.toMap(FunnelRun::getDatasetVersionId, Function.identity()));
        Map<UUID, String> creatorNames = creatorNames(versions);
        return versions.stream()
                .map(version -> MappingHydrationRunSummary.from(
                        mapping.getId(), mapping.getObjectTypeId(), version,
                        latestFunnelByVersionId.get(version.getId()), creatorNames.get(version.getCreatedBy())
                ))
                .toList();
    }

    private Map<UUID, String> creatorNames(Collection<DatasetVersion> versions) {
        List<UUID> creatorIds = versions.stream()
                .map(DatasetVersion::getCreatedBy)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .toList();
        if (creatorIds.isEmpty()) {
            return Map.of();
        }
        return userAccountMapper.findByIds(creatorIds).stream()
                .collect(Collectors.toMap(UserAccount::getId, UserAccount::getDisplayName));
    }

    private String auditPayload(
            OntologyMapping mapping,
            DatasetVersionSummary version,
            FunnelRunSummary funnel
    ) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("mappingId", mapping.getId().toString());
        payload.put("datasetVersionId", version.id().toString());
        payload.put("funnelRunId", funnel.id().toString());
        payload.put("batchMode", version.batchMode().name());
        payload.put("attemptNo", funnel.attemptNo());
        return serializeAuditPayload(payload);
    }

    private String serializeAuditPayload(ObjectNode payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize mapping hydration audit payload", exception);
        }
    }

    private AppException invalidState() {
        return new AppException(
                "DATASET_VERSION_INVALID_STATE",
                "Dataset version state does not allow this operation"
        );
    }
}
