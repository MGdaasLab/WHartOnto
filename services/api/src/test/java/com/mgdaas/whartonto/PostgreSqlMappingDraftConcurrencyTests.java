package com.mgdaas.whartonto;

import com.mgdaas.whartonto.integration.service.MappingValidationService;
import com.mgdaas.whartonto.runtime.service.FunnelPreflightService;
import com.mgdaas.whartonto.runtime.service.FunnelRunService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class PostgreSqlMappingDraftConcurrencyTests {
    private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID SOURCE_ID = UUID.fromString("89000000-0000-0000-0000-000000000001");
    private static final UUID SNAPSHOT_ID = UUID.fromString("89000000-0000-0000-0000-000000000002");
    private static final UUID DATASET_ID = UUID.fromString("89000000-0000-0000-0000-000000000003");
    private static final UUID FIELD_ID = UUID.fromString("89000000-0000-0000-0000-000000000004");
    private static final UUID OBJECT_TYPE_ID = UUID.fromString("89000000-0000-0000-0000-000000000005");
    private static final UUID PROPERTY_ID = UUID.fromString("89000000-0000-0000-0000-000000000006");
    private static final UUID ONTOLOGY_VERSION_ID = UUID.fromString("89000000-0000-0000-0000-000000000007");
    private static final UUID MAPPING_ID = UUID.fromString("89000000-0000-0000-0000-000000000008");
    private static final UUID DRAFT_ID = UUID.fromString("89000000-0000-0000-0000-000000000009");
    private static final UUID DATASET_VERSION_ID = UUID.fromString("89000000-0000-0000-0000-000000000010");

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("whartonto_mapping_draft_concurrency")
            .withUsername("whartonto")
            .withPassword("whartonto_dev");

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.sql.init.mode", () -> "never");
        registry.add("whartonto.auth.session.store", () -> "memory");
        registry.add("whartonto.runtime.funnel.enabled", () -> "false");
        registry.add("whartonto.integration.secrets.master-key", () -> "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @SpyBean
    private MappingValidationService mappingValidationService;

    @SpyBean
    private FunnelPreflightService funnelPreflightService;

    @SpyBean
    private FunnelRunService funnelRunService;

    @BeforeEach
    void setUp() {
        reset(mappingValidationService, funnelPreflightService, funnelRunService);
        deleteFixtures();
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin123");
        seedFixture();
    }

    @AfterEach
    void tearDown() {
        reset(mappingValidationService, funnelPreflightService, funnelRunService);
        deleteFixtures();
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    @Test
    void serializesShadowApplyAndFunnelStartAtTheMappingLock() throws Exception {
        var token = TestAuth.session(mockMvc, "admin", "admin123");
        CountDownLatch applyPassedActiveRunCheck = new CountDownLatch(1);
        CountDownLatch releaseApply = new CountDownLatch(1);
        CountDownLatch funnelEnteredCreate = new CountDownLatch(1);
        CountDownLatch funnelReachedPreflight = new CountDownLatch(1);
        CountDownLatch releaseFunnelPreflight = new CountDownLatch(1);
        doAnswer(invocation -> {
            applyPassedActiveRunCheck.countDown();
            await(releaseApply, "apply release");
            return invocation.callRealMethod();
        }).when(mappingValidationService).validate(eq(PROJECT_ID), any(), anyList(), anyList());
        doAnswer(invocation -> {
            funnelEnteredCreate.countDown();
            return invocation.callRealMethod();
        }).when(funnelRunService).create(eq(PROJECT_ID), any());
        doAnswer(invocation -> {
            funnelReachedPreflight.countDown();
            await(releaseFunnelPreflight, "funnel preflight release");
            return invocation.callRealMethod();
        }).when(funnelPreflightService).validate(eq(PROJECT_ID), eq(DATASET_VERSION_ID), eq(MAPPING_ID));

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> apply = executor.submit(() -> mockMvc.perform(post(
                            "/api/v1/projects/{projectId}/ontology-mappings/{mappingId}/draft/apply",
                            PROJECT_ID,
                            MAPPING_ID
                    ).with(csrf()).cookie(token))
                    .andReturn().getResponse().getStatus());
            await(applyPassedActiveRunCheck, "apply validation entry");

            Future<Integer> start = executor.submit(() -> mockMvc.perform(post(
                            "/api/v1/projects/{projectId}/funnel-runs",
                            PROJECT_ID
                    ).with(csrf()).cookie(token).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"datasetVersionId\":\"%s\",\"mappingId\":\"%s\"}".formatted(
                            DATASET_VERSION_ID,
                            MAPPING_ID
                    )))
                    .andReturn().getResponse().getStatus());

            await(funnelEnteredCreate, "funnel create entry");
            assertThat(funnelReachedPreflight.await(500, TimeUnit.MILLISECONDS))
                    .as("Funnel start must wait for the applying transaction's mapping lock")
                    .isFalse();

            releaseApply.countDown();
            assertThat(apply.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            await(funnelReachedPreflight, "funnel preflight entry after apply");
            releaseFunnelPreflight.countDown();
            assertThat(start.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM funnel_run WHERE project_id = ? AND mapping_id = ? AND status IN ('PENDING', 'RUNNING')",
                    Integer.class,
                    PROJECT_ID,
                    MAPPING_ID
            )).isEqualTo(1);
        } finally {
            releaseApply.countDown();
            releaseFunnelPreflight.countDown();
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    private void seedFixture() {
        jdbcTemplate.update("""
                INSERT INTO data_source (id, project_id, name, code, type, config_json, external_ref_json, status, created_by)
                VALUES (?, ?, 'Concurrency source', 'concurrency_source', 'POSTGRES', '{}'::jsonb, '{}'::jsonb, 'ACTIVE', ?)
                """, SOURCE_ID, PROJECT_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO data_schema_snapshot (id, project_id, data_source_id, snapshot_json, created_by)
                VALUES (?, ?, ?, '{}'::jsonb, ?)
                """, SNAPSHOT_ID, PROJECT_ID, SOURCE_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO data_dataset (
                    id, project_id, data_source_id, schema_snapshot_id, code, name, dataset_type,
                    external_name, sync_mode, locator_json
                ) VALUES (?, ?, ?, ?, 'concurrency_customers', 'Concurrency customers', 'TABLE',
                    'staging.concurrency_customers', 'FULL_REFRESH', '{}'::jsonb)
                """, DATASET_ID, PROJECT_ID, SOURCE_ID, SNAPSHOT_ID);
        jdbcTemplate.update("""
                INSERT INTO data_field (
                    id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal
                ) VALUES (?, ?, ?, ?, 'customer_id', 'Customer ID', 'STRING', false, 1)
                """, FIELD_ID, PROJECT_ID, DATASET_ID, SNAPSHOT_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (
                    id, project_id, code, name, primary_key_property, status, created_by
                ) VALUES (?, ?, 'concurrency_customer', 'Concurrency customer', 'customer_id', 'ACTIVE', ?)
                """, OBJECT_TYPE_ID, PROJECT_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_property (
                    id, project_id, object_type_id, code, name, data_type, required, rule_json
                ) VALUES (?, ?, ?, 'customer_id', 'Customer ID', 'string', true, '{}'::jsonb)
                """, PROPERTY_ID, PROJECT_ID, OBJECT_TYPE_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_version (id, project_id, version_no, schema_snapshot, published_by)
                VALUES (?, ?, 1, '{}'::jsonb, ?)
                """, ONTOLOGY_VERSION_ID, PROJECT_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_mapping (
                    id, project_id, dataset_id, object_type_id, name, status, schema_snapshot_id,
                    created_by, updated_at
                ) VALUES (?, ?, ?, ?, 'Concurrency mapping', 'ACTIVE', ?, ?, ?)
                """, MAPPING_ID, PROJECT_ID, DATASET_ID, OBJECT_TYPE_ID, SNAPSHOT_ID, ADMIN_ID, LocalDateTime.now());
        LocalDateTime mappingUpdatedAt = jdbcTemplate.queryForObject(
                "SELECT updated_at FROM ontology_mapping WHERE id = ?", LocalDateTime.class, MAPPING_ID
        );
        jdbcTemplate.update("""
                INSERT INTO ontology_mapping_field (
                    id, project_id, mapping_id, source_field_id, target_property_id, field_role
                ) VALUES (?, ?, ?, ?, ?, 'PRIMARY_KEY')
                """, UUID.randomUUID(), PROJECT_ID, MAPPING_ID, FIELD_ID, PROPERTY_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_mapping_draft (
                    id, project_id, mapping_id, schema_snapshot_id, name, missing_row_policy, source_priority,
                    conflict_policy, rebase_warnings_json, base_mapping_updated_at, created_by, updated_by
                ) VALUES (?, ?, ?, ?, 'Concurrency mapping', 'RETAIN', 0, 'PRIORITY', '[]'::jsonb, ?, ?, ?)
                """, DRAFT_ID, PROJECT_ID, MAPPING_ID, SNAPSHOT_ID, mappingUpdatedAt, ADMIN_ID, ADMIN_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_mapping_draft_field (
                    id, project_id, draft_id, source_field_id, target_property_id, field_role
                ) VALUES (?, ?, ?, ?, ?, 'PRIMARY_KEY')
                """, UUID.randomUUID(), PROJECT_ID, DRAFT_ID, FIELD_ID, PROPERTY_ID);
        jdbcTemplate.update("""
                INSERT INTO dataset_version (
                    id, project_id, dataset_id, version_no, schema_snapshot_id, status, active_slot,
                    data_locator_json, created_by, committed_at
                ) VALUES (?, ?, ?, 1, ?, 'COMMITTED', 1, '{}'::jsonb, ?, ?)
                """, DATASET_VERSION_ID, PROJECT_ID, DATASET_ID, SNAPSHOT_ID, ADMIN_ID, LocalDateTime.now());
    }

    private void deleteFixtures() {
        jdbcTemplate.execute("TRUNCATE TABLE data_source, ontology_object_type, ontology_version, audit_event CASCADE");
    }

    private void await(CountDownLatch latch, String description) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).as(description).isTrue();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for " + description, exception);
        }
    }
}
