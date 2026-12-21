package com.mgdaas.whartonto.runtime;

import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.FunnelLinkCandidate;
import com.mgdaas.whartonto.runtime.model.FunnelRun;
import com.mgdaas.whartonto.runtime.model.DatasetVersion;
import com.mgdaas.whartonto.runtime.model.DatasetBatchMode;
import com.mgdaas.whartonto.runtime.model.ObjectLink;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.service.ObjectLinkPublisher;
import com.mgdaas.whartonto.runtime.service.RuntimeBatchWriter;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ObjectLinkPublisherTests {
    @Test
    void createsResolvableLinksAndDefersMissingEndpoints() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        IntegrationMapper integrationMapper = mock(IntegrationMapper.class);
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        ObjectLinkPublisher publisher = new ObjectLinkPublisher(runtimeMapper, integrationMapper, batchWriter);
        FunnelRun run = run();
        OntologyLinkMapping mapping = linkMapping();
        FunnelLinkCandidate resolved = candidate(mapping.getId(), "ORDER-1", "CUSTOMER-1");
        FunnelLinkCandidate pending = candidate(mapping.getId(), "ORDER-2", "CUSTOMER-2");
        when(integrationMapper.findOntologyLinkMappings(run.getProjectId(), run.getMappingId()))
                .thenReturn(List.of(mapping));
        when(runtimeMapper.lockOntologyLinkMapping(run.getProjectId(), mapping.getId())).thenReturn(mapping.getId());
        when(runtimeMapper.findFunnelLinkCandidates(run.getId())).thenReturn(List.of(resolved, pending));
        // Endpoint resolution is batched per object type after the refactor.
        when(runtimeMapper.findObjectsByPrimaryKeys(any(), any(), anyList())).thenAnswer(invocation -> {
            List<String> keys = invocation.getArgument(2);
            return keys.stream()
                    .filter(key -> !key.equals("CUSTOMER-2"))
                    .map(key -> {
                        ObjectRecord record = new ObjectRecord();
                        record.setId(UUID.randomUUID());
                        record.setPrimaryKey(key);
                        return record;
                    })
                    .toList();
        });
        when(batchWriter.insertObjectLinks(anyList())).thenReturn(1);
        when(runtimeMapper.findObjectLinksByMapping(run.getProjectId(), mapping.getId())).thenReturn(List.of());

        ObjectLinkPublisher.LinkPublicationResult result = publisher.publish(run);

        assertThat(result).isEqualTo(new ObjectLinkPublisher.LinkPublicationResult(1, 0, 1));
        var order = inOrder(runtimeMapper);
        order.verify(runtimeMapper).lockOntologyLinkMapping(run.getProjectId(), mapping.getId());
        order.verify(runtimeMapper).findFunnelLinkCandidates(run.getId());
        verify(batchWriter).insertObjectLinks(anyList());
        verify(batchWriter).upsertUnresolvedObjectLinks(anyList());
    }

    @Test
    void deletesLinksNoLongerPresentInFullRefresh() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        IntegrationMapper integrationMapper = mock(IntegrationMapper.class);
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        ObjectLinkPublisher publisher = new ObjectLinkPublisher(runtimeMapper, integrationMapper, batchWriter);
        FunnelRun run = run();
        OntologyLinkMapping mapping = linkMapping();
        ObjectLink stale = new ObjectLink();
        stale.setId(UUID.randomUUID());
        stale.setProjectId(run.getProjectId());
        stale.setLinkMappingId(mapping.getId());
        stale.setLinkTypeId(mapping.getLinkTypeId());
        stale.setSourceObjectId(UUID.randomUUID());
        stale.setTargetObjectId(UUID.randomUUID());
        when(integrationMapper.findOntologyLinkMappings(run.getProjectId(), run.getMappingId()))
                .thenReturn(List.of(mapping));
        when(runtimeMapper.lockOntologyLinkMapping(run.getProjectId(), mapping.getId())).thenReturn(mapping.getId());
        when(runtimeMapper.findFunnelLinkCandidates(run.getId())).thenReturn(List.of());
        when(runtimeMapper.findObjectLinksByMapping(run.getProjectId(), mapping.getId())).thenReturn(List.of(stale));
        when(runtimeMapper.deleteObjectLink(run.getProjectId(), stale.getId())).thenReturn(1);

        ObjectLinkPublisher.LinkPublicationResult result = publisher.publish(run);

        assertThat(result.deletedCount()).isEqualTo(1);
        verify(runtimeMapper).insertObjectLinkChangeLog(any());
        verify(batchWriter, never()).insertObjectLinks(anyList());
    }

    @Test
    void keepsSemanticLinkWhenAnotherMappingStillContributesIt() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        IntegrationMapper integrationMapper = mock(IntegrationMapper.class);
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        ObjectLinkPublisher publisher = new ObjectLinkPublisher(runtimeMapper, integrationMapper, batchWriter);
        FunnelRun run = run();
        OntologyLinkMapping mapping = linkMapping();
        ObjectLink shared = new ObjectLink();
        shared.setId(UUID.randomUUID());
        shared.setProjectId(run.getProjectId());
        shared.setLinkMappingId(mapping.getId());
        shared.setLinkTypeId(mapping.getLinkTypeId());
        shared.setSourceObjectId(UUID.randomUUID());
        shared.setTargetObjectId(UUID.randomUUID());
        when(integrationMapper.findOntologyLinkMappings(run.getProjectId(), run.getMappingId()))
                .thenReturn(List.of(mapping));
        when(runtimeMapper.lockOntologyLinkMapping(run.getProjectId(), mapping.getId())).thenReturn(mapping.getId());
        when(runtimeMapper.findFunnelLinkCandidates(run.getId())).thenReturn(List.of());
        when(runtimeMapper.findObjectLinksByMapping(run.getProjectId(), mapping.getId())).thenReturn(List.of(shared));
        when(runtimeMapper.deleteObjectLinkSourceState(shared.getId(), mapping.getId())).thenReturn(1);
        when(runtimeMapper.countObjectLinkSourceStates(shared.getId())).thenReturn(1L);

        ObjectLinkPublisher.LinkPublicationResult result = publisher.publish(run);

        assertThat(result.deletedCount()).isZero();
        verify(runtimeMapper, never()).deleteObjectLink(run.getProjectId(), shared.getId());
        verify(runtimeMapper, never()).insertObjectLinkChangeLog(any());
    }

    @Test
    void deltaBatchDoesNotTreatMissingRelationshipRowsAsDeletes() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        IntegrationMapper integrationMapper = mock(IntegrationMapper.class);
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        ObjectLinkPublisher publisher = new ObjectLinkPublisher(runtimeMapper, integrationMapper, batchWriter);
        FunnelRun run = run();
        OntologyLinkMapping mapping = linkMapping();
        ObjectLink existing = new ObjectLink();
        existing.setId(UUID.randomUUID());
        DatasetVersion version = new DatasetVersion();
        version.setBatchMode(DatasetBatchMode.UPSERT_DELTA);
        when(integrationMapper.findOntologyLinkMappings(run.getProjectId(), run.getMappingId()))
                .thenReturn(List.of(mapping));
        when(runtimeMapper.lockOntologyLinkMapping(run.getProjectId(), mapping.getId())).thenReturn(mapping.getId());
        when(runtimeMapper.findFunnelLinkCandidates(run.getId())).thenReturn(List.of());
        when(runtimeMapper.findDatasetVersion(run.getProjectId(), run.getDatasetVersionId()))
                .thenReturn(Optional.of(version));
        when(runtimeMapper.findObjectLinksByMapping(run.getProjectId(), mapping.getId())).thenReturn(List.of(existing));

        ObjectLinkPublisher.LinkPublicationResult result = publisher.publish(run);

        assertThat(result.deletedCount()).isZero();
        verify(runtimeMapper, never()).deleteObjectLinkSourceState(any(), any());
        verify(runtimeMapper, never()).deleteObjectLink(any(), any());
    }

    @Test
    void deltaTombstoneRemovesRelationshipContributionOwnedByTheDeletedIdentity() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        IntegrationMapper integrationMapper = mock(IntegrationMapper.class);
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        ObjectLinkPublisher publisher = new ObjectLinkPublisher(runtimeMapper, integrationMapper, batchWriter);
        FunnelRun run = run();
        OntologyLinkMapping mapping = linkMapping();
        ObjectLink owned = new ObjectLink();
        owned.setId(UUID.randomUUID());
        owned.setProjectId(run.getProjectId());
        DatasetVersion version = new DatasetVersion();
        version.setBatchMode(DatasetBatchMode.UPSERT_DELTA);
        when(integrationMapper.findOntologyLinkMappings(run.getProjectId(), run.getMappingId()))
                .thenReturn(List.of(mapping));
        when(runtimeMapper.lockOntologyLinkMapping(run.getProjectId(), mapping.getId())).thenReturn(mapping.getId());
        when(runtimeMapper.findFunnelLinkCandidates(run.getId())).thenReturn(List.of());
        when(runtimeMapper.findDatasetVersion(run.getProjectId(), run.getDatasetVersionId()))
                .thenReturn(Optional.of(version));
        when(runtimeMapper.findObjectLinksForDeletedCandidates(
                run.getProjectId(), mapping.getId(), run.getId(), mapping.getDirection()
        )).thenReturn(List.of(owned));
        when(runtimeMapper.countObjectLinkSourceStates(owned.getId())).thenReturn(0L);
        when(runtimeMapper.deleteObjectLink(run.getProjectId(), owned.getId())).thenReturn(1);

        ObjectLinkPublisher.LinkPublicationResult result = publisher.publish(run);

        assertThat(result.deletedCount()).isEqualTo(1);
        verify(runtimeMapper).deleteObjectLinkSourceState(owned.getId(), mapping.getId());
        verify(runtimeMapper).insertObjectLinkChangeLog(any());
    }

    @Test
    void repeatPublicationRefreshesProvenanceWithoutCreatedAudit() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        IntegrationMapper integrationMapper = mock(IntegrationMapper.class);
        RuntimeBatchWriter batchWriter = mock(RuntimeBatchWriter.class);
        ObjectLinkPublisher publisher = new ObjectLinkPublisher(runtimeMapper, integrationMapper, batchWriter);
        FunnelRun run = run();
        OntologyLinkMapping mapping = linkMapping();
        FunnelLinkCandidate candidate = candidate(mapping.getId(), "ORDER-1", "CUSTOMER-1");
        when(integrationMapper.findOntologyLinkMappings(run.getProjectId(), run.getMappingId()))
                .thenReturn(List.of(mapping));
        when(runtimeMapper.lockOntologyLinkMapping(run.getProjectId(), mapping.getId())).thenReturn(mapping.getId());
        when(runtimeMapper.findFunnelLinkCandidates(run.getId())).thenReturn(List.of(candidate));
        when(runtimeMapper.findObjectsByPrimaryKeys(any(), any(), anyList())).thenAnswer(invocation -> {
            List<String> keys = invocation.getArgument(2);
            return keys.stream().map(key -> {
                ObjectRecord record = new ObjectRecord();
                record.setId(UUID.randomUUID());
                record.setPrimaryKey(key);
                return record;
            }).toList();
        });
        // Existing link identity: the pre-read reports it as already present (a stored
        // row with its own id, per WHONTO-114).
        when(batchWriter.findExistingLinks(any(), any(), anyList())).thenAnswer(invocation -> {
            List<String[]> identities = invocation.getArgument(2);
            java.util.Map<String, ObjectLink> existing = new java.util.HashMap<>();
            for (String[] identity : identities) {
                ObjectLink stored = new ObjectLink();
                stored.setId(UUID.randomUUID());
                stored.setSourceObjectId(UUID.fromString(identity[0]));
                stored.setTargetObjectId(UUID.fromString(identity[1]));
                existing.put(identity[0] + ":" + identity[1], stored);
            }
            return existing;
        });
        when(runtimeMapper.findObjectLinksByMapping(run.getProjectId(), mapping.getId())).thenReturn(List.of());

        ObjectLinkPublisher.LinkPublicationResult result = publisher.publish(run);

        assertThat(result.createdCount()).isZero();
        verify(batchWriter).refreshObjectLinkObservations(anyList());
        verify(batchWriter, never()).insertObjectLinkChangeLogs(anyList());
    }

    private FunnelRun run() {
        FunnelRun run = new FunnelRun();
        run.setId(UUID.randomUUID());
        run.setProjectId(UUID.randomUUID());
        run.setMappingId(UUID.randomUUID());
        run.setObjectTypeId(UUID.randomUUID());
        run.setDatasetVersionId(UUID.randomUUID());
        return run;
    }

    private OntologyLinkMapping linkMapping() {
        OntologyLinkMapping mapping = new OntologyLinkMapping();
        mapping.setId(UUID.randomUUID());
        mapping.setLinkTypeId(UUID.randomUUID());
        mapping.setDirection("OUTGOING");
        mapping.setReferencedObjectTypeId(UUID.randomUUID());
        return mapping;
    }

    private FunnelLinkCandidate candidate(UUID mappingId, String source, String target) {
        FunnelLinkCandidate candidate = new FunnelLinkCandidate();
        candidate.setLinkMappingId(mappingId);
        candidate.setSourcePrimaryKey(source);
        candidate.setTargetPrimaryKey(target);
        return candidate;
    }

    private ObjectRecord object() {
        ObjectRecord object = new ObjectRecord();
        object.setId(UUID.randomUUID());
        return object;
    }
}
