package com.mgdaas.whartonto.runtime.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class ObjectLinkRow {
    private UUID linkId;
    private UUID linkTypeId;
    private String direction;
    private UUID neighborId;
    private UUID neighborObjectTypeId;
    private String neighborPrimaryKey;
    private String neighborProperties;
    private long neighborObjectVersion;
    private UUID neighborOntologyVersionId;
    private UUID neighborSourceVersion;
    private LocalDateTime neighborCreatedAt;
    private LocalDateTime neighborUpdatedAt;

    public UUID getLinkId() { return linkId; }
    public void setLinkId(UUID linkId) { this.linkId = linkId; }
    public UUID getLinkTypeId() { return linkTypeId; }
    public void setLinkTypeId(UUID linkTypeId) { this.linkTypeId = linkTypeId; }
    public String getDirection() { return direction; }
    public void setDirection(String direction) { this.direction = direction; }
    public UUID getNeighborId() { return neighborId; }
    public void setNeighborId(UUID neighborId) { this.neighborId = neighborId; }
    public UUID getNeighborObjectTypeId() { return neighborObjectTypeId; }
    public void setNeighborObjectTypeId(UUID neighborObjectTypeId) { this.neighborObjectTypeId = neighborObjectTypeId; }
    public String getNeighborPrimaryKey() { return neighborPrimaryKey; }
    public void setNeighborPrimaryKey(String neighborPrimaryKey) { this.neighborPrimaryKey = neighborPrimaryKey; }
    public String getNeighborProperties() { return neighborProperties; }
    public void setNeighborProperties(String neighborProperties) { this.neighborProperties = neighborProperties; }
    public long getNeighborObjectVersion() { return neighborObjectVersion; }
    public void setNeighborObjectVersion(long neighborObjectVersion) { this.neighborObjectVersion = neighborObjectVersion; }
    public UUID getNeighborOntologyVersionId() { return neighborOntologyVersionId; }
    public void setNeighborOntologyVersionId(UUID neighborOntologyVersionId) { this.neighborOntologyVersionId = neighborOntologyVersionId; }
    public UUID getNeighborSourceVersion() { return neighborSourceVersion; }
    public void setNeighborSourceVersion(UUID neighborSourceVersion) { this.neighborSourceVersion = neighborSourceVersion; }
    public LocalDateTime getNeighborCreatedAt() { return neighborCreatedAt; }
    public void setNeighborCreatedAt(LocalDateTime neighborCreatedAt) { this.neighborCreatedAt = neighborCreatedAt; }
    public LocalDateTime getNeighborUpdatedAt() { return neighborUpdatedAt; }
    public void setNeighborUpdatedAt(LocalDateTime neighborUpdatedAt) { this.neighborUpdatedAt = neighborUpdatedAt; }
}
