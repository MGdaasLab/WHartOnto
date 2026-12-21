package com.mgdaas.whartonto.identity.mapper;

import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * oauth_authorization 表读写(WHONTO-103 内置授权服务器)。
 * 行以 Map 形式出入(键与列名一致,SAS 序列化细节由 JdbcOAuth2AuthorizationService 处理)。
 */
public interface OAuthAuthorizationMapper {

    Optional<Map<String, Object>> findById(@Param("id") String id);

    List<Map<String, Object>> findByClientAndPrincipal(@Param("registeredClientId") UUID registeredClientId,
                                                       @Param("principalName") String principalName);

    List<Map<String, Object>> findByPrincipal(@Param("principalName") String principalName);

    Optional<Map<String, Object>> findByState(@Param("state") String state);

    Optional<Map<String, Object>> findByTokenHash(@Param("tokenHash") String tokenHash);

    int insert(Map<String, Object> row);

    int update(Map<String, Object> row);

    int deleteById(@Param("id") String id);

    int deleteByClientAndPrincipal(@Param("registeredClientId") UUID registeredClientId,
                                   @Param("principalName") String principalName);

    int deleteByClient(@Param("registeredClientId") UUID registeredClientId);
}
