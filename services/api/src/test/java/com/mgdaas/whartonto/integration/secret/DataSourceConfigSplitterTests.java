package com.mgdaas.whartonto.integration.secret;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.integration.model.DataSourceType;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DataSourceConfigSplitterTests {
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final DataSourceConfigSplitter splitter = new DataSourceConfigSplitter(objectMapper);

    @Test
    void splitsDatabasePasswordAndPreservesOrdinaryFields() throws Exception {
        SplitDataSourceConfig split = splitter.split(
                DataSourceType.POSTGRES,
                """
                        {"host":"db","username":"app","password":"secret","sslMode":"require"}
                        """
        );

        assertThat(objectMapper.readTree(split.sanitizedConfigJson())).isEqualTo(objectMapper.readTree(
                "{\"host\":\"db\",\"username\":\"app\",\"sslMode\":\"require\"}"));
        assertThat(split.secrets()).containsExactly(Map.entry("password", "secret"));
        assertThat(objectMapper.readTree(splitter.merge(split.sanitizedConfigJson(), split.secrets())))
                .isEqualTo(objectMapper.readTree(
                        "{\"host\":\"db\",\"username\":\"app\",\"sslMode\":\"require\",\"password\":\"secret\"}"));
    }

    @Test
    void splitsRestAuthenticationValue() {
        SplitDataSourceConfig split = splitter.split(
                DataSourceType.REST_API,
                "{\"authType\":\"BEARER\",\"authHeader\":\"Authorization\",\"authValue\":\"token\"}"
        );

        assertThat(split.secrets()).containsExactly(Map.entry("authValue", "token"));
        assertThat(split.sanitizedConfigJson()).doesNotContain("token", "authValue");
    }

    @Test
    void splitsBothS3Credentials() {
        SplitDataSourceConfig split = splitter.split(
                DataSourceType.S3,
                "{\"bucket\":\"raw\",\"accessKeyId\":\"access-id\",\"secretAccessKey\":\"access-secret\"}"
        );

        assertThat(split.secrets()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "accessKeyId", "access-id",
                "secretAccessKey", "access-secret"
        ));
        assertThat(split.sanitizedConfigJson()).doesNotContain("access-id", "access-secret");
    }

    @Test
    void splitsSensitiveCustomParametersAndKeepsOrdinaryParameters() throws Exception {
        SplitDataSourceConfig split = splitter.split(
                DataSourceType.CUSTOM,
                """
                        {"endpoint":"https://example.test","password":"root-secret","parameters":{"region":"cn","apiToken":"token","client-id":"visible"}}
                        """
        );

        assertThat(split.secrets()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "password", "root-secret",
                "parameters.apiToken", "token"
        ));
        JsonNode sanitized = objectMapper.readTree(split.sanitizedConfigJson());
        assertThat(sanitized.path("parameters").path("region").asText()).isEqualTo("cn");
        assertThat(sanitized.path("parameters").path("client-id").asText()).isEqualTo("visible");
        assertThat(sanitized.path("parameters").has("apiToken")).isFalse();
    }

    @Test
    void ignoresEmptySensitiveValues() {
        SplitDataSourceConfig split = splitter.split(
                DataSourceType.POSTGRES,
                "{\"host\":\"db\",\"password\":\"\"}"
        );

        assertThat(split.secrets()).isEmpty();
        assertThat(split.sanitizedConfigJson()).doesNotContain("password");
    }
}
