package com.mgdaas.whartonto;

import com.mgdaas.whartonto.identity.oauth.service.OAuthSigningKeyService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 内置授权服务器签名密钥:首次生成并持久化,重启后加载同一把密钥,
 * 保证已签发 JWT 在进程重启/多实例下仍可验签。
 */
@SpringBootTest
@ActiveProfiles("test")
class OAuthSigningKeyServiceTests {

    @Autowired
    private OAuthSigningKeyService signingKeyService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void generatesAndPersistsRsaKeyOnFirstUse() {
        jdbcTemplate.update("DELETE FROM oauth_signing_key");
        signingKeyService.reload();

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM oauth_signing_key WHERE id = ?", Integer.class, OAuthSigningKeyService.KEY_ID);
        assertThat(rows).isEqualTo(1);

        String algorithm = jdbcTemplate.queryForObject(
                "SELECT algorithm FROM oauth_signing_key WHERE id = ?", String.class, OAuthSigningKeyService.KEY_ID);
        assertThat(algorithm).isEqualTo("RSA");

        assertThat(signingKeyService.publicKey().getAlgorithm()).isEqualTo("RSA");
        assertThat(signingKeyService.publicKey().getModulus().bitLength()).isGreaterThanOrEqualTo(2048);
        assertThat(signingKeyService.keyId()).isEqualTo("whartonto-oauth-1");
    }

    @Test
    void reloadsSameKeyAfterRestart() {
        jdbcTemplate.update("DELETE FROM oauth_signing_key");
        signingKeyService.reload();
        String firstModulus = signingKeyService.publicKey().getModulus().toString();

        // 模拟重启:清空内存缓存,仅从库加载
        signingKeyService.reload();
        assertThat(signingKeyService.publicKey().getModulus().toString()).isEqualTo(firstModulus);
    }
}
