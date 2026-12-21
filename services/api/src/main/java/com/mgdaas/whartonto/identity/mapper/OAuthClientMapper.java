package com.mgdaas.whartonto.identity.mapper;

import com.mgdaas.whartonto.identity.model.OAuthClient;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** oauth_client 表读写(WHONTO-103 内置授权服务器)。 */
public interface OAuthClientMapper {

    Optional<OAuthClient> findByClientId(@Param("clientId") String clientId);

    Optional<OAuthClient> findById(@Param("id") UUID id);

    List<OAuthClient> findAll();

    int insert(@Param("client") OAuthClient client);

    int update(@Param("client") OAuthClient client);

    int updateStatus(@Param("id") UUID id, @Param("status") String status);

    int updateSecret(@Param("id") UUID id, @Param("clientSecretHash") String clientSecretHash);
}
