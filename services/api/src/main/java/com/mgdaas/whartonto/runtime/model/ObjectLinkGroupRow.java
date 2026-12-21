package com.mgdaas.whartonto.runtime.model;

import java.util.UUID;

/** 起点对象按（关系类型 × 邻居对象类型 × 方向）聚合后的邻居规模，用于 traverse 的 groups。 */
public class ObjectLinkGroupRow {
    private UUID linkTypeId;
    private UUID neighborObjectTypeId;
    private String direction;
    private long neighborCount;

    public UUID getLinkTypeId() { return linkTypeId; }
    public void setLinkTypeId(UUID linkTypeId) { this.linkTypeId = linkTypeId; }
    public UUID getNeighborObjectTypeId() { return neighborObjectTypeId; }
    public void setNeighborObjectTypeId(UUID neighborObjectTypeId) { this.neighborObjectTypeId = neighborObjectTypeId; }
    public String getDirection() { return direction; }
    public void setDirection(String direction) { this.direction = direction; }
    public long getNeighborCount() { return neighborCount; }
    public void setNeighborCount(long neighborCount) { this.neighborCount = neighborCount; }
}
