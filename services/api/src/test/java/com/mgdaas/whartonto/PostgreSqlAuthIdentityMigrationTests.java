package com.mgdaas.whartonto;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers(disabledWithoutDocker = true)
class PostgreSqlAuthIdentityMigrationTests {
    private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ANALYST_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID SUBJECT_ONLY_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final UUID BLANK_ISSUER_ID = UUID.fromString("00000000-0000-0000-0000-000000000004");
    private static final UUID GENERAL_PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID SUBJECT_ONLY_MEMBERSHIP_ID = UUID.fromString("11000000-0000-0000-0000-000000000003");
    private static final UUID JIT_ADMIN_ID = UUID.fromString("b0754002-ef8d-46eb-8676-ddd10a0b77c8");
    private static final String OIDC_ISSUER = "https://idp.example.test/realms/whartonto";
    private static final String OIDC_SUBJECT = "admin-subject";
    private static final String REFERENCE_LOCALHOST_ISSUER = "http://localhost:8081/realms/whartonto";
    private static final String REFERENCE_DOCKER_ISSUER = "http://host.docker.internal:8081/realms/whartonto";
    private static final String REFERENCE_ADMIN_SUBJECT = "2a2e2161-2ade-4111-a54f-a3646d8daca8";

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("whartonto_auth_migration")
            .withUsername("whartonto")
            .withPassword("whartonto_dev");

    @BeforeEach
    void cleanDatabase() {
        Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .cleanDisabled(false)
                .load()
                .clean();
    }

