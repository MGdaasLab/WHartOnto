package com.mgdaas.whartonto.integration.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class DataSource {
    private UUID id;
    private UUID projectId;
    private String name;
    private String code;
    private DataSourceType type;
    private String configJson;
    private String externalRefJson;
    private Integer configVersion;
    private String status;
    private UUID createdBy;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public DataSource() {
    }

    public DataSource(UUID id, UUID projectId, String name, String code, DataSourceType type, String configJson, String externalRefJson, String status, UUID createdBy, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this(id, projectId, name, code, type, configJson, externalRefJson, 1, status, createdBy, createdAt, updatedAt);
    }

    public DataSource(UUID id, UUID projectId, String name, String code, DataSourceType type, String configJson, String externalRefJson, Integer configVersion, String status, UUID createdBy, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.projectId = projectId;
        this.name = name;
        this.code = code;
        this.type = type;
        this.configJson = configJson;
        this.externalRefJson = externalRefJson;
        this.configVersion = configVersion;
        this.status = status;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public DataSourceType getType() { return type; }
    public void setType(DataSourceType type) { this.type = type; }
    public String getConfigJson() { return configJson; }
    public void setConfigJson(String configJson) { this.configJson = configJson; }
    public String getExternalRefJson() { return externalRefJson; }
    public void setExternalRefJson(String externalRefJson) { this.externalRefJson = externalRefJson; }
    public Integer getConfigVersion() { return configVersion; }
    public void setConfigVersion(Integer configVersion) { this.configVersion = configVersion; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
