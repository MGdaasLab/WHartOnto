package com.mgdaas.whartonto;

import com.mgdaas.whartonto.identity.oauth.client.JdbcOAuth2AuthorizationService;
import com.mgdaas.whartonto.identity.oauth.client.JdbcRegisteredClientRepository;
import com.mgdaas.whartonto.identity.oauth.client.WhartontoOAuth2ConsentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SAS 三大 SPI 的 MyBatis 实现契约:
 * RegisteredClient 往返、OAuth2Authorization(含 attributes JSON)往返与按 token 检索、Consent 存取。
 */
@SpringBootTest
@ActiveProfiles("test")
class OAuth2SpiRepositoryTests {

    private static final UUID CLIENT_ROW_ID = UUID.fromString("70000000-0000-0000-0000-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired
    private JdbcRegisteredClientRepository registeredClientRepository;

    @Autowired
    private JdbcOAuth2AuthorizationService authorizationService;

    @Autowired
    private WhartontoOAuth2ConsentService consentService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void clean() {
        jdbcTemplate.update("DELETE FROM oauth_authorization");
        jdbcTemplate.update("DELETE FROM oauth_consent");
        jdbcTemplate.update("DELETE FROM oauth_client WHERE id = ?", CLIENT_ROW_ID);
    }

    @Test
    void registeredClientRoundTripsThroughDatabase() {
        RegisteredClient client = RegisteredClient.withId(CLIENT_ROW_ID.toString())
                .clientId("whoc_test_client")
                .clientSecret("{noop}not-used")
                .clientName("测试客户端")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .redirectUri("http://localhost:9000/callback")
                .redirectUri("http://localhost:9001/callback")
                .scope("profile")
                .scope("mcp")
                .clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(true).build())
                .tokenSettings(TokenSettings.builder().accessTokenTimeToLive(Duration.ofSeconds(1800)).build())
                .build();
        registeredClientRepository.saveThrowingForTest(client);

        RegisteredClient loaded = registeredClientRepository.findByClientId("whoc_test_client");
        assertThat(loaded).isNotNull();
        assertThat(loaded.getId()).isEqualTo(CLIENT_ROW_ID.toString());
        assertThat(loaded.getClientName()).isEqualTo("测试客户端");
        assertThat(loaded.getRedirectUris()).containsExactlyInAnyOrder(
                "http://localhost:9000/callback", "http://localhost:9001/callback");
        assertThat(loaded.getScopes()).containsExactlyInAnyOrder("profile", "mcp");
        assertThat(loaded.getAuthorizationGrantTypes()).containsExactlyInAnyOrder(
                AuthorizationGrantType.AUTHORIZATION_CODE, AuthorizationGrantType.REFRESH_TOKEN);
        assertThat(loaded.getClientSettings().isRequireProofKey()).isTrue();
        assertThat(loaded.getClientSettings().isRequireAuthorizationConsent()).isTrue();
        assertThat(loaded.getTokenSettings().getAccessTokenTimeToLive()).isEqualTo(Duration.ofSeconds(1800));

        assertThat(registeredClientRepository.findById(CLIENT_ROW_ID.toString())).isNotNull();
    }

    @Test
    void disabledClientIsNotVisibleToTheAuthorizationServer() {
        registeredClientRepository.saveThrowingForTest(baseClient());
        jdbcTemplate.update("UPDATE oauth_client SET status = 'DISABLED' WHERE id = ?", CLIENT_ROW_ID);

        assertThat(registeredClientRepository.findByClientId("whoc_test_client")).isNull();
        assertThat(registeredClientRepository.findById(CLIENT_ROW_ID.toString())).isNull();
    }

    @Test
    void authorizationRoundTripsWithAttributesAndTokenLookup() {
        RegisteredClient client = baseClient();
        registeredClientRepository.saveThrowingForTest(client);

        String rawCode = "code-" + UUID.randomUUID();
        OAuth2Authorization authorization = OAuth2Authorization.withRegisteredClient(client)
                .id("auth-1")
                .principalName(ADMIN_ID.toString())
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizedScopes(Set.of("profile", "mcp"))
                .attribute("state", "state-abc")
                .token(new OAuth2AuthorizationCode(rawCode, Instant.now(), Instant.now().plus(5, ChronoUnit.MINUTES)))
                .build();
        authorizationService.save(authorization);

        OAuth2Authorization byCode = authorizationService.findByToken(rawCode,
                new OAuth2TokenType("authorization_code"));
        assertThat(byCode).isNotNull();
        assertThat(byCode.getId()).isEqualTo("auth-1");
        assertThat(byCode.getPrincipalName()).isEqualTo(ADMIN_ID.toString());
        assertThat(byCode.getAuthorizedScopes()).containsExactlyInAnyOrder("profile", "mcp");
        assertThat(byCode.<String>getAttribute("state")).isEqualTo("state-abc");
        assertThat(byCode.getToken(OAuth2AuthorizationCode.class)).isNotNull();

        assertThat(authorizationService.findByToken("code-nope",
                new OAuth2TokenType("authorization_code"))).isNull();

        authorizationService.remove(authorization);
        assertThat(authorizationService.findById("auth-1")).isNull();
    }

    @Test
    void consentSaveFindAndDelete() {
        RegisteredClient client = baseClient();
        registeredClientRepository.saveThrowingForTest(client);

        OAuth2AuthorizationConsent consent = OAuth2AuthorizationConsent
                .withId(CLIENT_ROW_ID.toString(), ADMIN_ID.toString())
                .authority(new SimpleGrantedAuthority("SCOPE_profile"))
                .authority(new SimpleGrantedAuthority("SCOPE_mcp"))
                .build();
        consentService.save(consent);

        OAuth2AuthorizationConsent loaded = consentService.findById(CLIENT_ROW_ID.toString(), ADMIN_ID.toString());
        assertThat(loaded).isNotNull();
        assertThat(loaded.getAuthorities()).extracting(Object::toString)
                .containsExactlyInAnyOrder("SCOPE_profile", "SCOPE_mcp");

        consentService.remove(consent);
        assertThat(consentService.findById(CLIENT_ROW_ID.toString(), ADMIN_ID.toString())).isNull();
    }

    private RegisteredClient baseClient() {
        return RegisteredClient.withId(CLIENT_ROW_ID.toString())
                .clientId("whoc_test_client")
                .clientName("测试客户端")
                .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("http://localhost:9000/callback")
                .scope("profile")
                .scope("mcp")
                .clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(true).build())
                .build();
    }
}
