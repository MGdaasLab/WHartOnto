package com.mgdaas.whartonto;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class AuthzOutboxMapperContractTests {
    @Test
    void postgresLockReturnsIntegerAfterAcquiringVoidLock() throws Exception {
        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("mapper/authz/AuthzOutboxMapper.xml")) {
            assertThat(stream).isNotNull();
            String mapper = new String(stream.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(mapper).containsPattern(
                    "(?s)<select id=\"lockAggregate\" databaseId=\"postgresql\" resultType=\"int\">"
                            + "\\s*SELECT 1\\s+FROM pg_advisory_xact_lock\\(");
        }
    }
}
