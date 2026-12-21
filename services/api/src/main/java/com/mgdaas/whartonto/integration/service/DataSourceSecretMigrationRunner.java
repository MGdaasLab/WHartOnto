package com.mgdaas.whartonto.integration.service;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.DataSource;
import com.mgdaas.whartonto.integration.secret.DataSourceConfigSplitter;
import com.mgdaas.whartonto.integration.secret.SplitDataSourceConfig;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

@Component
@Order(Ordered.LOWEST_PRECEDENCE - 1)
public class DataSourceSecretMigrationRunner implements ApplicationRunner {
    private static final int CURRENT_CONFIG_VERSION = 2;

    private final IntegrationMapper integrationMapper;
    private final DataSourceConfigSplitter configSplitter;
    private final DataSourceSecretService secretService;
    private final TransactionTemplate transactionTemplate;

    public DataSourceSecretMigrationRunner(
            IntegrationMapper integrationMapper,
            DataSourceConfigSplitter configSplitter,
            DataSourceSecretService secretService,
            TransactionTemplate transactionTemplate
    ) {
        this.integrationMapper = integrationMapper;
        this.configSplitter = configSplitter;
        this.secretService = secretService;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        migratePlaintextSecrets();
    }

    public void migratePlaintextSecrets() {
        try {
            for (DataSource source : integrationMapper.findDataSourcesForSecretMigration()) {
                transactionTemplate.executeWithoutResult(status -> migrateSource(source));
            }
        } catch (RuntimeException exception) {
            throw new AppException(
                    "DATA_SOURCE_SECRET_MIGRATION_FAILED",
                    "Data source secret migration failed"
            );
        }
    }

    private void migrateSource(DataSource source) {
        SplitDataSourceConfig split = configSplitter.split(source.getType(), source.getConfigJson());
        if (!split.secrets().isEmpty()) {
            secretService.replaceSecrets(source.getProjectId(), source.getId(), split.secrets());
        }
        int updated = integrationMapper.updateDataSourceSanitizedConfig(
                source.getProjectId(),
                source.getId(),
                split.sanitizedConfigJson(),
                CURRENT_CONFIG_VERSION,
                LocalDateTime.now()
        );
        if (updated != 1) {
            throw new AppException("DATA_SOURCE_NOT_FOUND", "Data source not found");
        }
    }
}
