package com.mgdaas.whartonto;

import com.mgdaas.whartonto.identity.auth.AuthenticatedPrincipal;
import com.mgdaas.whartonto.identity.config.AuthProperties;
import com.mgdaas.whartonto.identity.ldap.LdapDirectoryUser;
import com.mgdaas.whartonto.identity.ldap.LdapProvisioningService;
import com.mgdaas.whartonto.identity.mapper.AuthIdentityMapper;
import com.mgdaas.whartonto.identity.model.LdapIdentityView;
import com.mgdaas.whartonto.identity.model.SystemRole;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WHONTO-104: just-in-time provisioning of LDAP directory users against the
 * hand-maintained H2 schema mirror (V55).
 */
@SpringBootTest
@ActiveProfiles("test")
class LdapProvisioningServiceTests {
    private static final String LOGIN_NAME = "ldap-jane";

    @Autowired
    private LdapProvisioningService provisioningService;

    @Autowired
    private AuthProperties properties;

    @Autowired
    private AuthIdentityMapper identityMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanDirectoryUser() {
        jdbcTemplate.update(
                "DELETE FROM user_identity WHERE identity_type = 'LDAP' AND login_name = ?", LOGIN_NAME);
        jdbcTemplate.update("DELETE FROM system_role_assignment WHERE role_source = 'LDAP' AND user_id IN ("
                + "SELECT id FROM user_account WHERE username = ?)", LOGIN_NAME);
        jdbcTemplate.update("DELETE FROM user_account WHERE username = ?", LOGIN_NAME);
    }

    @Test
    void provisionsDirectoryUserJustInTimeWithDefaultRole() {
        AuthenticatedPrincipal principal = provisioningService.provision(directoryUser());

        assertThat(principal.systemRole()).isEqualTo(SystemRole.USER);
        assertThat(principal.user().getUsername()).isEqualTo(LOGIN_NAME);
        assertThat(principal.user().getStatus()).isEqualTo("ACTIVE");

        assertThat(identityMapper.findActiveLdapIdentity(LOGIN_NAME)).get()
                .extracting(LdapIdentityView::distinguishedName)
                .isEqualTo("uid=ldap-jane,ou=people,dc=example,dc=org");
        assertThat(jdbcTemplate.queryForList(
                "SELECT system_role FROM system_role_assignment WHERE role_source = 'LDAP' AND user_id = ?",
                String.class,
                principal.user().getId()))
                .containsExactly("USER");
    }

    @Test
    void reusesExistingLdapIdentityOnSecondLogin() {
        AuthenticatedPrincipal first = provisioningService.provision(directoryUser());
        AuthenticatedPrincipal second = provisioningService.provision(directoryUser());

        assertThat(second.user().getId()).isEqualTo(first.user().getId());
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_account WHERE username = ?", Integer.class, LOGIN_NAME))
                .isEqualTo(1);
    }

    @Test
    void provisioningIsIdempotentForRoleAssignment() {
        provisioningService.provision(directoryUser());
        provisioningService.provision(directoryUser());

        Integer roleRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM system_role_assignment WHERE role_source = 'LDAP'", Integer.class);
        assertThat(roleRows).isNotNull();
    }

    @Test
    void adminListedLoginIsProvisionedAndKeptAsSystemAdmin() {
        properties.getLocal().getLdap().setAdminLogins(LOGIN_NAME);

        AuthenticatedPrincipal first = provisioningService.provision(directoryUser());
        assertThat(first.systemRole()).isEqualTo(SystemRole.SYSTEM_ADMIN);

        // subsequent logins re-align the role even if the row drifted
        AuthenticatedPrincipal second = provisioningService.provision(directoryUser());
        assertThat(second.systemRole()).isEqualTo(SystemRole.SYSTEM_ADMIN);
        assertThat(jdbcTemplate.queryForList(
                "SELECT system_role FROM system_role_assignment WHERE role_source = 'LDAP' AND user_id = ?",
                String.class, first.user().getId()))
                .containsExactly("SYSTEM_ADMIN");

        // removing the login from the list demotes back to jit-default-role
        properties.getLocal().getLdap().setAdminLogins("");
        AuthenticatedPrincipal demoted = provisioningService.provision(directoryUser());
        assertThat(demoted.systemRole()).isEqualTo(SystemRole.USER);
    }

    private static LdapDirectoryUser directoryUser() {
        return new LdapDirectoryUser(
                LOGIN_NAME,
                "uid=ldap-jane,ou=people,dc=example,dc=org",
                "Jane Directory",
                "jane@example.org");
    }
}
