package com.mgdaas.whartonto.integration.service;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.DataSource;
import com.mgdaas.whartonto.integration.model.DataSourceSecret;
import com.mgdaas.whartonto.integration.secret.DataSourceConfigSplitter;
import com.mgdaas.whartonto.integration.secret.DataSourceSecretCipher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class DataSourceSecretService {
    private static final String SECRET_FORMAT = "AES_GCM_V1";
    private static final int KEY_VERSION = 1;

    private final IntegrationMapper integrationMapper;
    private final DataSourceSecretCipher cipher;
    private final DataSourceConfigSplitter configSplitter;

    public DataSourceSecretService(
            IntegrationMapper integrationMapper,
            DataSourceSecretCipher cipher,
            DataSourceConfigSplitter configSplitter
    ) {
        this.integrationMapper = integrationMapper;
        this.cipher = cipher;
        this.configSplitter = configSplitter;
    }

    @Transactional
    public void replaceSecrets(UUID projectId, UUID dataSourceId, Map<String, String> plaintextSecrets) {
        integrationMapper.deleteDataSourceSecrets(projectId, dataSourceId);
        LocalDateTime now = LocalDateTime.now();
        plaintextSecrets.forEach((secretKey, plaintext) -> integrationMapper.upsertDataSourceSecret(
                new DataSourceSecret(
                        UUID.randomUUID(),
                        projectId,
                        dataSourceId,
                        secretKey,
                        cipher.encrypt(projectId, dataSourceId, secretKey, plaintext),
                        SECRET_FORMAT,
                        KEY_VERSION,
                        now,
                        now
                )
        ));
    }

    public Map<String, String> decryptSecrets(UUID projectId, UUID dataSourceId) {
        Map<String, String> secrets = new LinkedHashMap<>();
        for (DataSourceSecret stored : integrationMapper.findDataSourceSecrets(projectId, dataSourceId)) {
            if (!SECRET_FORMAT.equals(stored.getSecretFormat()) || !Integer.valueOf(KEY_VERSION).equals(stored.getKeyVersion())) {
                throw new AppException(
                        "DATA_SOURCE_SECRET_FORMAT_UNSUPPORTED",
                        "Data source secret format is unsupported"
                );
            }
            secrets.put(
                    stored.getSecretKey(),
                    cipher.decrypt(projectId, dataSourceId, stored.getSecretKey(), stored.getSecretRef())
            );
        }
        return secrets;
    }

    public String reconstructConfig(DataSource source) {
        return configSplitter.merge(
                source.getConfigJson(),
                decryptSecrets(source.getProjectId(), source.getId())
        );
    }
}
