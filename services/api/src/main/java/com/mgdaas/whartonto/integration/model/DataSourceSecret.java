package com.mgdaas.whartonto.integration.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class DataSourceSecret {
    private UUID id;
    private UUID projectId;
    private UUID dataSourceId;
    private String secretKey;
    private String secretRef;
    private String secretFormat;
    private Integer keyVersion;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public DataSourceSecret() {
    }

    public DataSourceSecret(UUID id, UUID projectId, UUID dataSourceId, String secretKey, String secretRef, LocalDateTime createdAt) {
        this(id, projectId, dataSourceId, secretKey, secretRef, "AES_GCM_V1", 1, createdAt, createdAt);
    }

    public DataSourceSecret(UUID id, UUID projectId, UUID dataSourceId, String secretKey, String secretRef, String secretFormat, Integer keyVersion, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.projectId = projectId;
        this.dataSourceId = dataSourceId;
        this.secretKey = secretKey;
        this.secretRef = secretRef;
        this.secretFormat = secretFormat;
        this.keyVersion = keyVersion;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getProjectId() { return projectId; }
    public void setProjectId(UUID projectId) { this.projectId = projectId; }
    public UUID getDataSourceId() { return dataSourceId; }
    public void setDataSourceId(UUID dataSourceId) { this.dataSourceId = dataSourceId; }
    public String getSecretKey() { return secretKey; }
    public void setSecretKey(String secretKey) { this.secretKey = secretKey; }
    public String getSecretRef() { return secretRef; }
    public void setSecretRef(String secretRef) { this.secretRef = secretRef; }
    public String getSecretFormat() { return secretFormat; }
    public void setSecretFormat(String secretFormat) { this.secretFormat = secretFormat; }
    public Integer getKeyVersion() { return keyVersion; }
    public void setKeyVersion(Integer keyVersion) { this.keyVersion = keyVersion; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
