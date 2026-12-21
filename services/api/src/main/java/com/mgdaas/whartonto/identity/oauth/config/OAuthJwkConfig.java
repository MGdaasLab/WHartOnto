package com.mgdaas.whartonto.identity.oauth.config;

import com.mgdaas.whartonto.identity.oauth.service.OAuthSigningKeyService;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.UUID;

/**
 * 内置授权服务器 JWK 来源:单一持久化 RSA 密钥,RS256 签名。
 */
@Configuration
public class OAuthJwkConfig {

    @Bean
    public JWKSource<SecurityContext> jwkSource(OAuthSigningKeyService signingKeyService) {
        RSAKey rsaKey = new RSAKey.Builder(signingKeyService.publicKey())
                .privateKey(signingKeyService.privateKey())
                .keyID(signingKeyService.keyId())
                .build();
        return new ImmutableJWKSet<>(new JWKSet(rsaKey));
    }
}
