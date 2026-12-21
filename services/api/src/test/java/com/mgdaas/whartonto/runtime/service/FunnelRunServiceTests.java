package com.mgdaas.whartonto.runtime.service;

import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.OntologyMapping;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.api.CreateFunnelRunRequest;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.DatasetVersion;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FunnelRunServiceTests {
    private final RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
    private final IntegrationMapper integrationMapper = mock(IntegrationMapper.class);
    private final FunnelPreflightService preflightService = mock(FunnelPreflightService.class);
    private final FunnelRunService service = new FunnelRunService(
            runtimeMapper,
            integrationMapper,
            preflightService,
            mock(DatasetVersionService.class),
            mock(ProjectAuthorizationService.class),
            mock(AuditEventService.class),
            mock(FunnelMetrics.class)
    );

    @Test
    void locksReferencedMappingBeforeNormalStartChecksForAnActiveRun() {
        UUID projectId = UUID.randomUUID();
        UUID datasetVersionId = UUID.randomUUID();
        UUID mappingId = UUID.randomUUID();
        AppException stop = new AppException("TEST_STOP", "stop after the lock-order assertion point");
        when(runtimeMapper.findDatasetVersion(projectId, datasetVersionId))
                .thenReturn(Optional.of(new DatasetVersion()));
        when(integrationMapper.lockOntologyMapping(projectId, mappingId))
                .thenReturn(Optional.of(new OntologyMapping()));
        when(runtimeMapper.findActiveFunnelRun(projectId, datasetVersionId, mappingId))
                .thenReturn(Optional.empty());
        when(preflightService.validate(projectId, datasetVersionId, mappingId)).thenThrow(stop);

        assertThatThrownBy(() -> service.create(projectId, new CreateFunnelRunRequest(datasetVersionId, mappingId)))
                .isSameAs(stop);

        InOrder order = inOrder(runtimeMapper, integrationMapper, preflightService);
        order.verify(runtimeMapper).lockDatasetVersion(projectId, datasetVersionId);
        order.verify(integrationMapper).lockOntologyMapping(projectId, mappingId);
        order.verify(runtimeMapper).findActiveFunnelRun(projectId, datasetVersionId, mappingId);
        order.verify(preflightService).validate(projectId, datasetVersionId, mappingId);
    }
}
