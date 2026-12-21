package com.mgdaas.whartonto.runtime.search;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ObjectSearchIndexerTests {
    @Test
    void indexesCurrentPostgresRecordAndMarksEventProcessed() {
        RuntimeMapper mapper = mock(RuntimeMapper.class);
        ObjectSearchGateway gateway = mock(ObjectSearchGateway.class);
        ObjectSearchProperties properties = new ObjectSearchProperties();
        properties.setEnabled(true);
        UUID projectId = UUID.randomUUID();
        UUID objectId = UUID.randomUUID();
        ObjectSearchOutboxEvent event = new ObjectSearchOutboxEvent();
        event.setId(UUID.randomUUID());
        event.setProjectId(projectId);
        event.setObjectRecordId(objectId);
        event.setObjectVersion(2);
        event.setOperation("UPSERT");
        event.setCreatedAt(LocalDateTime.now());
        ObjectRecord record = new ObjectRecord();
        record.setId(objectId);
        record.setProjectId(projectId);
        record.setObjectTypeId(UUID.randomUUID());
        record.setPrimaryKey("C-1");
        record.setEffectiveProperties("{\"name\":\"Alpha\"}");
        record.setObjectVersion(2);
        record.setUpdatedAt(LocalDateTime.now());
        when(mapper.findDueObjectSearchOutbox(any(), anyInt())).thenReturn(List.of(event));
        when(mapper.findObjectsByIds(projectId, List.of(objectId))).thenReturn(List.of(record));

        new ObjectSearchIndexer(mapper, gateway, properties, new ObjectMapper()).poll();

        @SuppressWarnings("unchecked") ArgumentCaptor<List<ObjectSearchDocument>> documents = ArgumentCaptor.forClass(List.class);
        verify(gateway).bulk(documents.capture(), eq(List.of()));
        assertThat(documents.getValue()).singleElement().satisfies(document -> {
            assertThat(document.objectId()).isEqualTo(objectId);
            assertThat(document.searchText()).isEqualTo("Alpha");
        });
        verify(mapper).markObjectSearchOutboxProcessed(eq(List.of(event.getId())), any());
    }
}
