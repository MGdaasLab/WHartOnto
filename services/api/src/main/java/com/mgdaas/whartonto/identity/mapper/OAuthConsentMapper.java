package com.mgdaas.whartonto.identity.mapper;

import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** oauth_consent 表读写(WHONTO-103)。 */
public interface OAuthConsentMapper {

    Optional<Map<String, Object>> findById(@Param("registeredClientId") UUID registeredClientId,
                                           @Param("principalName") String principalName);

    List<Map<String, Object>> findByPrincipal(@Param("principalName") String principalName);

    int insert(@Param("registeredClientId") UUID registeredClientId,
               @Param("principalName") String principalName,
               @Param("authorities") String authorities);

    int deleteById(@Param("registeredClientId") UUID registeredClientId,
                   @Param("principalName") String principalName);

    int deleteByClient(@Param("registeredClientId") UUID registeredClientId);
}
