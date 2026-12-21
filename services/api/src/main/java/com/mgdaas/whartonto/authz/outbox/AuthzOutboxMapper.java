package com.mgdaas.whartonto.authz.outbox;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

@Mapper
public interface AuthzOutboxMapper {
    void lockAggregate(@Param("aggregateType") String aggregateType, @Param("aggregateId") UUID aggregateId);

    long nextSequence(@Param("aggregateType") String aggregateType, @Param("aggregateId") UUID aggregateId);

    void insert(AuthzOutboxEvent event);

    List<AuthzOutboxEvent> findByAggregate(@Param("aggregateType") String aggregateType, @Param("aggregateId") UUID aggregateId);
}
