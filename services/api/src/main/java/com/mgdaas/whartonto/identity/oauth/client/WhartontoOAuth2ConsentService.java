package com.mgdaas.whartonto.identity.oauth.client;

import com.mgdaas.whartonto.identity.mapper.OAuthConsentMapper;
import com.mgdaas.whartonto.identity.oauth.service.JacksonOAuth2Mapper;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * SAS OAuth2AuthorizationConsentService 的 MyBatis 实现(WHONTO-103):
 * authorities 以逗号拼接的 SCOPE_x 字符串存储;registered_client_id 以 UUID 字符串出入库。
 */
@Component
public class WhartontoOAuth2ConsentService implements OAuth2AuthorizationConsentService {

    private final OAuthConsentMapper consentMapper;
    private final JacksonOAuth2Mapper jsonMapper;

    public WhartontoOAuth2ConsentService(OAuthConsentMapper consentMapper, JacksonOAuth2Mapper jsonMapper) {
        this.consentMapper = consentMapper;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void save(OAuth2AuthorizationConsent consent) {
        UUID registeredClientId = UUID.fromString(consent.getRegisteredClientId());
        Optional<Map<String, Object>> existing =
                consentMapper.findById(registeredClientId, consent.getPrincipalName());
        existing.ifPresent(row -> consentMapper.deleteById(registeredClientId, consent.getPrincipalName()));
        consentMapper.insert(
                registeredClientId,
                consent.getPrincipalName(),
                jsonMapper.serializeAuthorities(consent.getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority)
                        .collect(Collectors.toSet())));
    }

    @Override
    public void remove(OAuth2AuthorizationConsent consent) {
        consentMapper.deleteById(UUID.fromString(consent.getRegisteredClientId()), consent.getPrincipalName());
    }

    @Override
    public OAuth2AuthorizationConsent findById(String registeredClientId, String principalName) {
        return consentMapper.findById(UUID.fromString(registeredClientId), principalName)
                .map(row -> OAuth2AuthorizationConsent.withId(registeredClientId, principalName)
                        .authorities(set -> set.addAll(authoritiesOf(String.valueOf(
                                row.containsKey("authorities") ? row.get("authorities") : row.get("AUTHORITIES")))))
                        .build())
                .orElse(null);
    }

    private Set<GrantedAuthority> authoritiesOf(String joined) {
        return jsonMapper.deserializeAuthorities(joined).stream()
                .map(SimpleGrantedAuthority::new)
                .collect(Collectors.toUnmodifiableSet());
    }
}
