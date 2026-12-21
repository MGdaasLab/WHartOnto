package com.mgdaas.whartonto.identity.mapper;

import com.mgdaas.whartonto.identity.model.ApiToken;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Mapper
public interface ApiTokenMapper {
    Optional<ApiToken> findActiveByTokenHash(@Param("tokenHash") String tokenHash);

    List<ApiToken> findByUserId(@Param("userId") UUID userId);

    void insert(@Param("token") ApiToken token);

    int touchLastUsed(@Param("tokenId") UUID tokenId);

    int revoke(@Param("tokenId") UUID tokenId, @Param("userId") UUID userId);
}
