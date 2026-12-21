package com.mgdaas.whartonto.integration.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class DataField {
    private UUID id;
    private UUID projectId;
    private UUID datasetId;
    private UUID schemaSnapshotId;
    private String code;
    private String name;
    private String dataType;
    private Boolean nullable;
    private Integer ordinal;
    private String rawType;
    private LocalDateTime createdAt;

    public DataField() {
    }

    public DataField(
            UUID id,
            UUID projectId,
            UUID datasetId,
            UUID schemaSnapshotId,
            String code,
            String name,
            String dataType,
            Boolean nullable,
            Integer ordinal,
            String rawType,
            LocalDateTime createdAt
    ) {
        this.id = id;
        this.projectId = projectId;
        this.datasetId = datasetId;
        this.schemaSnapshotId = schemaSnapshotId;
        this.code = code;
        this.name = name;
        this.dataType = dataType;
        this.nullable = nullable;
        this.ordinal = ordinal;
        this.rawType = rawType;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getDatasetId() { return datasetId; }
    public void setDatasetId(UUID datasetId) { this.datasetId = datasetId; }
    public UUID getSchemaSnapshotId() { return schemaSnapshotId; }
    public void setSchemaSnapshotId(UUID schemaSnapshotId) { this.schemaSnapshotId = schemaSnapshotId; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDataType() { return dataType; }
    public void setDataType(String dataType) { this.dataType = dataType; }
    public Boolean getNullable() { return nullable; }
    public void setNullable(Boolean nullable) { this.nullable = nullable; }
    public Integer getOrdinal() { return ordinal; }
    public void setOrdinal(Integer ordinal) { this.ordinal = ordinal; }
    public String getRawType() { return rawType; }
    public void setRawType(String rawType) { this.rawType = rawType; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
