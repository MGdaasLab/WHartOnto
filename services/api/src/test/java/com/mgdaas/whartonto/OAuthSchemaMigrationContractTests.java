package com.mgdaas.whartonto;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WHONTO-103 内置 OAuth2 授权服务器:V57/V58 迁移契约。
 * 防止误改已发布迁移,并锁定关键表结构与种子。
 */
class OAuthSchemaMigrationContractTests {

    @Test
    void migrationCreatesOAuth2ServerTables() throws Exception {
        String migration = migrationText("db/migration/V57__add_builtin_oauth2_authorization_server.sql");

        assertThat(migration).contains("CREATE TABLE oauth_client");
        assertThat(migration).contains("CREATE TABLE oauth_authorization");
        assertThat(migration).contains("CREATE TABLE oauth_consent");
        assertThat(migration).contains("CREATE TABLE oauth_signing_key");
        assertThat(migration).contains("CREATE INDEX idx_oauth_authorization_client_principal");
    }

    @Test
    void migrationSeedsDemoPublicClientAndAdminMenuItem() throws Exception {
        String migration = migrationText("db/migration/V57__add_builtin_oauth2_authorization_server.sql");

        assertThat(migration).contains("'whartonto-mcp-demo'");
        assertThat(migration).contains("'authorization_code,refresh_token'");
        assertThat(migration).contains("system_menu_item");
        assertThat(migration).contains("'oauth-clients'");
        assertThat(migration).contains("'/system/oauth-clients'");
    }

    @Test
    void clientSecretIsHashedNotPlaintext() throws Exception {
        String migration = migrationText("db/migration/V57__add_builtin_oauth2_authorization_server.sql");

        assertThat(migration).contains("client_secret_hash VARCHAR(256)");
        // 凭据值列存 SHA-256 摘要,长度对齐 CHAR(64)
        assertThat(migration).contains("authorization_code_value_hash VARCHAR(64)");
        assertThat(migration).contains("access_token_value_hash VARCHAR(64)");
        assertThat(migration).contains("refresh_token_value_hash VARCHAR(64)");
    }

    @Test
    void migrationRetiresOauthClientsMenuItem() throws Exception {
        String migration = migrationText("db/migration/V58__retire_oauth_clients_menu_item.sql");

        assertThat(migration).contains("DELETE FROM system_menu_item WHERE item_key = 'oauth-clients';");
    }

    private String migrationText(String location) throws Exception {
        Resource resource = new PathMatchingResourcePatternResolver().getResource("classpath:" + location);
        try (InputStream input = resource.getInputStream();
             BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            return reader.lines().collect(Collectors.joining("\n"));
        }
    }
}
