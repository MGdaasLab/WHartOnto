package com.mgdaas.whartonto.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.integration.model.DataField;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.integration.model.OntologyMappingField;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.FunnelCandidate;
import com.mgdaas.whartonto.runtime.model.FunnelLinkCandidate;
import com.mgdaas.whartonto.runtime.model.DatasetVersion;
import com.mgdaas.whartonto.runtime.model.DatasetBatchMode;
import com.mgdaas.whartonto.runtime.service.FunnelCandidateBuilder;
import com.mgdaas.whartonto.runtime.service.FunnelDataException;
import com.mgdaas.whartonto.runtime.service.FunnelPreflight;
import com.mgdaas.whartonto.runtime.service.FunnelValueConverter;
import com.mgdaas.whartonto.runtime.service.RuntimeBatchWriter;
import com.mgdaas.whartonto.runtime.service.StagingRowReader;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FunnelCandidateBuilderTests {
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void materializesCanonicalCandidatesInPropertyCodeOrder() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);
        StagingRowReader reader = (preflight, consumer) -> {
            consumer.accept(new StagingRowReader.StagingRow(1, Map.of("id", " A-1 ", "name", "Alice")));
            consumer.accept(new StagingRowReader.StagingRow(2, Map.of("id", "A-2", "name", "Bob")));
        };
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        FunnelCandidateBuilder builder = new FunnelCandidateBuilder(
                objectMapper,
                new FunnelValueConverter(objectMapper),
                reader,
                mapper,
                batchWriter
        );
        UUID runId = UUID.randomUUID();

        long count = builder.materialize(runId, preflight());

        assertThat(count).isEqualTo(2);
        org.mockito.ArgumentCaptor<List<FunnelCandidate>> candidates = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(batchWriter).insertFunnelCandidates(candidates.capture());
        FunnelCandidate first = candidates.getValue().getFirst();
        assertThat(first.getPrimaryKey()).isEqualTo("A-1");
        assertThat(first.getPropertiesJson()).isEqualTo("{\"customer_id\":\"A-1\",\"display_name\":\"Alice\"}");
        assertThat(first.getContentHash()).matches("[0-9a-f]{64}");
        assertThat(first.getSourceRowNumber()).isEqualTo(1);
    }

    @Test
    void materializesDeltaDeleteWithoutPropertyValues() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);
        StagingRowReader reader = (preflight, consumer) -> consumer.accept(
                new StagingRowReader.StagingRow(5, Map.of("id", " A-1 ", "op", "delete"))
        );
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        FunnelCandidateBuilder builder = new FunnelCandidateBuilder(
                objectMapper, new FunnelValueConverter(objectMapper), reader, mapper, batchWriter
        );
        FunnelPreflight base = preflight();
        DatasetVersion version = new DatasetVersion();
        version.setBatchMode(DatasetBatchMode.UPSERT_DELTA);
        DataField operationField = field("op");
        operationField.setId(UUID.randomUUID());
        com.mgdaas.whartonto.integration.model.OntologyMapping mapping =
                new com.mgdaas.whartonto.integration.model.OntologyMapping();
        mapping.setOperationFieldId(operationField.getId());
        FunnelPreflight delta = new FunnelPreflight(
                version, mapping, base.objectType(), base.ontologyVersion(),
                base.mappingFields(), base.sourceFields(), base.targetProperties(),
                base.linkMappings(), base.linkSourceFields(), operationField
        );

        builder.materialize(UUID.randomUUID(), delta);

        org.mockito.ArgumentCaptor<List<FunnelCandidate>> candidate = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(batchWriter).insertFunnelCandidates(candidate.capture());
        FunnelCandidate captured = candidate.getValue().getFirst();
        assertThat(captured.getPrimaryKey()).isEqualTo("A-1");
        assertThat(captured.getOperation()).isEqualTo("DELETE");
        assertThat(captured.getPropertiesJson()).isEqualTo("{}");
    }

    @Test
    void rejectsDuplicateCanonicalIdentitiesWithRowNumber() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);
        StagingRowReader reader = (preflight, consumer) -> {
            consumer.accept(new StagingRowReader.StagingRow(1, Map.of("id", "A-1", "name", "Alice")));
            consumer.accept(new StagingRowReader.StagingRow(7, Map.of("id", " A-1 ", "name", "Other")));
        };
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        FunnelCandidateBuilder builder = new FunnelCandidateBuilder(
                objectMapper,
                new FunnelValueConverter(objectMapper),
                reader,
                mapper,
                batchWriter
        );

        assertThatThrownBy(() -> builder.materialize(UUID.randomUUID(), preflight()))
                .isInstanceOf(FunnelDataException.class)
                .hasMessageContaining("row 7")
                .extracting(exception -> ((FunnelDataException) exception).getErrorCode())
                .isEqualTo("FUNNEL_DUPLICATE_PRIMARY_KEY");
    }

    @Test
    void rejectsProducerRowCountMismatchAfterMaterialization() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);
        StagingRowReader reader = (preflight, consumer) ->
                consumer.accept(new StagingRowReader.StagingRow(1, Map.of("id", "A-1", "name", "Alice")));
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        FunnelCandidateBuilder builder = new FunnelCandidateBuilder(
                objectMapper, new FunnelValueConverter(objectMapper), reader, mapper, batchWriter
        );
        FunnelPreflight base = preflight();
        DatasetVersion version = new DatasetVersion();
        version.setReportedRowCount(2L);
        FunnelPreflight preflight = new FunnelPreflight(
                version, base.mapping(), base.objectType(), base.ontologyVersion(),
                base.mappingFields(), base.sourceFields(), base.targetProperties(),
                base.linkMappings(), base.linkSourceFields()
        );

        assertThatThrownBy(() -> builder.materialize(UUID.randomUUID(), preflight))
                .isInstanceOf(FunnelDataException.class)
                .extracting(exception -> ((FunnelDataException) exception).getErrorCode())
                .isEqualTo("FUNNEL_ROW_COUNT_MISMATCH");
        verify(batchWriter).insertFunnelCandidates(anyList());
    }

    @Test
    void renewsTheRunLeaseWhileRowsAreMaterialized() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);
        StagingRowReader reader = (preflight, consumer) -> {
            consumer.accept(new StagingRowReader.StagingRow(1, Map.of("id", "A-1", "name", "Alice")));
            consumer.accept(new StagingRowReader.StagingRow(2, Map.of("id", "A-2", "name", "Bob")));
        };
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        FunnelCandidateBuilder builder = new FunnelCandidateBuilder(
                objectMapper, new FunnelValueConverter(objectMapper), reader, mapper, batchWriter
        );
        AtomicInteger heartbeats = new AtomicInteger();

        builder.materialize(UUID.randomUUID(), preflight(), heartbeats::incrementAndGet, Duration.ZERO);

        assertThat(heartbeats.get()).isEqualTo(3);
    }

    @Test
    void materializesOutgoingAndIncomingLinkCandidatesWithNormalizedIdentities() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);
        StagingRowReader reader = (preflight, consumer) ->
                consumer.accept(new StagingRowReader.StagingRow(
                        1,
                        Map.of("id", "ORDER-1", "name", "Order", "customer_id", 100.0, "parent_id", " 200 ")
                ));
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        FunnelCandidateBuilder builder = new FunnelCandidateBuilder(
                objectMapper, new FunnelValueConverter(objectMapper), reader, mapper, batchWriter
        );
        OntologyLinkMapping outgoing = linkMapping("OUTGOING");
        OntologyLinkMapping incoming = linkMapping("INCOMING");
        FunnelPreflight base = preflight();
        FunnelPreflight preflight = new FunnelPreflight(
                base.datasetVersion(), base.mapping(), base.objectType(), base.ontologyVersion(),
                base.mappingFields(), base.sourceFields(), base.targetProperties(),
                List.of(outgoing, incoming), List.of(field("customer_id"), field("parent_id"))
        );

        builder.materialize(UUID.randomUUID(), preflight);

        org.mockito.ArgumentCaptor<List<FunnelLinkCandidate>> links = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(batchWriter).insertFunnelLinkCandidates(links.capture());
        assertThat(links.getValue())
                .extracting(
                        FunnelLinkCandidate::getLinkMappingId,
                        FunnelLinkCandidate::getSourcePrimaryKey,
                        FunnelLinkCandidate::getTargetPrimaryKey
                )
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(outgoing.getId(), "ORDER-1", "100"),
                        org.assertj.core.groups.Tuple.tuple(incoming.getId(), "200", "ORDER-1")
                );
    }

    @Test
    void skipsBlankReferencesAndFoldsDuplicateLinkCandidates() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);

        StagingRowReader reader = (preflight, consumer) -> {
            consumer.accept(new StagingRowReader.StagingRow(1, Map.of("id", "A-1", "name", "One", "customer_id", " C-1 ")));
            consumer.accept(new StagingRowReader.StagingRow(2, Map.of("id", "A-2", "name", "Two", "customer_id", "C-1")));
            consumer.accept(new StagingRowReader.StagingRow(3, Map.of("id", "A-3", "name", "Three", "customer_id", "  ")));
        };
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        FunnelCandidateBuilder builder = new FunnelCandidateBuilder(
                objectMapper, new FunnelValueConverter(objectMapper), reader, mapper, batchWriter
        );
        FunnelPreflight base = preflight();
        OntologyLinkMapping linkMapping = linkMapping("OUTGOING");
        FunnelPreflight preflight = new FunnelPreflight(
                base.datasetVersion(), base.mapping(), base.objectType(), base.ontologyVersion(),
                base.mappingFields(), base.sourceFields(), base.targetProperties(),
                List.of(linkMapping), List.of(field("customer_id"))
        );

        builder.materialize(UUID.randomUUID(), preflight);

        verify(mapper).deleteFunnelLinkCandidates(any(UUID.class));
        org.mockito.ArgumentCaptor<List<FunnelLinkCandidate>> folded =
                org.mockito.ArgumentCaptor.forClass(List.class);
        verify(batchWriter).insertFunnelLinkCandidates(folded.capture());
        assertThat(folded.getValue()).hasSize(2);
    }

    @Test
    void rejectsStructuredLinkReferenceValues() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);
        StagingRowReader reader = (preflight, consumer) ->
                consumer.accept(new StagingRowReader.StagingRow(
                        4,
                        Map.of(
                                "id", "ORDER-1",
                                "name", "Order",
                                "customer_id", Map.of("id", "CUSTOMER-1")
                        )
                ));
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        FunnelCandidateBuilder builder = new FunnelCandidateBuilder(
                objectMapper, new FunnelValueConverter(objectMapper), reader, mapper, batchWriter
        );
        FunnelPreflight base = preflight();
        FunnelPreflight preflight = new FunnelPreflight(
                base.datasetVersion(), base.mapping(), base.objectType(), base.ontologyVersion(),
                base.mappingFields(), base.sourceFields(), base.targetProperties(),
                List.of(linkMapping("OUTGOING")), List.of(field("customer_id"))
        );

        assertThatThrownBy(() -> builder.materialize(UUID.randomUUID(), preflight))
                .isInstanceOf(FunnelDataException.class)
                .hasMessageContaining("row 4")
                .extracting(exception -> ((FunnelDataException) exception).getErrorCode())
                .isEqualTo("FUNNEL_VALUE_INVALID");
    }

    private FunnelPreflight preflight() {
        DataField id = field("id");
        DataField name = field("name");
        OntologyProperty idProperty = property("customer_id", "string", true);
        OntologyProperty nameProperty = property("display_name", "string", false);
        OntologyMappingField primary = mappingField("PRIMARY_KEY");
        OntologyMappingField regular = mappingField("PROPERTY");
        return new FunnelPreflight(
                null,
                null,
                null,
                null,
                List.of(primary, regular),
                List.of(id, name),
                List.of(idProperty, nameProperty),
                List.of(),
                List.of()
        );
    }

    private OntologyLinkMapping linkMapping(String direction) {
        OntologyLinkMapping mapping = new OntologyLinkMapping();
        mapping.setId(UUID.randomUUID());
        mapping.setDirection(direction);
        return mapping;
    }

    private DataField field(String code) {
        DataField field = new DataField();
        field.setCode(code);
        return field;
    }

    private OntologyProperty property(String code, String type, boolean required) {
        OntologyProperty property = new OntologyProperty();
        property.setCode(code);
        property.setDataType(type);
        property.setRequired(required);
        return property;
    }

    private OntologyMappingField mappingField(String role) {
        OntologyMappingField field = new OntologyMappingField();
        field.setFieldRole(role);
        return field;
    }
}