    @Test
    void v28CopiesPreMigrationAuthenticationDataWithoutChangingDomainIds() throws Exception {
        var dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword()
        );
        var jdbc = new JdbcTemplate(dataSource);
        Flyway flywayAtV27 = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion("27"))
                .load();

        assertThat(flywayAtV27.migrate().targetSchemaVersion).isEqualTo("27");
        seedRepresentativePreV28Data(jdbc);

        Set<UUID> userIdsBefore = uuidSet(jdbc, "SELECT id FROM user_account");
        Set<UUID> projectIdsBefore = uuidSet(jdbc, "SELECT id FROM project");
        List<ProjectMembership> membershipsBefore = memberships(jdbc);

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion("28"))
                .load();
        var result = flyway.migrate();

        assertThat(result.migrationsExecuted).isEqualTo(1);
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("28");
        assertThat(uuidSet(jdbc, "SELECT id FROM user_account")).isEqualTo(userIdsBefore);
        assertThat(uuidSet(jdbc, "SELECT id FROM project")).isEqualTo(projectIdsBefore);
        assertThat(memberships(jdbc)).containsExactlyElementsOf(membershipsBefore);

        int userCount = userIdsBefore.size();
        assertThat(count(jdbc, "SELECT COUNT(*) FROM user_account WHERE security_version <> token_version")).isZero();
        assertThat(count(jdbc, "SELECT COUNT(*) FROM user_identity WHERE identity_type = 'LOCAL'")).isEqualTo(userCount);
        assertThat(count(jdbc, """
                SELECT COUNT(*)
                FROM (
                    SELECT user_id
                    FROM user_identity
                    WHERE identity_type = 'LOCAL'
                    GROUP BY user_id
                    HAVING COUNT(*) <> 1
                ) duplicate_or_missing
                """)).isZero();
        assertThat(count(jdbc, "SELECT COUNT(*) FROM local_credential")).isEqualTo(userCount);
        assertThat(count(jdbc, "SELECT COUNT(*) FROM system_role_assignment WHERE role_source = 'LOCAL'"))
                .isEqualTo(userCount);

        assertLocalCopy(jdbc, ADMIN_ID, "admin", "ACTIVE", "{noop}admin-secret", "NOOP_LEGACY", 7, false, "SYSTEM_ADMIN");
        assertLocalCopy(jdbc, ANALYST_ID, "analyst", "DISABLED", "", "RESET_REQUIRED", 3, true, "SYSTEM_AUDITOR");
        assertLocalCopy(jdbc, SUBJECT_ONLY_ID, "subject-only", "ACTIVE", null, "RESET_REQUIRED", 11, true, "USER");
        assertLocalCopy(jdbc, BLANK_ISSUER_ID, "blank-issuer", "ACTIVE", "legacy-plaintext", "PLAINTEXT_LEGACY", 5, false, "USER");

        assertThat(count(jdbc, "SELECT COUNT(*) FROM user_identity WHERE identity_type = 'OIDC'"))
                .isEqualTo(1);
        var oidcIdentity = jdbc.queryForMap("""
                SELECT id, user_id, issuer, subject, source_status
                FROM user_identity
                WHERE identity_type = 'OIDC'
                """);
        assertThat(oidcIdentity)
                .containsEntry("id", deterministicUuid("oidc:" + ADMIN_ID + ":" + OIDC_ISSUER + ":" + OIDC_SUBJECT))
                .containsEntry("user_id", ADMIN_ID)
                .containsEntry("issuer", OIDC_ISSUER)
                .containsEntry("subject", OIDC_SUBJECT)
                .containsEntry("source_status", "ACTIVE");

        assertThat(count(jdbc, """
                SELECT COUNT(*)
                FROM user_identity identity
                JOIN user_account account ON account.id = identity.user_id
                WHERE identity.created_at <> account.created_at::timestamp
                   OR identity.updated_at <> account.updated_at::timestamp
                """)).isZero();
        assertThat(jdbc.queryForMap("SELECT id, active_strategy, auth_epoch FROM auth_runtime_state"))
                .containsEntry("id", 1)
                .containsEntry("active_strategy", "LOCAL")
                .containsEntry("auth_epoch", 0L);

        assertPartialIdentityIndex(jdbc, "uq_user_identity_local_login", "identity_type", "LOCAL");
        assertPartialIdentityIndex(jdbc, "uq_user_identity_oidc_subject", "identity_type", "OIDC");
    }

    @Test
    void v29ExplicitlyBindsReferenceOidcAdminToSeededAdmin() {
        var dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword()
        );
        var jdbc = new JdbcTemplate(dataSource);
        Flyway flywayAtV28 = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion("28"))
                .load();

        assertThat(flywayAtV28.migrate().targetSchemaVersion).isEqualTo("28");
        jdbc.update("""
                INSERT INTO user_account (id, username, display_name, email, status, system_role)
                VALUES (?, 'oidc:reference-admin', 'Reference Admin', 'admin@whartonto.local', 'ACTIVE', 'SYSTEM_ADMIN')
                """, JIT_ADMIN_ID);
        jdbc.update("""
                INSERT INTO user_identity (id, user_id, identity_type, issuer, subject, source_status)
                VALUES (?, ?, 'OIDC', ?, ?, 'ACTIVE')
                """,
                UUID.fromString("07fc92f5-7af7-4b46-949b-d16d8b1731bb"),
                JIT_ADMIN_ID,
                REFERENCE_DOCKER_ISSUER,
                REFERENCE_ADMIN_SUBJECT);
        jdbc.update("""
                INSERT INTO system_role_assignment (user_id, role_source, system_role, source_reference)
                VALUES (?, 'OIDC', 'SYSTEM_ADMIN', 'whartonto-admin')
                """, JIT_ADMIN_ID);

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion("29"))
                .load();
        var result = flyway.migrate();

        assertThat(result.migrationsExecuted).isEqualTo(1);
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("29");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM user_identity
                WHERE identity_type = 'OIDC'
                  AND user_id = ?
                  AND subject = ?
                  AND issuer IN (?, ?)
                """, Integer.class,
                ADMIN_ID,
                REFERENCE_ADMIN_SUBJECT,
                REFERENCE_LOCALHOST_ISSUER,
                REFERENCE_DOCKER_ISSUER)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM user_identity
                WHERE identity_type = 'OIDC'
                  AND user_id = ?
                  AND subject = ?
                  AND issuer IN (?, ?)
                """, Integer.class,
                JIT_ADMIN_ID,
                REFERENCE_ADMIN_SUBJECT,
                REFERENCE_LOCALHOST_ISSUER,
                REFERENCE_DOCKER_ISSUER)).isZero();
        assertThat(jdbc.queryForMap("""
                SELECT system_role, source_reference
                FROM system_role_assignment
                WHERE user_id = ? AND role_source = 'OIDC'
                """, ADMIN_ID))
                .containsEntry("system_role", "SYSTEM_ADMIN")
                .containsEntry("source_reference", "whartonto-admin");
        assertThat(jdbc.queryForObject(
                "SELECT auth_epoch FROM auth_runtime_state WHERE id = 1",
                Long.class)).isEqualTo(1L);
    }

    @Test
    void v66RemovesOidcIdentitiesRolesAndColumnsWhilePreservingLocalUsers() {
        var dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword()
        );
        var jdbc = new JdbcTemplate(dataSource);
        Flyway flywayAtV65 = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion("65"))
                .load();

        assertThat(flywayAtV65.migrate().targetSchemaVersion).isEqualTo("65");
        jdbc.update("UPDATE auth_runtime_state SET active_strategy = 'OIDC' WHERE id = 1");

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load();
        flyway.migrate();

        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("66");
        assertThat(count(jdbc, "SELECT COUNT(*) FROM user_identity WHERE identity_type = 'OIDC'")).isZero();
        assertThat(count(jdbc, "SELECT COUNT(*) FROM system_role_assignment WHERE role_source = 'OIDC'")).isZero();
        assertThat(count(jdbc, "SELECT COUNT(*) FROM user_identity WHERE identity_type = 'LOCAL'")).isEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT active_strategy FROM auth_runtime_state WHERE id = 1",
                String.class)).isEqualTo("LOCAL");
        assertThat(jdbc.queryForObject(
                "SELECT auth_epoch FROM auth_runtime_state WHERE id = 1",
                Long.class)).isEqualTo(2L);
        assertThat(count(jdbc, """
                SELECT COUNT(*)
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name = 'user_account'
                  AND column_name IN ('oidc_subject', 'oidc_issuer')
                """)).isZero();
        assertThat(count(jdbc, """
                SELECT COUNT(*)
                FROM pg_indexes
                WHERE schemaname = 'public'
                  AND indexname IN ('uq_user_identity_oidc_subject', 'uq_user_account_oidc_identity')
                """)).isZero();
    }

    private void seedRepresentativePreV28Data(JdbcTemplate jdbc) {
        jdbc.update("""
                UPDATE user_account
                SET password_hash = '{noop}admin-secret', token_version = 7, system_role = 'SYSTEM_ADMIN',
                    oidc_issuer = ?, oidc_subject = ?, status = 'ACTIVE',
                    created_at = TIMESTAMPTZ '2024-01-02 03:04:05+00',
                    updated_at = TIMESTAMPTZ '2024-02-03 04:05:06+00'
                WHERE id = ?
                """, OIDC_ISSUER, OIDC_SUBJECT, ADMIN_ID);
        jdbc.update("""
                UPDATE user_account
                SET password_hash = '', token_version = 3, system_role = 'SYSTEM_AUDITOR',
                    oidc_issuer = ?, oidc_subject = NULL, status = 'DISABLED'
                WHERE id = ?
                """, OIDC_ISSUER, ANALYST_ID);
        jdbc.update("""
                INSERT INTO user_account (
                    id, username, display_name, email, password_hash, token_version, status,
                    system_role, oidc_issuer, oidc_subject, created_at, updated_at
                ) VALUES (?, 'subject-only', 'Subject Only', 'subject-only@example.test', NULL, 11, 'ACTIVE',
                          'USER', NULL, 'subject-without-issuer',
                          TIMESTAMPTZ '2024-03-04 05:06:07+00', TIMESTAMPTZ '2024-04-05 06:07:08+00')
                """, SUBJECT_ONLY_ID);
        jdbc.update("""
                INSERT INTO user_account (
                    id, username, display_name, email, password_hash, token_version, status,
                    system_role, oidc_issuer, oidc_subject, created_at, updated_at
                ) VALUES (?, 'blank-issuer', 'Blank Issuer', 'blank-issuer@example.test', 'legacy-plaintext', 5, 'ACTIVE',
                          'USER', '   ', 'subject-with-blank-issuer',
                          TIMESTAMPTZ '2024-05-06 07:08:09+00', TIMESTAMPTZ '2024-06-07 08:09:10+00')
                """, BLANK_ISSUER_ID);
        jdbc.update("""
                INSERT INTO project_member (id, project_id, user_id, role)
                VALUES (?, ?, ?, 'VIEWER')
                """, SUBJECT_ONLY_MEMBERSHIP_ID, GENERAL_PROJECT_ID, SUBJECT_ONLY_ID);
    }

    private void assertLocalCopy(
            JdbcTemplate jdbc,
            UUID userId,
            String loginName,
            String sourceStatus,
            String passwordHash,
            String algorithm,
            int version,
            boolean forceChange,
            String systemRole
    ) {
        var localIdentity = jdbc.queryForMap("""
                SELECT id, login_name, source_status
                FROM user_identity
                WHERE user_id = ? AND identity_type = 'LOCAL'
                """, userId);
        assertThat(localIdentity)
                .containsEntry("id", deterministicUuid("local:" + userId))
                .containsEntry("login_name", loginName)
                .containsEntry("source_status", sourceStatus);

        var credential = jdbc.queryForMap("""
                SELECT password_hash, password_algorithm, credential_version, force_change
                FROM local_credential
                WHERE user_identity_id = ?
                """, deterministicUuid("local:" + userId));
        assertThat(credential)
                .containsEntry("password_hash", passwordHash)
                .containsEntry("password_algorithm", algorithm)
                .containsEntry("credential_version", version)
                .containsEntry("force_change", forceChange);

        assertThat(jdbc.queryForMap("""
                SELECT system_role, assignment_version
                FROM system_role_assignment
                WHERE user_id = ? AND role_source = 'LOCAL'
                """, userId))
                .containsEntry("system_role", systemRole)
                .containsEntry("assignment_version", version);
    }

    private void assertPartialIdentityIndex(JdbcTemplate jdbc, String indexName, String predicateColumn, String predicateValue) {
        String definition = jdbc.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE schemaname = 'public' AND indexname = ?",
                String.class,
                indexName
        );
        assertThat(definition)
                .contains("UNIQUE INDEX")
                .contains("WHERE")
                .contains(predicateColumn)
                .contains(predicateValue);
    }

    private Set<UUID> uuidSet(JdbcTemplate jdbc, String sql) {
        return new HashSet<>(jdbc.queryForList(sql, UUID.class));
    }

    private List<ProjectMembership> memberships(JdbcTemplate jdbc) {
        return jdbc.query("""
                SELECT id, project_id, user_id, role
                FROM project_member
                ORDER BY id
                """, (resultSet, rowNumber) -> new ProjectMembership(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("project_id", UUID.class),
                resultSet.getObject("user_id", UUID.class),
                resultSet.getString("role")
        ));
    }

    private int count(JdbcTemplate jdbc, String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    private UUID deterministicUuid(String source) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(source.getBytes(StandardCharsets.UTF_8));
            long mostSignificantBits = 0;
            long leastSignificantBits = 0;
            for (int index = 0; index < 8; index++) {
                mostSignificantBits = (mostSignificantBits << 8) | (digest[index] & 0xffL);
                leastSignificantBits = (leastSignificantBits << 8) | (digest[index + 8] & 0xffL);
            }
            return new UUID(mostSignificantBits, leastSignificantBits);
        } catch (Exception exception) {
            throw new IllegalStateException("MD5 must be available", exception);
        }
    }

    private record ProjectMembership(UUID id, UUID projectId, UUID userId, String role) {
    }
}
