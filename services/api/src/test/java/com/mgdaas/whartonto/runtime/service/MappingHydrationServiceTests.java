package com.mgdaas.whartonto.runtime.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.MappingStatus;
import com.mgdaas.whartonto.integration.model.OntologyMapping;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MappingHydrationServiceTests {
    private final UUID projectId = UUID.randomUUID();
    private final UUID mappingId = UUID.randomUUID();
    private final UUID datasetId = UUID.randomUUID();
    private final UUID versionId = UUID.randomUUID();

    @Test
    void restartLocksDatasetBeforeValidatingTheFailedVersion() {
        IntegrationMapper integrationMapper = mock(IntegrationMapper.class);
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        IllegalStateException stopAfterDatasetLock = new IllegalStateException("stop after dataset lock");
        when(integrationMapper.findOntologyMapping(projectId, mappingId)).thenReturn(Optional.of(readyMapping()));
        org.mockito.Mockito.doThrow(stopAfterDatasetLock).when(runtimeMapper).lockDataset(projectId, datasetId);
        MappingHydrationService service = new MappingHydrationService(
                integrationMapper,
                runtimeMapper,
                mock(DatasetVersionService.class),
                mock(FunnelRunService.class),
                mock(AuditEventService.class),
                mock(ProjectAuthorizationService.class),
                mock(UserAccountMapper.class),
                new ObjectMapper()
        );

        assertThatThrownBy(() -> service.restart(projectId, mappingId, versionId))
                .isSameAs(stopAfterDatasetLock);

        verify(runtimeMapper).lockDataset(projectId, datasetId);
        verify(runtimeMapper, never()).lockDatasetVersion(any(), any());
    }

    private OntologyMapping readyMapping() {
        OntologyMapping mapping = new OntologyMapping();
        mapping.setId(mappingId);
        mapping.setProjectId(projectId);
        mapping.setDatasetId(datasetId);
        mapping.setSchemaSnapshotId(UUID.randomUUID());
        mapping.setStatus(MappingStatus.ACTIVE);
        return mapping;
    }
}
