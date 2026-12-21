package com.mgdaas.whartonto;

import com.mgdaas.whartonto.identity.config.AuthProperties;
import com.mgdaas.whartonto.identity.mapper.OAuthAuthorizationMapper;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.UserAccount;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.service.ApiTokenService;
import com.mgdaas.whartonto.mcp.McpJwtAuthenticator;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * McpJwtAuthenticator 单测(WHONTO-103 内置授权服务器):
 * 本地 RSA 密钥对签发/验签,issuer 固定为本机授权服务器;
 * 覆盖 验签通过/security_version 不一致(吊销联动)/授权记录被删(撤销联动)/
 * 授权记录属于他人/签名篡改/过期/用户不存在/issuer 不匹配。
 */
class McpJwtAuthenticatorTests {

    private static final String ISSUER = "http://localhost:8080";

    private static RSAKey rsaJwk;
    private static JWSSigner signer;
    private static JwtDecoder decoder;

    private UserAccountMapper userAccountMapper;
    private OAuthAuthorizationMapper authorizationMapper;
    private McpJwtAuthenticator authenticator;
    private UUID userId;

    @BeforeAll
    static void generateKeys() throws Exception {
        rsaJwk = new RSAKeyGenerator(2048).keyID("test-key").generate();
        signer = new RSASSASigner(rsaJwk.toRSAPrivateKey());
        decoder = buildDecoder();
    }

    private static JwtDecoder buildDecoder() throws com.nimbusds.jose.JOSEException {
        NimbusJwtDecoder nimbusDecoder = NimbusJwtDecoder
                .withPublicKey(rsaJwk.toRSAPublicKey()).build();
        nimbusDecoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        return nimbusDecoder;
    }

    @BeforeEach
    void setUp() {
        userAccountMapper = Mockito.mock(UserAccountMapper.class);
        authorizationMapper = Mockito.mock(OAuthAuthorizationMapper.class);
        AuthProperties properties = new AuthProperties();
        authenticator = new McpJwtAuthenticator(userAccountMapper, authorizationMapper, properties, decoder);
        userId = UUID.randomUUID();
    }

    @Test
    void validBuiltinJwtMapsToCurrentUser() throws Exception {
        UserAccount user = user(3);
        when(userAccountMapper.findActiveById(userId)).thenReturn(Optional.of(user));
        stubAuthorizationPresent(userId.toString());

        String jwt = signJwt(ISSUER, userId.toString(), 3, 60);
        Optional<CurrentUser> result = authenticator.authenticate(jwt);

        assertThat(result).isPresent();
        assertThat(result.get().username()).isEqualTo("alice");
        assertThat(result.get().securityVersion()).isEqualTo(3);
    }

    @Test
    void securityVersionMismatchRevokesToken() throws Exception {
        // token 签发时 security_version=3,用户当前已是 4(改密/吊销)
        UserAccount user = user(4);
        when(userAccountMapper.findActiveById(userId)).thenReturn(Optional.of(user));
        stubAuthorizationPresent(userId.toString());

        String jwt = signJwt(ISSUER, userId.toString(), 3, 60);
        assertThat(authenticator.authenticate(jwt)).isEmpty();
    }

    @Test
    void revokedAuthorizationRecordInvalidatesToken() throws Exception {
        // 用户在「已授权应用」撤销:oauth_authorization 行被删,token 必须立即失效
        UserAccount user = user(3);
        when(userAccountMapper.findActiveById(userId)).thenReturn(Optional.of(user));
        when(authorizationMapper.findByTokenHash(anyString())).thenReturn(Optional.empty());

        String jwt = signJwt(ISSUER, userId.toString(), 3, 60);
        assertThat(authenticator.authenticate(jwt)).isEmpty();
    }

    @Test
    void authorizationRecordOfAnotherPrincipalIsRejected() throws Exception {
        // 哈希撞上他人的授权记录(sub 不匹配)同样拒绝
        UserAccount user = user(3);
        when(userAccountMapper.findActiveById(userId)).thenReturn(Optional.of(user));
        stubAuthorizationPresent(UUID.randomUUID().toString());

        String jwt = signJwt(ISSUER, userId.toString(), 3, 60);
        assertThat(authenticator.authenticate(jwt)).isEmpty();
    }

    @Test
    void missingSecurityVersionClaimIsAcceptedForClientCredentialsStyleTokens() throws Exception {
        UserAccount user = user(2);
        when(userAccountMapper.findActiveById(userId)).thenReturn(Optional.of(user));
        stubAuthorizationPresent(userId.toString());

        String jwt = signJwt(ISSUER, userId.toString(), null, 60);
        assertThat(authenticator.authenticate(jwt)).isPresent();
    }

    @Test
    void unknownUserIsRejected() throws Exception {
        when(userAccountMapper.findActiveById(any(UUID.class))).thenReturn(Optional.empty());

        String jwt = signJwt(ISSUER, UUID.randomUUID().toString(), 1, 60);
        assertThat(authenticator.authenticate(jwt)).isEmpty();
    }

    @Test
    void expiredJwtIsRejected() throws Exception {
        String jwt = signJwt(ISSUER, userId.toString(), 1, -60);
        assertThat(authenticator.authenticate(jwt)).isEmpty();
    }

    @Test
    void tamperedSignatureIsRejected() throws Exception {
        String jwt = signJwt(ISSUER, userId.toString(), 1, 60);
        String tampered = jwt.substring(0, jwt.length() - 6) + "XXXXXX";
        assertThat(authenticator.authenticate(tampered)).isEmpty();
    }

    @Test
    void foreignIssuerIsRejected() throws Exception {
        UserAccount user = user(3);
        when(userAccountMapper.findActiveById(userId)).thenReturn(Optional.of(user));
        stubAuthorizationPresent(userId.toString());

        String jwt = signJwt("http://evil.example.com", userId.toString(), 3, 60);
        assertThat(authenticator.authenticate(jwt)).isEmpty();
    }

    @Test
    void nonUuidSubjectIsRejected() throws Exception {
        String jwt = signJwt(ISSUER, "not-a-uuid", null, 60);
        assertThat(authenticator.authenticate(jwt)).isEmpty();
    }

    private void stubAuthorizationPresent(String principalName) {
        when(authorizationMapper.findByTokenHash(anyString())).thenReturn(Optional.of(
                Map.of("principal_name", principalName)));
    }

    private UserAccount user(int securityVersion) {
        UserAccount user = Mockito.mock(UserAccount.class);
        when(user.getId()).thenReturn(userId);
        when(user.getUsername()).thenReturn("alice");
        when(user.getDisplayName()).thenReturn("Alice");
        when(user.getEmail()).thenReturn("alice@example.com");
        when(user.getSecurityVersion()).thenReturn(securityVersion);
        return user;
    }

    private String signJwt(String issuer, String subject, Integer securityVersion, long ttlSeconds)
            throws Exception {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .subject(subject)
                .expirationTime(java.util.Date.from(java.time.Instant.now().plusSeconds(ttlSeconds)))
                .issueTime(java.util.Date.from(java.time.Instant.now().minusSeconds(5)));
        if (issuer != null) {
            claims.issuer(issuer);
        }
        if (securityVersion != null) {
            claims.claim("security_version", securityVersion);
        }
        SignedJWT signed = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(rsaJwk.getKeyID()).build(),
                claims.build());
        signed.sign(signer);
        return signed.serialize();
    }
}
