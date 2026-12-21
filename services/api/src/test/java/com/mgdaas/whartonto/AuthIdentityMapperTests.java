package com.mgdaas.whartonto;

import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import com.mgdaas.whartonto.identity.mapper.AuthIdentityMapper;
import com.mgdaas.whartonto.identity.model.LocalIdentityView;
import com.mgdaas.whartonto.identity.model.SystemRole;
import com.mgdaas.whartonto.identity.service.SystemEntitlementResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class AuthIdentityMapperTests {
    private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID LOCAL_IDENTITY_ID = UUID.fromString("21000000-0000-0000-0000-000000000001");
    private static final String TEST_LOGIN_NAME = "mapper-admin";

    @Autowired
    private AuthIdentityMapper mapper;

    @Autowired
    private SystemEntitlementResolver entitlementResolver;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void seedAuthenticationIdentity() {
        jdbcTemplate.update("DELETE FROM local_credential WHERE user_identity_id = ?", LOCAL_IDENTITY_ID);
        jdbcTemplate.update("DELETE FROM user_identity WHERE id = ?", LOCAL_IDENTITY_ID);
        jdbcTemplate.update("DELETE FROM system_role_assignment WHERE user_id = ?", ADMIN_ID);
        jdbcTemplate.update("UPDATE user_account SET token_version = 3, security_version = 3 WHERE id = ?", ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO user_identity (id, user_id, identity_type, login_name, source_status)
                VALUES (?, ?, 'LOCAL', ?, 'ACTIVE')
                """, LOCAL_IDENTITY_ID, ADMIN_ID, TEST_LOGIN_NAME);
        jdbcTemplate.update("""
                INSERT INTO local_credential (user_identity_id, password_hash, password_algorithm, force_change)
                VALUES (?, '{noop}admin', 'NOOP_LEGACY', false)
                """, LOCAL_IDENTITY_ID);
        jdbcTemplate.update("""
                INSERT INTO system_role_assignment (user_id, role_source, system_role)
                VALUES (?, 'LOCAL', 'SYSTEM_ADMIN')
                """, ADMIN_ID);
    }

    @Test
    void findsActiveLocalIdentityWithCredentialAndRole() {
        assertThat(mapper.findActiveLocalIdentity(TEST_LOGIN_NAME)).get()
                .extracting(LocalIdentityView::systemRole)
                .isEqualTo("SYSTEM_ADMIN");
    }

    @Test
    void readsInitialRuntimeEpoch() {
        assertThat(mapper.findRuntimeState()).get()
                .extracting(state -> state.authEpoch())
                .isEqualTo(0L);
    }

    @Test
    void incrementsSecurityVersionWithoutChangingLegacyTokenVersion() {
        assertThat(mapper.incrementSecurityVersion(ADMIN_ID)).isEqualTo(1);

        assertThat(jdbcTemplate.queryForMap(
                "SELECT security_version, token_version FROM user_account WHERE id = ?", ADMIN_ID))
                .containsEntry("SECURITY_VERSION", 4)
                .containsEntry("TOKEN_VERSION", 3);
    }

    @Test
    void resolvesSystemRoleFromLocalAssignmentWithLdapFallback() {
        jdbcTemplate.update("""
                INSERT INTO system_role_assignment (user_id, role_source, system_role)
                VALUES (?, 'LDAP', 'SYSTEM_AUDITOR')
                """, ADMIN_ID);

        assertThat(entitlementResolver.resolve(ADMIN_ID, AuthStrategyType.LOCAL)).isEqualTo(SystemRole.SYSTEM_ADMIN);

        jdbcTemplate.update("DELETE FROM system_role_assignment WHERE user_id = ? AND role_source = 'LOCAL'", ADMIN_ID);
        assertThat(entitlementResolver.resolve(ADMIN_ID, AuthStrategyType.LOCAL)).isEqualTo(SystemRole.SYSTEM_AUDITOR);
    }
}
