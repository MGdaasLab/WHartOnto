package com.mgdaas.whartonto.runtime.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.DataDataset;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.api.CommitDatasetVersionRequest;
import com.mgdaas.whartonto.runtime.api.CreateDatasetVersionRequest;
import com.mgdaas.whartonto.runtime.api.DatasetVersionSummary;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.DatasetBatchMode;
import com.mgdaas.whartonto.runtime.model.DatasetVersion;
import com.mgdaas.whartonto.runtime.model.DatasetVersionStatus;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class DatasetVersionService {
    private final RuntimeMapper runtimeMapper;
    private final IntegrationMapper integrationMapper;
    private final ProjectAuthorizationService authorization;
    private final AuditEventService auditEventService;
    private final ObjectMapper objectMapper;

    public DatasetVersionService(
            RuntimeMapper runtimeMapper,
            IntegrationMapper integrationMapper,
            ProjectAuthorizationService authorization,
            AuditEventService auditEventService,
            ObjectMapper objectMapper
    ) {
        this.runtimeMapper = runtimeMapper;
        this.integrationMapper = integrationMapper;
        this.authorization = authorization;
        this.auditEventService = auditEventService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public DatasetVersionSummary create(UUID projectId, UUID datasetId, CreateDatasetVersionRequest request) {
        authorization.requirePermission(projectId, ProjectPermission.HYDRATION_RUN);
        return createVersion(
                projectId,
                datasetId,
                request.schemaSnapshotId(),
                request.batchMode() == null ? DatasetBatchMode.FULL_SNAPSHOT : request.batchMode(),
                request.predecessorVersionId()
        );
    }

    @Transactional
    public DatasetVersionSummary createCommittedForDirectHydration(
            UUID projectId,
            UUID datasetId,
            UUID schemaSnapshotId,
            DatasetBatchMode batchMode,
            UUID predecessorVersionId
    ) {
        authorization.requirePermission(projectId, ProjectPermission.HYDRATION_RUN);
        DatasetVersionSummary created = createVersion(
                projectId, datasetId, schemaSnapshotId, batchMode, predecessorVersionId
        );
        return commitVersion(projectId, created.id(), new CommitDatasetVersionRequest(null, null, null));
    }

    private DatasetVersionSummary createVersion(
            UUID projectId,
            UUID datasetId,
            UUID schemaSnapshotId,
            DatasetBatchMode batchMode,
            UUID predecessorVersionId
    ) {
        DataDataset dataset = requireDataset(projectId, datasetId);
        if (!schemaSnapshotId.equals(dataset.getSchemaSnapshotId())) {
            throw new AppException("DATASET_VERSION_SCHEMA_MISMATCH", "Dataset schema snapshot does not match");
        }
        requireLocator(dataset.getLocatorJson());
        runtimeMapper.lockDataset(projectId, datasetId);
        validatePredecessor(projectId, datasetId, batchMode, predecessorVersionId);
        LocalDateTime now = LocalDateTime.now();
        DatasetVersion version = new DatasetVersion(
                UUID.randomUUID(),
                projectId,
                datasetId,
                runtimeMapper.nextDatasetVersionNo(datasetId),
                schemaSnapshotId,
                DatasetVersionStatus.WRITING,
                1,
                dataset.getLocatorJson(),
                null,
                null,
                null,
                CurrentUserContext.requireUserId(),
                now,
                null,
                null,
                now
        );
        version.setBatchMode(batchMode);
        version.setPredecessorVersionId(predecessorVersionId);
        version.setWatermarkJson("{}");
        try {
            runtimeMapper.insertDatasetVersion(version);
        } catch (DuplicateKeyException exception) {
            throw new AppException("DATASET_VERSION_ACTIVE", "Dataset already has an active version");
        }
        audit(version, "DATASET_VERSION_BEGUN");
        return DatasetVersionSummary.from(version);
    }

    @Transactional
    public DatasetVersionSummary commit(UUID projectId, UUID versionId, CommitDatasetVersionRequest request) {
        authorization.requirePermission(projectId, ProjectPermission.HYDRATION_RUN);
        requireVersion(projectId, versionId);
        return commitVersion(projectId, versionId, request);
    }

    private DatasetVersionSummary commitVersion(
            UUID projectId,
            UUID versionId,
            CommitDatasetVersionRequest request
    ) {
        LocalDateTime now = LocalDateTime.now();
        String checksum = normalizeChecksum(request.checksum());
        String watermarkJson = normalizeWatermark(request.watermark());
        if (runtimeMapper.commitDatasetVersion(
                projectId,
                versionId,
                request.reportedRowCount(),
                checksum,
                watermarkJson,
                now
        ) != 1) {
            throw invalidState();
        }
        DatasetVersion committed = requireVersion(projectId, versionId);
        audit(committed, "DATASET_VERSION_COMMITTED");
        return DatasetVersionSummary.from(committed);
    }

    private void validatePredecessor(
            UUID projectId,
            UUID datasetId,
            DatasetBatchMode batchMode,
            UUID predecessorVersionId
    ) {
        if (batchMode == DatasetBatchMode.FULL_SNAPSHOT && predecessorVersionId != null) {
            throw new AppException("DATASET_VERSION_PREDECESSOR_INVALID", "Full snapshots cannot declare a predecessor");
        }
        if (batchMode != DatasetBatchMode.UPSERT_DELTA) {
            return;
        }

        DatasetVersion latest = runtimeMapper.findLatestConsumableDatasetVersion(projectId, datasetId).orElse(null);
        if (latest == null) {
            if (predecessorVersionId != null) {
                throw new AppException("DATASET_VERSION_PREDECESSOR_INVALID", "Dataset predecessor is not the latest version");
            }
            return;
        }
        if (!latest.getId().equals(predecessorVersionId)) {
            throw new AppException("DATASET_VERSION_PREDECESSOR_INVALID", "Delta predecessor must be the latest consumable version");
        }
    }

    private String normalizeWatermark(JsonNode watermark) {
        if (watermark == null || watermark.isNull()) {
            return "{}";
        }
        if (!watermark.isObject()) {
            throw new AppException("DATASET_WATERMARK_INVALID", "Dataset watermark must be a JSON object");
        }
        try {
            return objectMapper.writeValueAsString(watermark);
        } catch (JsonProcessingException exception) {
            throw new AppException("DATASET_WATERMARK_INVALID", "Dataset watermark is invalid");
        }
    }

    @Transactional
    public DatasetVersionSummary abort(UUID projectId, UUID versionId) {
        authorization.requirePermission(projectId, ProjectPermission.HYDRATION_RUN);
        requireVersion(projectId, versionId);
        return abortVersion(projectId, versionId);
    }

    private DatasetVersionSummary abortVersion(UUID projectId, UUID versionId) {
        if (runtimeMapper.abortDatasetVersion(projectId, versionId, LocalDateTime.now()) != 1) {
            throw invalidState();
        }
        DatasetVersion aborted = requireVersion(projectId, versionId);
        audit(aborted, "DATASET_VERSION_ABORTED");
        return DatasetVersionSummary.from(aborted);
    }

    @Transactional
    public DatasetVersionSummary abandonCommittedDirectHydration(UUID projectId, UUID versionId) {
        authorization.requirePermission(projectId, ProjectPermission.HYDRATION_RUN);
        DatasetVersion version = requireVersion(projectId, versionId);
        if (version.getStatus() != DatasetVersionStatus.COMMITTED
                || !Integer.valueOf(1).equals(version.getActiveSlot())) {
            throw invalidState();
        }
        LocalDateTime now = LocalDateTime.now();
        if (runtimeMapper.transitionDatasetVersion(
                projectId, versionId, DatasetVersionStatus.COMMITTED,
                DatasetVersionStatus.ABORTED, null, null,
                version.getErrorSummary(), now
        ) != 1) {
            throw invalidState();
        }
        DatasetVersion aborted = requireVersion(projectId, versionId);
        audit(aborted, "DATASET_VERSION_ABORTED");
        return DatasetVersionSummary.from(aborted);
    }

    public List<DatasetVersionSummary> list(UUID projectId, UUID datasetId) {
        authorization.requireAnyPermission(projectId, ProjectPermission.ANALYTICS_READ, ProjectPermission.HYDRATION_RUN);
        requireDataset(projectId, datasetId);
        return runtimeMapper.findDatasetVersions(projectId, datasetId).stream()
                .map(DatasetVersionSummary::from)
                .toList();
    }

    public DatasetVersionSummary get(UUID projectId, UUID versionId) {
        authorization.requireAnyPermission(projectId, ProjectPermission.ANALYTICS_READ, ProjectPermission.HYDRATION_RUN);
        return DatasetVersionSummary.from(requireVersion(projectId, versionId));
    }

    public DatasetVersion requireCommitted(UUID projectId, UUID versionId) {
        DatasetVersion version = requireVersion(projectId, versionId);
        if (version.getStatus() != DatasetVersionStatus.COMMITTED) {
            throw invalidState();
        }
        return version;
    }

    public void markHydrating(UUID projectId, UUID versionId) {
        if (runtimeMapper.transitionDatasetVersion(
                projectId,
                versionId,
                DatasetVersionStatus.COMMITTED,
                DatasetVersionStatus.HYDRATING,
                1,
                null,
                null,
                LocalDateTime.now()
        ) != 1) {
            throw invalidState();
        }
    }

    public DatasetVersion requireHydrating(UUID projectId, UUID versionId) {
        DatasetVersion version = requireVersion(projectId, versionId);
        if (version.getStatus() != DatasetVersionStatus.HYDRATING) {
            throw invalidState();
        }
        return version;
    }

    public void returnToCommitted(UUID projectId, UUID versionId, String errorSummary, LocalDateTime now) {
        if (runtimeMapper.transitionDatasetVersion(
                projectId, versionId, DatasetVersionStatus.HYDRATING, DatasetVersionStatus.COMMITTED,
                1, null, errorSummary, now
        ) != 1) {
            throw invalidState();
        }
    }

    public void markConsumed(UUID projectId, UUID versionId, LocalDateTime now) {
        if (runtimeMapper.transitionDatasetVersion(
                projectId, versionId, DatasetVersionStatus.HYDRATING, DatasetVersionStatus.CONSUMED,
                null, now, null, now
        ) != 1) {
            throw invalidState();
        }
    }

    private DataDataset requireDataset(UUID projectId, UUID datasetId) {
        return integrationMapper.findDataset(projectId, datasetId)
                .orElseThrow(() -> new AppException("DATASET_NOT_FOUND", "Dataset not found"));
    }

    private DatasetVersion requireVersion(UUID projectId, UUID versionId) {
        return runtimeMapper.findDatasetVersion(projectId, versionId)
                .orElseThrow(() -> new AppException("DATASET_VERSION_NOT_FOUND", "Dataset version not found"));
    }

    private void requireLocator(String locatorJson) {
        try {
            JsonNode locator = objectMapper.readTree(locatorJson);
            if (!locator.isObject() || !locator.hasNonNull("table") || locator.path("table").asText().isBlank()) {
                throw new AppException("DATASET_LOCATOR_MISSING", "Dataset must be rediscovered before hydration");
            }
        } catch (JsonProcessingException exception) {
            throw new AppException("DATASET_LOCATOR_MISSING", "Dataset must be rediscovered before hydration");
        }
    }

    private String normalizeChecksum(String checksum) {
        return checksum == null || checksum.isBlank() ? null : checksum.trim();
    }

    private AppException invalidState() {
        return new AppException("DATASET_VERSION_INVALID_STATE", "Dataset version state does not allow this operation");
    }

    private void audit(DatasetVersion version, String eventType) {
        auditEventService.record(
                version.getProjectId(),
                CurrentUserContext.requireUserId(),
                eventType,
                "DATASET_VERSION",
                version.getId().toString(),
                "{\"datasetId\":\"%s\",\"versionNo\":%d}".formatted(version.getDatasetId(), version.getVersionNo())
        );
    }
}
