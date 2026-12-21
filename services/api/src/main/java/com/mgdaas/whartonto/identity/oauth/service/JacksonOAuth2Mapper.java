package com.mgdaas.whartonto.identity.oauth.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.jackson2.SecurityJackson2Modules;
import org.springframework.security.oauth2.server.authorization.jackson2.OAuth2AuthorizationServerJackson2Module;
import org.springframework.stereotype.Component;

import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * SAS OAuth2Authorization 的 attributes/metadata JSON 序列化。
 * 与官方 JdbcOAuth2AuthorizationService 保持一致:SecurityJackson2Modules(default typing
 * + Security mixins)+ SAS Jackson 模块;另注册 CurrentUserMixin —— SAS 会把
 * Authentication 的 principal 存入 attributes,必须允许 CurrentUser 反序列化。
 */
@Component
public class JacksonOAuth2Mapper {

    private final ObjectMapper objectMapper;

    public JacksonOAuth2Mapper() {
        ObjectMapper mapper = new ObjectMapper();
        ClassLoader classLoader = JacksonOAuth2Mapper.class.getClassLoader();
        List<com.fasterxml.jackson.databind.Module> securityModules =
                new ArrayList<>(SecurityJackson2Modules.getModules(classLoader));
        mapper.registerModules(securityModules);
        mapper.registerModule(new OAuth2AuthorizationServerJackson2Module());
        mapper.addMixIn(CurrentUser.class, CurrentUserMixin.class);
        this.objectMapper = mapper;
    }

    /** 允许 CurrentUser 以默认类型信息持久化/还原(Security 反序列化白名单);
     *  Principal.getName() 派生属性忽略。 */
    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    static abstract class CurrentUserMixin {
        @JsonCreator
        CurrentUserMixin(
                @JsonProperty("id") UUID id,
                @JsonProperty("username") String username,
                @JsonProperty("displayName") String displayName,
                @JsonProperty("email") String email,
                @JsonProperty("securityVersion") int securityVersion,
                @JsonProperty(value = "authStrategy", defaultValue = "LOCAL") String authStrategy) {
        }
    }

    public String write(Map<String, Object> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (Exception exception) {
            throw new IllegalStateException("OAuth2 attribute serialization failed", exception);
        }
    }

    public Map<String, Object> read(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception exception) {
            throw new IllegalStateException("OAuth2 attribute deserialization failed: "
                    + exception + " <<< json=" + json, exception);
        }
    }

    public String serializeAuthorities(Set<String> authorities) {
        return authorities.stream().sorted().collect(Collectors.joining(","));
    }

    public Set<String> deserializeAuthorities(String joined) {
        if (joined == null || joined.isBlank()) {
            return Set.of();
        }
        return java.util.Arrays.stream(joined.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }
}
