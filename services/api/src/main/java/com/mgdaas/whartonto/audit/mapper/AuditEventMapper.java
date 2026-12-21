package com.mgdaas.whartonto.audit.mapper;

import com.mgdaas.whartonto.audit.model.AuditEvent;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface AuditEventMapper {
    void insertAuditEvent(AuditEvent auditEvent);

    List<AuditEvent> findAuditEvents(@Param("projectId") UUID projectId, @Param("limit") int limit);
}