package com.mgdaas.whartonto.integration.secret;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.integration.config.DataSourceSecretProperties;
import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DataSourceSecretCipherTests {
    private static final String TEST_KEY = Base64.getEncoder().encodeToString(new byte[32]);

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final DataSourceSecretCipher cipher = new DataSourceSecretCipher(properties(TEST_KEY), objectMapper);

    @Test
    void encryptsWithoutEmbeddingPlaintextAndDecryptsWithMatchingContext() {
        UUID projectId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();

        String envelope = cipher.encrypt(projectId, sourceId, "password", "top-secret");

        assertThat(envelope).doesNotContain("top-secret");
        assertThat(cipher.decrypt(projectId, sourceId, "password", envelope)).isEqualTo("top-secret");
    }

    @Test
    void usesFreshInitializationVectorForEveryEncryption() {
        UUID projectId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();

        String first = cipher.encrypt(projectId, sourceId, "password", "top-secret");
        String second = cipher.encrypt(projectId, sourceId, "password", "top-secret");

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void rejectsCiphertextMovedToAnotherDataSource() {
        UUID projectId = UUID.randomUUID();
        UUID originalSourceId = UUID.randomUUID();
        String envelope = cipher.encrypt(projectId, originalSourceId, "password", "top-secret");

        assertThatThrownBy(() -> cipher.decrypt(projectId, UUID.randomUUID(), "password", envelope))
                .isInstanceOfSatisfying(AppException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo("DATA_SOURCE_SECRET_DECRYPTION_FAILED"));
    }

    @Test
    void rejectsUnsupportedEnvelopeVersion() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        String envelope = cipher.encrypt(projectId, sourceId, "password", "top-secret");
        var root = (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(envelope);
        root.put("version", 2);

        assertThatThrownBy(() -> cipher.decrypt(projectId, sourceId, "password", root.toString()))
                .isInstanceOfSatisfying(AppException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo("DATA_SOURCE_SECRET_FORMAT_UNSUPPORTED"));
    }

    @Test
    void rejectsMissingOrInvalidMasterKey() {
        DataSourceSecretCipher invalidCipher = new DataSourceSecretCipher(properties("invalid"), objectMapper);

        assertThatThrownBy(() -> invalidCipher.encrypt(
                UUID.randomUUID(), UUID.randomUUID(), "password", "value"))
                .isInstanceOfSatisfying(AppException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo("DATA_SOURCE_SECRET_KEY_INVALID"));
    }

    private DataSourceSecretProperties properties(String masterKey) {
        DataSourceSecretProperties properties = new DataSourceSecretProperties();
        properties.setMasterKey(masterKey);
        return properties;
    }
}
