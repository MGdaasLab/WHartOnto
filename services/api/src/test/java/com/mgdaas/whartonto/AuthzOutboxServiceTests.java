package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.authz.outbox.AuthzOutboxEvent;
import com.mgdaas.whartonto.authz.outbox.AuthzOutboxMapper;
import com.mgdaas.whartonto.authz.outbox.AuthzOutboxService;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.HashMap;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class AuthzOutboxServiceTests {
    @Test
    void appendsMonotonicEventWithSanitizedPayload() {
        AuthzOutboxMapper mapper = mock(AuthzOutboxMapper.class);
        when(mapper.nextSequence(eq("PROJECT_AUTHORIZATION"), any())).thenReturn(4L);
        AuthzOutboxService service = new AuthzOutboxService(mapper, new ObjectMapper());
        UUID projectId = UUID.randomUUID();

        AuthzOutboxEvent event = service.append(AuthzOutboxService.PROJECT_AUTHORIZATION, projectId,
                "PROJECT_MEMBER_ADDED", Map.of("userId", "user-1"));

        assertThat(event.sequence()).isEqualTo(4L);
        assertThat(event.payload()).isEqualTo("{\"userId\":\"user-1\"}");
        verify(mapper).lockAggregate(AuthzOutboxService.PROJECT_AUTHORIZATION, projectId);
        verify(mapper).insert(event);
    }

    @Test
    void serializationFailureDoesNotInsertEvent() {
        AuthzOutboxMapper mapper = mock(AuthzOutboxMapper.class);
        AuthzOutboxService service = new AuthzOutboxService(mapper, new ObjectMapper());

        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () ->
                service.append(AuthzOutboxService.PROJECT_AUTHORIZATION, UUID.randomUUID(), "TEST", recursivePayload()));

        verify(mapper, never()).insert(any());
    }

    private Map<String, Object> recursivePayload() {
        Map<String, Object> payload = new HashMap<>();
        payload.put("self", payload);
        return payload;
    }
}
