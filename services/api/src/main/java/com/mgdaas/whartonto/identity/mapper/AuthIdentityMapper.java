package com.mgdaas.whartonto.identity.mapper;

import com.mgdaas.whartonto.identity.model.AuthRuntimeState;
import com.mgdaas.whartonto.identity.model.LdapIdentityView;
import com.mgdaas.whartonto.identity.model.LocalIdentityView;
import com.mgdaas.whartonto.identity.model.SystemRoleAssignment;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface AuthIdentityMapper {
    Optional<LocalIdentityView> findActiveLocalIdentity(@Param("loginName") String loginName);

    Optional<LocalIdentityView> findActiveLocalIdentityByUserId(@Param("userId") UUID userId);

    List<UUID> findUserIdsWithActiveLocalCredential();

    Optional<LdapIdentityView> findActiveLdapIdentity(@Param("loginName") String loginName);

    Optional<AuthRuntimeState> findRuntimeState();

    int updateRuntimeStrategyAndIncrementEpoch(@Param("strategy") String strategy,
                                                @Param("expectedStrategy") String expectedStrategy,
                                                @Param("expectedEpoch") long expectedEpoch);

    int updateCredential(@Param("identityId") UUID identityId,
                         @Param("passwordHash") String passwordHash,
                         @Param("algorithm") String algorithm,
                         @Param("forceChange") boolean forceChange);

    void insertLocalIdentity(@Param("id") UUID id,
                             @Param("userId") UUID userId,
                             @Param("loginName") String loginName);

    void insertLocalCredential(@Param("identityId") UUID identityId,
                               @Param("passwordHash") String passwordHash,
                               @Param("algorithm") String algorithm);

    void insertLdapIdentity(@Param("id") UUID id,
                            @Param("userId") UUID userId,
                            @Param("loginName") String loginName,
                            @Param("distinguishedName") String distinguishedName);

    int touchLdapIdentityLogin(@Param("identityId") UUID identityId);

    int upsertLdapRole(@Param("userId") UUID userId, @Param("systemRole") String systemRole);

    int upsertLocalRole(@Param("userId") UUID userId, @Param("systemRole") String systemRole);

    Optional<SystemRoleAssignment> findSystemRoleAssignment(@Param("userId") UUID userId,
                                                            @Param("roleSource") String roleSource);

    int incrementSecurityVersion(@Param("userId") UUID userId);

    void insertSessionAudit(@Param("id") UUID id,
                            @Param("userId") UUID userId,
                            @Param("sessionIdHash") String sessionIdHash,
                            @Param("eventType") String eventType,
                            @Param("authStrategy") String authStrategy,
                            @Param("reason") String reason);
}
