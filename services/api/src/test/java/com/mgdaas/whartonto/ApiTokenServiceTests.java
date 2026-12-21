package com.mgdaas.whartonto;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

/** ApiTokenService 的纯函数行为:令牌哈希稳定性。 */
class ApiTokenServiceTests {

    @Test
    void sha256HexIsStableAndHexEncoded() throws Exception {
        Method method = Class.forName("com.mgdaas.whartonto.identity.service.ApiTokenService")
                .getDeclaredMethod("sha256Hex", String.class);
        method.setAccessible(true);
        String hash = (String) method.invoke(null, "whonto_test");
        assertThat(hash).matches("[0-9a-f]{64}");
        assertThat(method.invoke(null, "whonto_test")).isEqualTo(hash);
        assertThat(method.invoke(null, "whonto_other")).isNotEqualTo(hash);
    }
}
