package com.mgdaas.whartonto.integration.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.integration.adapter.ConnectionTestResult;
import com.mgdaas.whartonto.integration.adapter.DataSourceConfig;
import com.mgdaas.whartonto.integration.adapter.DataSourceConnectorRegistry;
import com.mgdaas.whartonto.integration.adapter.DiscoveredDataset;
import com.mgdaas.whartonto.integration.adapter.DiscoveredField;
import com.mgdaas.whartonto.integration.adapter.DiscoveredSchema;
import com.mgdaas.whartonto.integration.adapter.IntegrationAdapter;
import com.mgdaas.whartonto.integration.api.ConnectionTestResponse;
import com.mgdaas.whartonto.integration.api.CreateDataSourceRequest;
import com.mgdaas.whartonto.integration.api.CreateMappingRequest;
import com.mgdaas.whartonto.integration.api.DataSourceDetail;
import com.mgdaas.whartonto.integration.api.DataSourceSummary;
import com.mgdaas.whartonto.integration.api.DatasetSummary;
import com.mgdaas.whartonto.integration.api.FieldSummary;
import com.mgdaas.whartonto.integration.api.LinkMappingRequest;
import com.mgdaas.whartonto.integration.api.MappingFieldRequest;
import com.mgdaas.whartonto.integration.api.MappingSummary;
import com.mgdaas.whartonto.integration.api.MappingValidationResponse;
import com.mgdaas.whartonto.integration.api.SchemaDiscoveryResponse;
import com.mgdaas.whartonto.integration.api.StrandedMappingSummary;
import com.mgdaas.whartonto.integration.api.TestDataSourceConnectionRequest;
import com.mgdaas.whartonto.integration.api.UpdateDataSourceRequest;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.DataDataset;
import com.mgdaas.whartonto.integration.model.DataField;
import com.mgdaas.whartonto.integration.model.DataSchemaSnapshot;
import com.mgdaas.whartonto.integration.model.DataSource;
import com.mgdaas.whartonto.integration.model.DataSourceType;
import com.mgdaas.whartonto.integration.model.MappingStatus;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.integration.model.OntologyMapping;
import com.mgdaas.whartonto.integration.model.OntologyMappingField;
import com.mgdaas.whartonto.integration.model.SyncMode;
import com.mgdaas.whartonto.integration.secret.DataSourceConfigSplitter;
import com.mgdaas.whartonto.integration.secret.SplitDataSourceConfig;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.model.OntologyLinkType;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class IntegrationService {
    private static final Logger LOGGER = LoggerFactory.getLogger(IntegrationService.class);
    private static final String CONNECTION_TEST_SUCCEEDED = "Connection test succeeded";
    private static final String CONNECTION_TEST_FAILED = "Connection test failed";
    private static final Set<String> DATA_SOURCE_STATUSES = Set.of("ACTIVE", "DISABLED", "ARCHIVED");
    private static final Set<String> MAPPING_FIELD_ROLES = Set.of("PRIMARY_KEY", "PROPERTY", "REFERENCE_KEY", "EVENT_TIMESTAMP");
    private static final Set<String> LINK_MAPPING_DIRECTIONS = Set.of("OUTGOING", "INCOMING");
    private static final String LINK_ORPHAN_POLICY_DEFER = "DEFER";
    private static final int CODE_MAX_LENGTH = 64;
    private static final int NAME_MAX_LENGTH = 128;
    private static final int EXTERNAL_NAME_MAX_LENGTH = 255;
    private static final int RAW_TYPE_MAX_LENGTH = 128;
    private static final int CURRENT_CONFIG_VERSION = 2;

    private final IntegrationMapper integrationMapper;
    private final OntologyMapper ontologyMapper;
    private final ProjectAuthorizationService projectAuthorizationService;
    private final AuditEventService auditEventService;
    private final MappingValidationService mappingValidationService;
    private final DataSourceConnectorRegistry dataSourceConnectorRegistry;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final JsonObjectNormalizer jsonObjectNormalizer;
    private final DataSourceConfigSplitter dataSourceConfigSplitter;
    private final DataSourceSecretService dataSourceSecretService;
    private final SchemaContentFingerprint schemaContentFingerprint;

    public IntegrationService(
            IntegrationMapper integrationMapper,
            OntologyMapper ontologyMapper,
            ProjectAuthorizationService projectAuthorizationService,
            AuditEventService auditEventService,
            MappingValidationService mappingValidationService,
            DataSourceConnectorRegistry dataSourceConnectorRegistry,
            ObjectMapper objectMapper,
            TransactionTemplate transactionTemplate,
            JsonObjectNormalizer jsonObjectNormalizer,
            DataSourceConfigSplitter dataSourceConfigSplitter,
            DataSourceSecretService dataSourceSecretService,
            SchemaContentFingerprint schemaContentFingerprint
    ) {
        this.integrationMapper = integrationMapper;
        this.ontologyMapper = ontologyMapper;
        this.projectAuthorizationService = projectAuthorizationService;
        this.auditEventService = auditEventService;
        this.mappingValidationService = mappingValidationService;
        this.dataSourceConnectorRegistry = dataSourceConnectorRegistry;
        this.objectMapper = objectMapper;
        this.transactionTemplate = transactionTemplate;
        this.jsonObjectNormalizer = jsonObjectNormalizer;
        this.dataSourceConfigSplitter = dataSourceConfigSplitter;
        this.dataSourceSecretService = dataSourceSecretService;
        this.schemaContentFingerprint = schemaContentFingerprint;
    }

    @Transactional
    public DataSourceSummary createDataSource(UUID projectId, CreateDataSourceRequest request) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.INTEGRATION_MANAGE);
        UUID actorId = CurrentUserContext.requireUserId();
        String name = normalizeName(request.name());
        String code = request.code().trim();
        DataSourceType type = parseDataSourceType(request.type());
        String configJson = jsonObjectNormalizer.normalize(
                request.configJson(),
                "INVALID_DATA_SOURCE_CONFIG",
                "Data source config must be a JSON object",
                "Data source config must be valid JSON"
        );
        SplitDataSourceConfig splitConfig = dataSourceConfigSplitter.split(type, configJson);
        integrationMapper.findDataSourceByCode(projectId, code).ifPresent(existing -> {
            throw new AppException("DATA_SOURCE_CODE_EXISTS", "Data source code already exists");
        });
        LocalDateTime now = LocalDateTime.now();
        DataSource dataSource = new DataSource(
                UUID.randomUUID(),
                projectId,
                name,
                code,
                type,
                splitConfig.sanitizedConfigJson(),
                "{}",
                CURRENT_CONFIG_VERSION,
                "ACTIVE",
                actorId,
                now,
                now
        );

        try {
            integrationMapper.insertDataSource(dataSource);
            dataSourceSecretService.replaceSecrets(projectId, dataSource.getId(), splitConfig.secrets());
        } catch (DuplicateKeyException exception) {
            throw new AppException("DATA_SOURCE_CODE_EXISTS", "Data source code already exists");
        }
        auditEventService.record(
                projectId,
                actorId,
                "DATA_SOURCE_CREATED",
                "DATA_SOURCE",
                dataSource.getId().toString(),
                auditPayload(Map.of("code", dataSource.getCode(), "type", type.name()))
        );
        return DataSourceSummary.from(dataSource);
    }

    @Transactional
    public DataSourceSummary updateDataSource(UUID projectId, UUID sourceId, UpdateDataSourceRequest request) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.INTEGRATION_MANAGE);
        UUID actorId = CurrentUserContext.requireUserId();
        DataSource source = requireDataSource(projectId, sourceId);
        String name = request.name() == null ? source.getName() : normalizeName(request.name());
        String status = request.status() == null ? source.getStatus() : normalizeStatus(request.status());
        String configJson = source.getConfigJson();
        if (request.configJson() != null) {
            String normalizedConfigJson = jsonObjectNormalizer.normalize(
                    request.configJson(),
                    "INVALID_DATA_SOURCE_CONFIG",
                    "Data source config must be a JSON object",
                    "Data source config must be valid JSON"
            );
            SplitDataSourceConfig splitConfig = dataSourceConfigSplitter.split(source.getType(), normalizedConfigJson);
            configJson = splitConfig.sanitizedConfigJson();
            source.setConfigVersion(CURRENT_CONFIG_VERSION);
            dataSourceSecretService.replaceSecrets(projectId, sourceId, splitConfig.secrets());
        }

        source.setName(name);
        source.setStatus(status);
        source.setConfigJson(configJson);
        source.setUpdatedAt(LocalDateTime.now());
        int updated = integrationMapper.updateDataSource(source);
        if (updated == 0) {
            throw new AppException("DATA_SOURCE_NOT_FOUND", "Data source not found");
        }
        auditEventService.record(
                projectId,
                actorId,
                "DATA_SOURCE_UPDATED",
                "DATA_SOURCE",
                sourceId.toString(),
                auditPayload(Map.of("status", status))
        );
        return DataSourceSummary.from(requireDataSource(projectId, sourceId));
    }

    @Transactional
    public void deleteDataSource(UUID projectId, UUID sourceId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.INTEGRATION_MANAGE);
        UUID actorId = CurrentUserContext.requireUserId();
        requireDataSource(projectId, sourceId);
        int deleted = integrationMapper.deleteDataSource(projectId, sourceId);
        if (deleted == 0) {
            throw new AppException("DATA_SOURCE_NOT_FOUND", "Data source not found");
        }
        auditEventService.record(projectId, actorId, "DATA_SOURCE_DELETED", "DATA_SOURCE", sourceId.toString(), "{}");
    }

    public List<DataSourceSummary> listDataSources(UUID projectId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.INTEGRATION_READ);
        return integrationMapper.findDataSources(projectId).stream()
                .map(DataSourceSummary::from)
                .toList();
    }

    public DataSourceDetail getDataSource(UUID projectId, UUID sourceId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.INTEGRATION_READ);
        DataSource source = requireDataSource(projectId, sourceId);
        return new DataSourceDetail(
                source.getId(),
                source.getProjectId(),
                source.getName(),
                source.getCode(),
                source.getType(),
                source.getStatus(),
                source.getConfigVersion(),
                readSanitizedConfig(source.getConfigJson()),
                source.getCreatedAt(),
                source.getUpdatedAt()
        );
    }

    private Map<String, Object> readSanitizedConfig(String configJson) {
        if (configJson == null || configJson.isBlank()) {
            return Map.of();
        }
        try {
            JsonNode node = objectMapper.readTree(configJson);
            if (!node.isObject()) {
                return Map.of();
            }
            // Defense in depth: never expose sensitive keys even if a stored row still holds them
            // (legacy config versions, migration windows, or keys the write-side splitter missed).
            return objectMapper.convertValue(
                    filterSensitiveConfig(node),
                    new TypeReference<Map<String, Object>>() { }
            );
        } catch (JsonProcessingException | IllegalArgumentException ignored) {
            return Map.of();
        }
    }

    private JsonNode filterSensitiveConfig(JsonNode node) {
        if (node == null || node.isNull()) {
            return node;
        }
        if (node.isObject()) {
            ObjectNode filtered = objectMapper.createObjectNode();
            node.properties().forEach(entry -> {
                if (!DataSourceConfigSplitter.isSensitiveKey(entry.getKey())) {
                    filtered.set(entry.getKey(), filterSensitiveConfig(entry.getValue()));
                }
            });
            return filtered;
        }
        if (node.isArray()) {
            ArrayNode filtered = objectMapper.createArrayNode();
            node.forEach(item -> filtered.add(filterSensitiveConfig(item)));
            return filtered;
        }
        return node;
    }

    @Transactional
    public ConnectionTestResponse testConnection(UUID projectId, TestDataSourceConnectionRequest request) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.INTEGRATION_MANAGE);
        UUID actorId = CurrentUserContext.requireUserId();
        DataSourceType type = parseDataSourceType(request.type());
        String configJson = jsonObjectNormalizer.normalize(
                request.configJson(),
                "INVALID_DATA_SOURCE_CONFIG",
                "Data source config must be a JSON object",
                "Data source config must be valid JSON"
        );
        boolean successful = runConnectionTest(
                projectId,
                null,
                new DataSourceConfig(type, configJson, "{}")
        );
        auditEventService.record(
                projectId,
                actorId,
                "DATA_SOURCE_CONNECTION_TESTED",
                "DATA_SOURCE_CONFIG",
                null,
                auditPayload(Map.of("success", successful, "type", type.name()))
        );
        return new ConnectionTestResponse(successful, successful ? CONNECTION_TEST_SUCCEEDED : CONNECTION_TEST_FAILED);
    }

    @Transactional
    public ConnectionTestResponse testConnection(UUID projectId, UUID sourceId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.INTEGRATION_MANAGE);
        UUID actorId = CurrentUserContext.requireUserId();
        DataSource source = requireDataSource(projectId, sourceId);
        boolean successful = runConnectionTest(
                projectId,
                sourceId,
                new DataSourceConfig(
                        source.getType(),
                        dataSourceSecretService.reconstructConfig(source),
                        source.getExternalRefJson()
                )
        );
        auditEventService.record(
                projectId,
                actorId,
                "DATA_SOURCE_CONNECTION_TESTED",
                "DATA_SOURCE",
                sourceId.toString(),
                auditPayload(Map.of("success", successful))
        );
        return new ConnectionTestResponse(successful, successful ? CONNECTION_TEST_SUCCEEDED : CONNECTION_TEST_FAILED);
    }

    private boolean runConnectionTest(UUID projectId, UUID sourceId, DataSourceConfig config) {
        IntegrationAdapter adapter = dataSourceConnectorRegistry.require(config);
        try {
            ConnectionTestResult result = adapter.testConnection(config);
            return result != null && result.isSuccessful();
        } catch (RuntimeException exception) {
            LOGGER.warn(
                    "Data source connection test failed. projectId={}, sourceId={}, type={}, exceptionType={}",
                    projectId,
                    sourceId,
                    config.getType(),
                    exception.getClass().getName()
            );
            return false;
        }
    }

    public SchemaDiscoveryResponse discoverSchema(UUID projectId, UUID sourceId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.INTEGRATION_MANAGE);
        UUID actorId = CurrentUserContext.requireUserId();
        DataSource source = requireDataSource(projectId, sourceId);
        DataSourceConfig config = new DataSourceConfig(
                source.getType(),
                dataSourceSecretService.reconstructConfig(source),
                source.getExternalRefJson()
        );
        IntegrationAdapter adapter = dataSourceConnectorRegistry.require(config);
        DiscoveredSchema discovered;
        try {
            discovered = adapter.discoverSchema(config);
        } catch (RuntimeException exception) {
            LOGGER.warn(
                    "Schema discovery failed. projectId={}, sourceId={}, type={}, exceptionType={}",
                    projectId,
                    sourceId,
                    source.getType(),
                    exception.getClass().getName()
            );
            throw new AppException("SCHEMA_DISCOVERY_FAILED", "Schema discovery failed");
        }

        DiscoveredSchema safeDiscovered = normalizeDiscoveredSchema(discovered);
        return Objects.requireNonNull(transactionTemplate.execute(status ->
                persistSchemaDiscovery(projectId, sourceId, actorId, safeDiscovered)
        ));
    }

    private SchemaDiscoveryResponse persistSchemaDiscovery(
            UUID projectId,
            UUID sourceId,
            UUID actorId,
            DiscoveredSchema safeDiscovered
    ) {
        LocalDateTime now = LocalDateTime.now();
        List<DatasetPersistencePlan> plans = planDiscoveredDatasets(projectId, sourceId, safeDiscovered.getDatasets());
        boolean anyChange = plans.stream().anyMatch(DatasetPersistencePlan::changed);
        UUID snapshotId = null;
        if (anyChange) {
            DataSchemaSnapshot snapshot = new DataSchemaSnapshot(
                    UUID.randomUUID(),
                    projectId,
                    sourceId,
                    toJson(safeDiscovered),
                    actorId,
                    now
            );
            integrationMapper.insertSchemaSnapshot(snapshot);
            snapshotId = snapshot.getId();
        }
        List<DatasetSummary> datasets = new ArrayList<>();
        for (DatasetPersistencePlan plan : plans) {
            datasets.add(persistDiscoveredDataset(projectId, snapshotId, plan, now));
        }
        List<StrandedMappingSummary> stranded = findStrandedMappings(projectId);
        // Map.of 不接受 null 值, 无变化时 snapshotId 为 null, 必须用 HashMap
        Map<String, Object> payload = new HashMap<>();
        payload.put("snapshotId", snapshotId == null ? null : snapshotId.toString());
        payload.put("datasetCount", datasets.size());
        payload.put("strandedMappingCount", stranded.size());
        payload.put("changedDatasetCount", plans.stream().filter(DatasetPersistencePlan::changed).count());
        if (!anyChange) {
            payload.put("unchanged", true);
        }
        auditEventService.record(
                projectId,
                actorId,
                "DATA_SCHEMA_DISCOVERED",
                "DATA_SOURCE",
                sourceId.toString(),
                auditPayload(payload)
        );
        return new SchemaDiscoveryResponse(snapshotId, datasets, stranded);
    }

    private List<DatasetPersistencePlan> planDiscoveredDatasets(
            UUID projectId,
            UUID sourceId,
            List<DiscoveredDataset> discoveredDatasets
    ) {
        LocalDateTime now = LocalDateTime.now();
        List<DatasetPersistencePlan> plans = new ArrayList<>();
        for (DiscoveredDataset discoveredDataset : nullToEmptyDatasets(discoveredDatasets)) {
            String code = requiredDiscoveredValue(discoveredDataset.getCode(), "dataset code");
            Optional<DataDataset> existingDataset = integrationMapper.findDatasetBySourceAndCode(projectId, sourceId, code);
            boolean changed = datasetSchemaChanged(projectId, existingDataset.orElse(null), discoveredDataset);
            DataDataset dataset = existingDataset.orElseGet(() -> new DataDataset(
                    UUID.randomUUID(),
                    projectId,
                    sourceId,
                    null,
                    code,
                    code,
                    "TABLE",
                    code,
                    SyncMode.FULL_REFRESH,
                    now,
                    now
            ));
            plans.add(new DatasetPersistencePlan(dataset, discoveredDataset, changed, existingDataset.isEmpty()));
        }
        return plans;
    }

    /**
     * 内容指纹比对: 数据集不存在或无快照指向视为变化(等价首发现/修复指向);
     * 否则与当前快照已持久化字段做规范化指纹比对。
     */
    private boolean datasetSchemaChanged(UUID projectId, DataDataset existing, DiscoveredDataset discovered) {
        if (existing == null || existing.getSchemaSnapshotId() == null) {
            return true;
        }
        List<DataField> currentFields = integrationMapper.findFieldsBySchemaSnapshot(
                projectId,
                existing.getId(),
                existing.getSchemaSnapshotId()
        );
        return !schemaContentFingerprint.ofDiscovered(discovered)
                .equals(schemaContentFingerprint.ofPersisted(existing, currentFields));
    }

    private record DatasetPersistencePlan(
            DataDataset dataset,
            DiscoveredDataset discovered,
            boolean changed,
            boolean newRow
    ) {
    }

    /**
     * WHONTO-94: 找出挂在过期快照上的既有映射(DRAFT 与 ACTIVE)。
     * 重复 discover 后新快照重铸全部字段 ID,这些映射的引用与数据集当前快照脱节:
     * DRAFT 应作废重建,ACTIVE 应走 shadow draft 重基,激活会被 MAPPING_SCHEMA_OUTDATED 拦截。
     */
    private List<StrandedMappingSummary> findStrandedMappings(UUID projectId) {
        List<DataDataset> datasets = integrationMapper.findDatasets(projectId);
        Map<UUID, UUID> currentSnapshotByDataset = new HashMap<>();
        for (DataDataset dataset : datasets) {
            if (dataset.getSchemaSnapshotId() != null) {
                currentSnapshotByDataset.put(dataset.getId(), dataset.getSchemaSnapshotId());
            }
        }
        List<StrandedMappingSummary> stranded = new ArrayList<>();
        for (OntologyMapping mapping : integrationMapper.findOntologyMappings(projectId)) {
            if (mapping.getDatasetId() == null || mapping.getSchemaSnapshotId() == null) {
                continue;
            }
            UUID current = currentSnapshotByDataset.get(mapping.getDatasetId());
            if (current != null && !current.equals(mapping.getSchemaSnapshotId())) {
                stranded.add(new StrandedMappingSummary(
                        mapping.getId(),
                        mapping.getName(),
                        mapping.getStatus().name(),
                        mapping.getDatasetId(),
                        mapping.getSchemaSnapshotId(),
                        current
                ));
            }
        }
        return stranded;
    }

    public List<DatasetSummary> listDatasets(UUID projectId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.INTEGRATION_READ);
        return integrationMapper.findDatasets(projectId).stream()
                .map(DatasetSummary::from)
                .toList();
    }

    public List<FieldSummary> listFields(UUID projectId, UUID datasetId) {
        return listFields(projectId, datasetId, null);
    }

    public List<FieldSummary> listFields(UUID projectId, UUID datasetId, UUID schemaSnapshotId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.INTEGRATION_READ);
        integrationMapper.findDataset(projectId, datasetId)
                .orElseThrow(() -> new AppException("DATASET_NOT_FOUND", "Dataset not found"));
        List<DataField> fields = schemaSnapshotId == null
                ? integrationMapper.findFields(projectId, datasetId)
                : integrationMapper.findFieldsBySchemaSnapshot(projectId, datasetId, schemaSnapshotId);
        return fields.stream()
                .map(FieldSummary::from)
                .toList();
    }

    public List<MappingSummary> listMappings(UUID projectId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.INTEGRATION_READ);
        return integrationMapper.findOntologyMappings(projectId).stream()
                .map(mapping -> mappingSummary(projectId, mapping))
                .toList();
    }

    @Transactional
    public MappingSummary createMapping(UUID projectId, CreateMappingRequest request) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.MAPPING_EDIT);
        UUID actorId = CurrentUserContext.requireUserId();
        validateDatasetMappingRequest(request);
        DataDataset dataset = requireDataset(projectId, request.datasetId());
        DataSchemaSnapshot snapshot = requireSchemaSnapshot(projectId, request.schemaSnapshotId());
        if (!dataset.getSchemaSnapshotId().equals(snapshot.getId()) || !dataset.getDataSourceId().equals(snapshot.getDataSourceId())) {
            throw new AppException("MAPPING_REFERENCE_INVALID", "Mapping dataset must belong to the schema snapshot");
        }
        OntologyObjectType objectType = ontologyMapper.findObjectType(projectId, request.objectTypeId())
                .orElseThrow(() -> new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found"));
        LocalDateTime now = LocalDateTime.now();
        OntologyMapping mapping = new OntologyMapping(
                UUID.randomUUID(),
                projectId,
                dataset.getId(),
                objectType.getId(),
                normalizeMappingName(request.name()),
                MappingStatus.DRAFT,
                snapshot.getId(),
                actorId,
                now,
                now
        );
        configureMappingPolicies(projectId, dataset, snapshot, request, mapping);
        List<OntologyMappingField> fields = mappingFieldsFromRequest(
                projectId,
                mapping.getId(),
                dataset.getId(),
                snapshot.getId(),
                objectType.getId(),
                request.fields(),
                now
        );
        List<OntologyLinkMapping> linkMappings = linkMappingsFromRequest(
                projectId,
                mapping,
                request.linkMappings(),
                now
        );
        integrationMapper.insertOntologyMapping(mapping);
        for (OntologyMappingField field : fields) {
            integrationMapper.insertOntologyMappingField(field);
        }
        for (OntologyLinkMapping linkMapping : linkMappings) {
            integrationMapper.insertOntologyLinkMapping(linkMapping);
        }
        auditEventService.record(
                projectId,
                actorId,
                "ONTOLOGY_MAPPING_CREATED",
                "ONTOLOGY_MAPPING",
                mapping.getId().toString(),
                auditPayload(Map.of(
                        "datasetId", dataset.getId().toString(),
                        "objectTypeId", objectType.getId().toString(),
                        "linkMappingCount", linkMappings.size()
                ))
        );
        return MappingSummary.from(mapping, fields, linkMappings);
    }

    @Transactional
    public MappingSummary updateMapping(UUID projectId, UUID mappingId, CreateMappingRequest request) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.MAPPING_EDIT);
        UUID actorId = CurrentUserContext.requireUserId();
        OntologyMapping mapping = integrationMapper.lockOntologyMapping(projectId, mappingId)
                .orElseThrow(() -> new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found"));
        if (mapping.getStatus() != MappingStatus.DRAFT) {
            throw new AppException("MAPPING_STATUS_INVALID", "Only DRAFT mappings can be updated directly");
        }
        validateDatasetMappingRequest(request);

        DataDataset dataset = requireDataset(projectId, request.datasetId());
        DataSchemaSnapshot snapshot = requireSchemaSnapshot(projectId, request.schemaSnapshotId());
        if (!dataset.getSchemaSnapshotId().equals(snapshot.getId())
                || !dataset.getDataSourceId().equals(snapshot.getDataSourceId())) {
            throw new AppException("MAPPING_REFERENCE_INVALID", "Mapping dataset must belong to the schema snapshot");
        }
        OntologyObjectType objectType = ontologyMapper.findObjectType(projectId, request.objectTypeId())
                .orElseThrow(() -> new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found"));
        LocalDateTime now = LocalDateTime.now();

        mapping.setDatasetId(dataset.getId());
        mapping.setObjectTypeId(objectType.getId());
        mapping.setName(normalizeMappingName(request.name()));
        mapping.setSchemaSnapshotId(snapshot.getId());
        mapping.setUpdatedAt(now);
        configureMappingPolicies(projectId, dataset, snapshot, request, mapping);
        List<OntologyMappingField> fields = mappingFieldsFromRequest(
                projectId,
                mappingId,
                dataset.getId(),
                snapshot.getId(),
                objectType.getId(),
                request.fields(),
                now
        );
        List<OntologyLinkMapping> links = linkMappingsFromRequest(projectId, mapping, request.linkMappings(), now);

        if (integrationMapper.updateOntologyMappingDefinition(mapping) != 1) {
            throw new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found");
        }
        integrationMapper.deleteOntologyMappingFields(projectId, mappingId);
        for (OntologyLinkMapping existing : integrationMapper.findOntologyLinkMappings(projectId, mappingId)) {
            integrationMapper.deleteOntologyLinkMapping(projectId, existing.getId());
        }
        for (OntologyMappingField field : fields) {
            integrationMapper.insertOntologyMappingField(field);
        }
        for (OntologyLinkMapping link : links) {
            integrationMapper.insertOntologyLinkMapping(link);
        }
        auditEventService.record(
                projectId,
                actorId,
                "ONTOLOGY_MAPPING_UPDATED",
                "ONTOLOGY_MAPPING",
                mappingId.toString(),
                auditPayload(Map.of(
                        "datasetId", dataset.getId().toString(),
                        "objectTypeId", objectType.getId().toString(),
                        "fieldCount", fields.size(),
                        "linkMappingCount", links.size()
                ))
        );
        return MappingSummary.from(mapping, fields, links);
    }

    private void configureMappingPolicies(
            UUID projectId,
            DataDataset dataset,
            DataSchemaSnapshot snapshot,
            CreateMappingRequest request,
            OntologyMapping mapping
    ) {
        String missingRowPolicy = normalizeMappingPolicy(
                request.missingRowPolicy(), "RETAIN", "missing row policy", "RETAIN", "DELETE_CONTRIBUTION"
        );
        String conflictPolicy = normalizeMappingPolicy(
                request.conflictPolicy(), "PRIORITY", "conflict policy", "PRIORITY", "REJECT"
        );
        int sourcePriority = request.sourcePriority() == null ? 0 : request.sourcePriority();
        if (sourcePriority < -100000 || sourcePriority > 100000) {
            throw new AppException("INVALID_MAPPING_REQUEST", "Source priority must be between -100000 and 100000");
        }
        UUID operationFieldId = request.operationFieldId();
        if (operationFieldId != null) {
            DataField operationField = integrationMapper.findField(projectId, operationFieldId)
                    .orElseThrow(() -> new AppException("DATA_FIELD_NOT_FOUND", "Data field not found"));
            if (!dataset.getId().equals(operationField.getDatasetId())
                    || !snapshot.getId().equals(operationField.getSchemaSnapshotId())) {
                throw new AppException("MAPPING_REFERENCE_INVALID", "Operation field must belong to the mapping dataset version");
            }
            if (request.fields().stream().anyMatch(field -> operationFieldId.equals(field.sourceFieldId()))) {
                throw new AppException("INVALID_MAPPING_REQUEST", "Operation field cannot also map an ontology property");
            }
            if (request.linkMappings() != null
                    && request.linkMappings().stream().anyMatch(link -> operationFieldId.equals(link.sourceFieldId()))) {
                throw new AppException("INVALID_MAPPING_REQUEST", "Operation field cannot also map a relationship");
            }
        }
        mapping.setOperationFieldId(operationFieldId);
        mapping.setMissingRowPolicy(missingRowPolicy);
        mapping.setSourcePriority(sourcePriority);
        mapping.setConflictPolicy(conflictPolicy);
    }

    private String normalizeMappingPolicy(
            String value,
            String defaultValue,
            String label,
            String... supported
    ) {
        String normalized = value == null || value.isBlank() ? defaultValue : value.trim().toUpperCase(Locale.ROOT);
        if (Arrays.stream(supported).noneMatch(normalized::equals)) {
            throw new AppException("INVALID_MAPPING_REQUEST", "Unsupported " + label + ": " + value);
        }
        return normalized;
    }

    private void validateDatasetMappingRequest(CreateMappingRequest request) {
        if (request.datasetId() == null || request.schemaSnapshotId() == null) {
            throw new AppException("INVALID_MAPPING_REQUEST", "Dataset schema mapping requires datasetId and schemaSnapshotId");
        }
        if (request.fields() == null || request.fields().isEmpty()
                || request.fields().stream().anyMatch(field -> field.sourceFieldId() == null)) {
            throw new AppException("INVALID_MAPPING_REQUEST", "Dataset schema mapping fields require sourceFieldId");
        }
    }

    public MappingSummary getMapping(UUID projectId, UUID mappingId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.INTEGRATION_READ);
        OntologyMapping mapping = requireMapping(projectId, mappingId);
        return mappingSummary(projectId, mapping);
    }

    public MappingValidationResponse validateMapping(UUID projectId, UUID mappingId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.INTEGRATION_READ);
        OntologyMapping mapping = requireMapping(projectId, mappingId);
        return mappingValidationService.validate(
                projectId,
                mapping,
                integrationMapper.findOntologyMappingFields(projectId, mappingId),
                integrationMapper.findOntologyLinkMappings(projectId, mappingId)
        );
    }

    @Transactional
    public MappingSummary activateMapping(UUID projectId, UUID mappingId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.MAPPING_EDIT);
        UUID actorId = CurrentUserContext.requireUserId();
        OntologyMapping mapping = requireMapping(projectId, mappingId);
        if (mapping.getStatus() == MappingStatus.ARCHIVED) {
            throw new AppException("MAPPING_STATUS_INVALID", "Archived mapping cannot be activated");
        }
        ontologyMapper.lockObjectType(projectId, mapping.getObjectTypeId());
        List<OntologyMappingField> fields = integrationMapper.findOntologyMappingFields(projectId, mappingId);
        List<OntologyLinkMapping> linkMappings = integrationMapper.findOntologyLinkMappings(projectId, mappingId);
        if (mapping.getStatus() == MappingStatus.ACTIVE) {
            return MappingSummary.from(mapping, fields, linkMappings);
        }
        requireMappingSnapshotCurrent(projectId, mapping);
        MappingValidationResponse validation = mappingValidationService.validate(projectId, mapping, fields, linkMappings);
        if (!validation.valid()) {
            throw new AppException("MAPPING_VALIDATION_FAILED", "Mapping validation failed");
        }
        LocalDateTime now = LocalDateTime.now();
        int updated = integrationMapper.updateOntologyMappingStatusIfCurrent(
                projectId,
                mappingId,
                MappingStatus.ACTIVE,
                MappingStatus.DRAFT,
                now
        );
        if (updated == 0) {
            OntologyMapping latestMapping = requireMapping(projectId, mappingId);
            List<OntologyMappingField> latestFields = integrationMapper.findOntologyMappingFields(projectId, mappingId);
            List<OntologyLinkMapping> latestLinkMappings = integrationMapper.findOntologyLinkMappings(projectId, mappingId);
            if (latestMapping.getStatus() == MappingStatus.ACTIVE) {
                return MappingSummary.from(latestMapping, latestFields, latestLinkMappings);
            }
            if (latestMapping.getStatus() == MappingStatus.ARCHIVED) {
                throw new AppException("MAPPING_STATUS_INVALID", "Archived mapping cannot be activated");
            }
            throw new AppException("MAPPING_STATUS_INVALID", "Mapping cannot be activated from status: " + latestMapping.getStatus());
        }
        mapping.setStatus(MappingStatus.ACTIVE);
        mapping.setUpdatedAt(now);
        auditEventService.record(
                projectId,
                actorId,
                "ONTOLOGY_MAPPING_ACTIVATED",
                "ONTOLOGY_MAPPING",
                mappingId.toString(),
                auditPayload(Map.of(
                        "status", MappingStatus.ACTIVE.name(),
                        "linkMappingCount", linkMappings.size()
                ))
        );
        return MappingSummary.from(mapping, fields, linkMappings);
    }

    @Transactional
    public MappingSummary archiveMapping(UUID projectId, UUID mappingId) {
        projectAuthorizationService.requirePermission(projectId, ProjectPermission.MAPPING_EDIT);
        UUID actorId = CurrentUserContext.requireUserId();
        OntologyMapping mapping = integrationMapper.lockOntologyMapping(projectId, mappingId)
                .orElseThrow(() -> new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found"));
        List<OntologyMappingField> fields = integrationMapper.findOntologyMappingFields(projectId, mappingId);
        List<OntologyLinkMapping> linkMappings = integrationMapper.findOntologyLinkMappings(projectId, mappingId);
        if (mapping.getStatus() == MappingStatus.ARCHIVED) {
            return MappingSummary.from(mapping, fields, linkMappings);
        }
        if (integrationMapper.countActiveFunnelRunsByMapping(projectId, mappingId) > 0) {
            throw new AppException(
                    "MAPPING_UPDATE_ACTIVE_RUN",
                    "Mapping cannot be archived while a hydration run is active"
            );
        }
        LocalDateTime now = LocalDateTime.now();
        int updated = integrationMapper.updateOntologyMappingStatus(projectId, mappingId, MappingStatus.ARCHIVED, now);
        if (updated == 0) {
            throw new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found");
        }
        mapping.setStatus(MappingStatus.ARCHIVED);
        mapping.setUpdatedAt(now);
        auditEventService.record(
                projectId,
                actorId,
                "ONTOLOGY_MAPPING_ARCHIVED",
                "ONTOLOGY_MAPPING",
                mappingId.toString(),
                auditPayload(Map.of("status", MappingStatus.ARCHIVED.name()))
        );
        return MappingSummary.from(mapping, fields, linkMappings);
    }

    private DataSource requireDataSource(UUID projectId, UUID sourceId) {
        return integrationMapper.findDataSource(projectId, sourceId)
                .orElseThrow(() -> new AppException("DATA_SOURCE_NOT_FOUND", "Data source not found"));
    }

    private DataDataset requireDataset(UUID projectId, UUID datasetId) {
        return integrationMapper.findDataset(projectId, datasetId)
                .orElseThrow(() -> new AppException("DATASET_NOT_FOUND", "Dataset not found"));
    }

    private DataSchemaSnapshot requireSchemaSnapshot(UUID projectId, UUID snapshotId) {
        return integrationMapper.findSchemaSnapshot(projectId, snapshotId)
                .orElseThrow(() -> new AppException("DATA_SCHEMA_SNAPSHOT_NOT_FOUND", "Schema snapshot not found"));
    }

    private OntologyMapping requireMapping(UUID projectId, UUID mappingId) {
        return integrationMapper.findOntologyMapping(projectId, mappingId)
                .orElseThrow(() -> new AppException("ONTOLOGY_MAPPING_NOT_FOUND", "Ontology mapping not found"));
    }

    /**
     * WHONTO-94 激活守卫: 数据集 schema 快照前进后(重复 discover),挂在旧快照上的映射
     * 字段引用仍指向旧快照字段行,结构上"完整"但与数据集当前版本脱节。控制台详情按
     * 当前快照解析会显示"不映射",水合也只会 FUNNEL_SCHEMA_MISMATCH。这里在激活时
     * 显式拦截,提示重建草稿或走 shadow draft 重基,而不是放任静默漂移。
     */
    private void requireMappingSnapshotCurrent(UUID projectId, OntologyMapping mapping) {
        if (mapping.getDatasetId() == null || mapping.getSchemaSnapshotId() == null) {
            return;
        }
        DataDataset dataset = integrationMapper.findDataset(projectId, mapping.getDatasetId()).orElse(null);
        if (dataset == null || dataset.getSchemaSnapshotId() == null) {
            return;
        }
        if (!mapping.getSchemaSnapshotId().equals(dataset.getSchemaSnapshotId())) {
            throw new AppException(
                    "MAPPING_SCHEMA_OUTDATED",
                    "Dataset schema has changed since this mapping was created; rebuild the DRAFT "
                            + "or rebase the ACTIVE mapping onto the current schema snapshot"
            );
        }
    }

    private MappingSummary mappingSummary(UUID projectId, OntologyMapping mapping) {
        return MappingSummary.from(
                mapping,
                integrationMapper.findOntologyMappingFields(projectId, mapping.getId()),
                integrationMapper.findOntologyLinkMappings(projectId, mapping.getId()),
                integrationMapper.findOntologyMappingDraft(projectId, mapping.getId()).isPresent()
        );
    }

    private List<OntologyMappingField> mappingFieldsFromRequest(
            UUID projectId,
            UUID mappingId,
            UUID datasetId,
            UUID schemaSnapshotId,
            UUID objectTypeId,
            List<MappingFieldRequest> requests,
            LocalDateTime now
    ) {
        Set<UUID> targetPropertyIds = new HashSet<>();
        return requests.stream()
                .map(request -> {
                    DataField sourceField = integrationMapper.findField(projectId, request.sourceFieldId())
                            .orElseThrow(() -> new AppException("DATA_FIELD_NOT_FOUND", "Data field not found"));
                    if (!datasetId.equals(sourceField.getDatasetId()) || !schemaSnapshotId.equals(sourceField.getSchemaSnapshotId())) {
                        throw new AppException("DATA_FIELD_NOT_FOUND", "Data field not found");
                    }
                    OntologyProperty targetProperty = ontologyMapper.findProperty(projectId, request.targetPropertyId())
                            .orElseThrow(() -> new AppException("ONTOLOGY_PROPERTY_NOT_FOUND", "Property not found"));
                    if (!objectTypeId.equals(targetProperty.getObjectTypeId())) {
                        throw new AppException("ONTOLOGY_PROPERTY_NOT_FOUND", "Property not found");
                    }
                    if (!targetPropertyIds.add(targetProperty.getId())) {
                        throw new AppException("MAPPING_VALIDATION_FAILED", "Mapping validation failed");
                    }
                    return new OntologyMappingField(
                            UUID.randomUUID(),
                            projectId,
                            mappingId,
                            sourceField.getId(),
                            targetProperty.getId(),
                            normalizeMappingFieldRole(request.fieldRole()),
                            normalizeTransformExpression(request.transformExpression()),
                            now
                    );
                })
                .toList();
    }

    private List<OntologyLinkMapping> linkMappingsFromRequest(
            UUID projectId,
            OntologyMapping mapping,
            List<LinkMappingRequest> requests,
            LocalDateTime now
    ) {
        if (requests == null || requests.isEmpty()) {
            return List.of();
        }
        Set<String> uniqueMappings = new HashSet<>();
        return requests.stream()
                .map(request -> {
                    String direction = normalizeLinkDirection(request.direction());
                    String orphanPolicy = normalizeOrphanPolicy(request.orphanPolicy());
                    DataField sourceField = integrationMapper.findField(projectId, request.sourceFieldId())
                            .orElseThrow(() -> new AppException("MAPPING_REFERENCE_INVALID", "Link source field not found"));
                    if (!Objects.equals(mapping.getDatasetId(), sourceField.getDatasetId())
                            || !Objects.equals(mapping.getSchemaSnapshotId(), sourceField.getSchemaSnapshotId())) {
                        throw new AppException("MAPPING_REFERENCE_INVALID", "Link source field must belong to the mapping dataset version");
                    }
                    OntologyLinkType linkType = ontologyMapper.findLinkType(projectId, request.linkTypeId())
                            .orElseThrow(() -> new AppException("MAPPING_REFERENCE_INVALID", "Link type not found"));
                    UUID referencedObjectTypeId = referencedObjectType(mapping.getObjectTypeId(), linkType, direction);
                    OntologyObjectType referencedObjectType = ontologyMapper.findObjectType(projectId, referencedObjectTypeId)
                            .orElseThrow(() -> new AppException("MAPPING_REFERENCE_INVALID", "Referenced object type not found"));
                    if (referencedObjectType.getPrimaryKeyProperty() == null || referencedObjectType.getPrimaryKeyProperty().isBlank()) {
                        throw new AppException("MAPPING_REFERENCE_INVALID", "Referenced object type has no identity property");
                    }
                    OntologyProperty identityProperty = ontologyMapper.findPropertyByCode(
                                    referencedObjectTypeId,
                                    referencedObjectType.getPrimaryKeyProperty()
                            )
                            .orElseThrow(() -> new AppException("MAPPING_REFERENCE_INVALID", "Referenced identity property not found"));
                    String uniqueKey = request.linkTypeId() + ":" + sourceField.getId() + ":" + direction;
                    if (!uniqueMappings.add(uniqueKey)) {
                        throw new AppException("MAPPING_VALIDATION_FAILED", "Duplicate link mapping");
                    }
                    OntologyLinkMapping linkMapping = new OntologyLinkMapping();
                    linkMapping.setId(UUID.randomUUID());
                    linkMapping.setProjectId(projectId);
                    linkMapping.setMappingId(mapping.getId());
                    linkMapping.setLinkTypeId(linkType.getId());
                    linkMapping.setSourceFieldId(sourceField.getId());
                    linkMapping.setDirection(direction);
                    linkMapping.setReferencedObjectTypeId(referencedObjectTypeId);
                    linkMapping.setReferencedIdentityPropertyId(identityProperty.getId());
                    linkMapping.setOrphanPolicy(orphanPolicy);
                    linkMapping.setCreatedAt(now);
                    return linkMapping;
                })
                .toList();
    }

    private UUID referencedObjectType(UUID mappingObjectTypeId, OntologyLinkType linkType, String direction) {
        return switch (normalizeLinkDirection(direction)) {
            case "OUTGOING" -> {
                if (!mappingObjectTypeId.equals(linkType.getSourceObjectTypeId())) {
                    throw new AppException("MAPPING_REFERENCE_INVALID", "Mapping object type is not the Link Type source endpoint");
                }
                yield linkType.getTargetObjectTypeId();
            }
            case "INCOMING" -> {
                if (!mappingObjectTypeId.equals(linkType.getTargetObjectTypeId())) {
                    throw new AppException("MAPPING_REFERENCE_INVALID", "Mapping object type is not the Link Type target endpoint");
                }
                yield linkType.getSourceObjectTypeId();
            }
            default -> throw new IllegalStateException("Unexpected link direction");
        };
    }

    private String normalizeLinkDirection(String value) {
        String direction = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
        if (!LINK_MAPPING_DIRECTIONS.contains(direction)) {
            throw new AppException("INVALID_MAPPING_REQUEST", "Unsupported link mapping direction: " + value);
        }
        return direction;
    }

    private String normalizeOrphanPolicy(String value) {
        String policy = value == null || value.isBlank()
                ? LINK_ORPHAN_POLICY_DEFER
                : value.trim().toUpperCase(Locale.ROOT);
        if (!LINK_ORPHAN_POLICY_DEFER.equals(policy)) {
            throw new AppException("INVALID_MAPPING_REQUEST", "Unsupported link orphan policy: " + value);
        }
        return policy;
    }

    private DatasetSummary persistDiscoveredDataset(
            UUID projectId,
            UUID snapshotId,
            DatasetPersistencePlan plan,
            LocalDateTime now
    ) {
        DataDataset dataset = plan.dataset();
        DiscoveredDataset discoveredDataset = plan.discovered();
        String code = requiredDiscoveredValue(discoveredDataset.getCode(), "dataset code");
        if (plan.changed()) {
            dataset.setSchemaSnapshotId(snapshotId);
        }
        dataset.setCode(code);
        dataset.setName(defaultIfBlank(discoveredDataset.getName(), code));
        dataset.setDatasetType(defaultIfBlank(discoveredDataset.getDatasetType(), "TABLE"));
        dataset.setExternalName(defaultIfBlank(discoveredDataset.getExternalName(), code));
        dataset.setLocatorJson(defaultIfBlank(discoveredDataset.getLocatorJson(), "{}"));
        dataset.setSyncMode(SyncMode.FULL_REFRESH);
        dataset.setUpdatedAt(now);
        if (plan.newRow()) {
            integrationMapper.insertDataset(dataset);
        } else {
            integrationMapper.updateDataset(dataset);
        }

        if (plan.changed()) {
            for (DiscoveredField discoveredField : nullToEmptyFields(discoveredDataset.getFields())) {
                String fieldCode = requiredDiscoveredValue(discoveredField.getCode(), "field code");
                integrationMapper.insertField(new DataField(
                        UUID.randomUUID(),
                        projectId,
                        dataset.getId(),
                        snapshotId,
                        fieldCode,
                        defaultIfBlank(discoveredField.getName(), fieldCode),
                        defaultIfBlank(discoveredField.getDataType(), "STRING"),
                        discoveredField.isNullable(),
                        discoveredField.getOrdinal(),
                        discoveredField.getRawType(),
                        now
                ));
            }
        }
        return DatasetSummary.from(dataset);
    }

    private String normalizeName(String value) {
        String name = value.trim();
        if (name.isEmpty()) {
            throw new AppException("INVALID_DATA_SOURCE_NAME", "Data source name must not be blank");
        }
        return name;
    }

    private String normalizeMappingName(String value) {
        if (value == null) {
            throw new AppException("INVALID_MAPPING_NAME", "Mapping name must not be blank");
        }
        String name = value.trim();
        if (name.isEmpty()) {
            throw new AppException("INVALID_MAPPING_NAME", "Mapping name must not be blank");
        }
        if (name.length() > NAME_MAX_LENGTH) {
            throw new AppException("INVALID_MAPPING_NAME", "Mapping name is too long");
        }
        return name;
    }

    private String normalizeMappingFieldRole(String value) {
        if (value == null) {
            throw new AppException("INVALID_MAPPING_FIELD_ROLE", "Mapping field role must not be blank");
        }
        String role = value.trim().toUpperCase(Locale.ROOT);
        if (!MAPPING_FIELD_ROLES.contains(role)) {
            throw new AppException("INVALID_MAPPING_FIELD_ROLE", "Unsupported mapping field role: " + value);
        }
        return role;
    }

    private String normalizeTransformExpression(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private DataSourceType parseDataSourceType(String value) {
        try {
            return DataSourceType.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new AppException("INVALID_DATA_SOURCE_TYPE", "Unsupported data source type: " + value);
        }
    }

    private String normalizeStatus(String value) {
        String status = value.trim().toUpperCase(Locale.ROOT);
        if (!DATA_SOURCE_STATUSES.contains(status)) {
            throw new AppException("INVALID_DATA_SOURCE_STATUS", "Unsupported data source status: " + value);
        }
        return status;
    }

    private String auditPayload(Map<String, Object> values) {
        return objectMapper.valueToTree(values).toString();
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new AppException("SCHEMA_DISCOVERY_FAILED", "Schema discovery failed");
        }
    }

    private DiscoveredSchema normalizeDiscoveredSchema(DiscoveredSchema discovered) {
        if (discovered == null) {
            return new DiscoveredSchema(List.of(), null);
        }
        List<DiscoveredDataset> datasets = new ArrayList<>();
        Set<String> datasetCodes = new HashSet<>();
        for (DiscoveredDataset dataset : nullToEmptyDatasets(discovered.getDatasets())) {
            if (dataset == null) {
                throw schemaDiscoveryFailed();
            }
            String datasetCode = normalizeRequiredDiscoveredValue(dataset.getCode(), "dataset code", CODE_MAX_LENGTH);
            if (!datasetCodes.add(datasetCode.toLowerCase(Locale.ROOT))) {
                throw schemaDiscoveryFailed();
            }
            List<DiscoveredField> fields = normalizeDiscoveredFields(dataset);
            datasets.add(new DiscoveredDataset(
                    datasetCode,
                    normalizeDefaultDiscoveredValue(dataset.getName(), datasetCode, NAME_MAX_LENGTH),
                    normalizeDefaultDiscoveredValue(dataset.getDatasetType(), "TABLE", CODE_MAX_LENGTH),
                    normalizeDefaultDiscoveredValue(dataset.getExternalName(), datasetCode, EXTERNAL_NAME_MAX_LENGTH),
                    normalizeLocatorJson(dataset.getLocatorJson()),
                    fields
            ));
        }
        return new DiscoveredSchema(datasets, discovered.getRawSchemaJson());
    }

    private String normalizeLocatorJson(String locatorJson) {
        if (locatorJson == null || locatorJson.isBlank()) {
            return "{}";
        }
        return jsonObjectNormalizer.normalize(
                locatorJson,
                "SCHEMA_DISCOVERY_FAILED",
                "Dataset locator must be a JSON object",
                "Dataset locator must be valid JSON"
        );
    }

    private List<DiscoveredField> normalizeDiscoveredFields(DiscoveredDataset dataset) {
        List<DiscoveredField> fields = new ArrayList<>();
        Set<String> fieldCodes = new HashSet<>();
        for (DiscoveredField field : nullToEmptyFields(dataset.getFields())) {
            if (field == null) {
                throw schemaDiscoveryFailed();
            }
            String fieldCode = normalizeRequiredDiscoveredValue(field.getCode(), "field code", CODE_MAX_LENGTH);
            if (!fieldCodes.add(fieldCode.toLowerCase(Locale.ROOT))) {
                throw schemaDiscoveryFailed();
            }
            fields.add(new DiscoveredField(
                    fieldCode,
                    normalizeDefaultDiscoveredValue(field.getName(), fieldCode, NAME_MAX_LENGTH),
                    normalizeDefaultDiscoveredValue(field.getDataType(), "STRING", CODE_MAX_LENGTH),
                    field.isNullable(),
                    field.getOrdinal(),
                    normalizeOptionalDiscoveredValue(field.getRawType(), RAW_TYPE_MAX_LENGTH)
            ));
        }
        return fields;
    }

    private List<DiscoveredField> nullToEmptyFields(List<DiscoveredField> fields) {
        return fields == null ? List.of() : fields;
    }

    private List<DiscoveredDataset> nullToEmptyDatasets(List<DiscoveredDataset> datasets) {
        return datasets == null ? List.of() : datasets;
    }

    private String requiredDiscoveredValue(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new AppException("SCHEMA_DISCOVERY_FAILED", "Schema discovery failed: missing " + label);
        }
        return value.trim();
    }

    private String defaultIfBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String normalizeRequiredDiscoveredValue(String value, String label, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new AppException("SCHEMA_DISCOVERY_FAILED", "Schema discovery failed: missing " + label);
        }
        return normalizeOptionalDiscoveredValue(value, maxLength);
    }

    private String normalizeDefaultDiscoveredValue(String value, String fallback, int maxLength) {
        String normalized = normalizeOptionalDiscoveredValue(value, maxLength);
        return normalized == null ? fallback : normalized;
    }

    private String normalizeOptionalDiscoveredValue(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.length() > maxLength) {
            throw schemaDiscoveryFailed();
        }
        return normalized;
    }

    private AppException schemaDiscoveryFailed() {
        return new AppException("SCHEMA_DISCOVERY_FAILED", "Schema discovery failed");
    }
}
