package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.api.UpdateAiProviderConfigRequest;
import com.mgdaas.whartonto.ai.api.UpdateAiProviderModelRequest;
import com.mgdaas.whartonto.ai.mapper.AiProviderConfigMapper;
import com.mgdaas.whartonto.ai.model.AiProviderConfig;
import com.mgdaas.whartonto.ai.service.AiProviderConfigService;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.service.ProjectService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AiProviderConfigServiceTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Mock
    private AiProviderConfigMapper mapper;

    @Mock
    private ProjectService projectService;

    @Mock
    private AuditEventService auditEventService;

    private AiProviderConfigService service;

    @BeforeEach
    void setUp() {
        service = new AiProviderConfigService(mapper, projectService, auditEventService);
        CurrentUserContext.set(new CurrentUser(USER_ID, "admin", "Admin", "admin@whartonto.local", 0));
    }

    @AfterEach
    void tearDown() {
        CurrentUserContext.clear();
    }

    @Test
    void createProviderMapsWriteTimeDuplicateKeyConflictsToControlledValidationError() {
        doNothing().when(projectService).requirePermission(PROJECT_ID, ProjectPermission.AI_CONFIG_MANAGE);
        when(mapper.countByProjectAndName(eq(PROJECT_ID), eq("DeepSeek"), any(UUID.class))).thenReturn(0);
        when(mapper.clearProjectDefaults(PROJECT_ID)).thenReturn(0);
        doThrow(new DuplicateKeyException("duplicate ai_provider_model natural key"))
                .when(mapper).insertModel(any());

        assertThatThrownBy(() -> service.createProvider(PROJECT_ID, validRequest()))
                .isInstanceOf(AppException.class)
                .satisfies(throwable -> {
                    AppException appException = (AppException) throwable;
                    assertThat(appException.getErrorCode()).isEqualTo("AI_PROVIDER_CONFIG_INVALID");
                });

        verify(projectService).requirePermission(PROJECT_ID, ProjectPermission.AI_CONFIG_MANAGE);
        verify(mapper).insertProvider(any(AiProviderConfig.class));
    }

    private UpdateAiProviderConfigRequest validRequest() {
        return new UpdateAiProviderConfigRequest(
                "DeepSeek",
                "deepseek",
                true,
                "https://api.deepseek.example/v1",
                "sk-secret",
                false,
                60,
                true,
                List.of(new UpdateAiProviderModelRequest(
                        null,
                        "DeepSeek Chat",
                        "deepseek-chat",
                        true,
                        true,
                        10
                ))
        );
    }
}
