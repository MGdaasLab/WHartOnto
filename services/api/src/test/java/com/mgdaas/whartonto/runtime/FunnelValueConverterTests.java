package com.mgdaas.whartonto.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.runtime.service.FunnelDataException;
import com.mgdaas.whartonto.runtime.service.FunnelValueConverter;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FunnelValueConverterTests {
    private final FunnelValueConverter converter = new FunnelValueConverter(new ObjectMapper().findAndRegisterModules());

    @Test
    void normalizesIdentityValues() {
        assertThat(converter.identity("  customer-1  ", 3)).isEqualTo("customer-1");
        assertThat(converter.identity(new BigDecimal("001.2300"), 4)).isEqualTo("1.23");
        assertThatThrownBy(() -> converter.identity("   ", 5))
                .isInstanceOf(FunnelDataException.class)
                .hasMessageContaining("row 5");
    }

    @Test
    void convertsSupportedOntologyValues() {
        assertThat(converter.property("string", 42, 1, "name")).isEqualTo("42");
        assertThat(converter.property("enum", " ACTIVE ", 1, "status")).isEqualTo(" ACTIVE ");
        assertThat(converter.property("number", "12.50", 1, "amount")).isEqualTo(new BigDecimal("12.50"));
        assertThat(converter.property("number", BigInteger.valueOf(42), 1, "count")).isEqualTo(new BigDecimal("42"));
        assertThat(converter.property("boolean", "true", 1, "enabled")).isEqualTo(true);
        assertThat(converter.property("boolean", Boolean.FALSE, 1, "disabled")).isEqualTo(false);
        assertThat(converter.property("boolean", 1, 1, "active")).isEqualTo(true);
        assertThat(converter.property("date", LocalDate.of(2026, 7, 27), 1, "day")).isEqualTo("2026-07-27");
        assertThat(converter.property("datetime", OffsetDateTime.parse("2026-07-27T12:30:00+08:00"), 1, "at"))
                .isEqualTo("2026-07-27T12:30+08:00");
        assertThat(converter.property("json", "{\"b\":2,\"a\":1}", 1, "payload").toString())
                .isEqualTo("{\"b\":2,\"a\":1}");
        assertThat(converter.property("json", "42", 1, "scalar").toString()).isEqualTo("42");
    }

    @Test
    void convertsJdbcTemporalValuesAcrossCompatibleDateTypes() {
        assertThat(converter.property("date", Timestamp.valueOf("2026-07-27 23:30:00"), 1, "day"))
                .isEqualTo("2026-07-27");
        assertThat(converter.property("date", LocalDateTime.of(2026, 7, 27, 23, 30), 1, "day"))
                .isEqualTo("2026-07-27");
        assertThat(converter.property("date", OffsetDateTime.parse("2026-07-27T00:30:00+08:00"), 1, "day"))
                .isEqualTo("2026-07-27");
        assertThat(converter.property("date", Instant.parse("2026-07-27T00:30:00Z"), 1, "day"))
                .isEqualTo("2026-07-27");
        assertThat(converter.property("datetime", Date.valueOf("2026-07-27"), 1, "at"))
                .isEqualTo("2026-07-27T00:00:00Z");
        assertThat(converter.property("datetime", "2026-07-27", 1, "at"))
                .isEqualTo("2026-07-27T00:00:00Z");
    }

    @Test
    void rejectsMissingRequiredAndInvalidValues() {
        assertThat(converter.required("name", "string", null, 8)).isNull();
        assertThatThrownBy(() -> converter.required("name", "string", null, 8, true))
                .isInstanceOf(FunnelDataException.class)
                .hasMessageContaining("name")
                .hasMessageContaining("row 8");
        assertThatThrownBy(() -> converter.property("boolean", "maybe", 9, "enabled"))
                .isInstanceOf(FunnelDataException.class)
                .extracting(exception -> ((FunnelDataException) exception).getErrorCode())
                .isEqualTo("FUNNEL_VALUE_INVALID");
        assertThatThrownBy(() -> converter.property("boolean", new BigDecimal("1.5"), 9, "enabled"))
                .isInstanceOf(FunnelDataException.class);
        assertThatThrownBy(() -> converter.property("reference", "x", 1, "owner"))
                .isInstanceOf(FunnelDataException.class);
    }
}
