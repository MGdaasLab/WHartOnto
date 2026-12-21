package com.mgdaas.whartonto.authz.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WHONTO-38 Task 4: PropertyOutputSanitizer 纯单元测试。
 *
 * 遮蔽语义（binding）：View-DENY 属性值替换为固定 "***"（TextNode），key 保留；
 * unrestricted / 空 deny 集 / null 输入直通原实例（零开销）；遮蔽前深拷贝，绝不就地修改输入节点。
 */
class PropertyOutputSanitizerTests {

    private final PropertyOutputSanitizer sanitizer = new PropertyOutputSanitizer();
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void unrestrictedProfileReturnsInputInstanceUnchanged() throws Exception {
        JsonNode properties = mapper.readTree("{\"kind\":\"order\",\"bank_account\":\"6222\"}");

        JsonNode sanitized = sanitizer.sanitizeProperties(properties, DataAccessProfile.unrestrictedProfile());

        assertThat(sanitized).isSameAs(properties);
        assertThat(sanitized.path("bank_account").asText()).isEqualTo("6222");
    }

    @Test
    void emptyDenyCodeSetReturnsInputInstanceUnchanged() throws Exception {
        JsonNode properties = mapper.readTree("{\"kind\":\"order\",\"bank_account\":\"6222\"}");
        DataAccessProfile profile = new DataAccessProfile(
                false, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of());

        JsonNode sanitized = sanitizer.sanitizeProperties(properties, profile);

        assertThat(sanitized).isSameAs(properties);
    }

    @Test
    void deniedCodeIsMaskedKeyKeptAndOthersUntouched() throws Exception {
        JsonNode properties = mapper.readTree("{\"kind\":\"order\",\"bank_account\":\"6222\",\"rank\":3}");
        DataAccessProfile profile = restricted("bank_account");

        JsonNode sanitized = sanitizer.sanitizeProperties(properties, profile);

        assertThat(sanitized).isNotSameAs(properties);
        // key 保留，值为固定遮蔽文本
        assertThat(sanitized.has("bank_account")).isTrue();
        assertThat(sanitized.path("bank_account").asText()).isEqualTo("***");
        // 其余属性不受影响
        assertThat(sanitized.path("kind").asText()).isEqualTo("order");
        assertThat(sanitized.path("rank").isNumber()).isTrue();
        assertThat(sanitized.path("rank").asInt()).isEqualTo(3);
        // 输入节点不被就地修改（缓存/存储侧不受污染）
        assertThat(properties.path("bank_account").asText()).isEqualTo("6222");
    }

    @Test
    void jsonTypedDeniedPropertyIsMaskedAsWholeValue() throws Exception {
        JsonNode properties = mapper.readTree(
                "{\"kind\":\"order\",\"profile\":{\"a\":1,\"b\":[2,3]}}");
        DataAccessProfile profile = restricted("profile");

        JsonNode sanitized = sanitizer.sanitizeProperties(properties, profile);

        // json 类型属性整体值替换为 "***"，不做部分遮蔽
        assertThat(sanitized.path("profile").isTextual()).isTrue();
        assertThat(sanitized.path("profile").asText()).isEqualTo("***");
        assertThat(sanitized.path("kind").asText()).isEqualTo("order");
    }

    @Test
    void denyCodeAbsentFromPayloadReturnsInputInstance() throws Exception {
        JsonNode properties = mapper.readTree("{\"kind\":\"order\"}");
        DataAccessProfile profile = restricted("bank_account");

        JsonNode sanitized = sanitizer.sanitizeProperties(properties, profile);

        assertThat(sanitized).isSameAs(properties);
    }

    @Test
    void nullPropertiesPassThroughUntouched() {
        assertThat(sanitizer.sanitizeProperties(null, restricted("bank_account"))).isNull();
    }

    @Test
    void lineageValueMaskedOnlyForDeniedPropertyCode() throws Exception {
        DataAccessProfile profile = restricted("bank_account");
        JsonNode secret = mapper.readTree("\"6222000011112222\"");
        JsonNode open = mapper.readTree("\"order\"");

        // lineage 值与属性同 View 语义：deny code 对应贡献值遮蔽
        assertThat(sanitizer.sanitizeLineageValue("bank_account", secret, profile).asText())
                .isEqualTo("***");
        // 非受限 code 原样返回（同实例）
        assertThat(sanitizer.sanitizeLineageValue("kind", open, profile)).isSameAs(open);
        // unrestricted 直通
        assertThat(sanitizer.sanitizeLineageValue("bank_account", secret, DataAccessProfile.unrestrictedProfile()))
                .isSameAs(secret);
    }

    private DataAccessProfile restricted(String... denyCodes) {
        return new DataAccessProfile(
                false, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(denyCodes), Set.of(), Set.of());
    }
}
