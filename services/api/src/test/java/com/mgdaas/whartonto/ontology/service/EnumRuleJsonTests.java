package com.mgdaas.whartonto.ontology.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EnumRuleJsonTests {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void renamesLegacyValuesKeyToEnumValuesForEnumProperties() {
        String result = EnumRuleJson.normalize("enum", "{\"values\":[\"A\",\"B\"]}", mapper);
        assertThat(result).isEqualTo("{\"enumValues\":[\"A\",\"B\"]}");
    }

    @Test
    void keepsCanonicalEnumValuesUntouched() {
        String json = "{\"enumValues\":[\"待审\",\"已审\"]}";
        assertThat(EnumRuleJson.normalize("enum", json, mapper)).isEqualTo(json);
    }

    @Test
    void prefersEnumValuesWhenBothKeysPresent() {
        String result = EnumRuleJson.normalize("enum", "{\"values\":[\"A\"],\"enumValues\":[\"B\"]}", mapper);
        assertThat(result).isEqualTo("{\"enumValues\":[\"B\"]}");
    }

    @Test
    void preservesSiblingFieldsWhileRenaming() {
        String result = EnumRuleJson.normalize("enum", "{\"values\":[\"X\"],\"maxCount\":3}", mapper);
        assertThat(result).isEqualTo("{\"maxCount\":3,\"enumValues\":[\"X\"]}");
    }

    @Test
    void leavesNonEnumDataTypesAlone() {
        String json = "{\"values\":[1,2,3]}";
        assertThat(EnumRuleJson.normalize("string", json, mapper)).isEqualTo(json);
        assertThat(EnumRuleJson.normalize(null, json, mapper)).isEqualTo(json);
    }

    @Test
    void ignoresNonArrayValuesKey() {
        String json = "{\"values\":\"not-an-array\"}";
        assertThat(EnumRuleJson.normalize("enum", json, mapper)).isEqualTo(json);
    }

    @Test
    void toleratesCaseInsensitiveDataType() {
        String result = EnumRuleJson.normalize("ENUM", "{\"values\":[\"A\"]}", mapper);
        assertThat(result).isEqualTo("{\"enumValues\":[\"A\"]}");
    }

    @Test
    void fallsBackToOriginalOnInvalidJson() {
        String json = "{not-json";
        assertThat(EnumRuleJson.normalize("enum", json, mapper)).isEqualTo(json);
    }

    @Test
    void passesThroughNullAndBlank() {
        assertThat(EnumRuleJson.normalize("enum", null, mapper)).isNull();
        assertThat(EnumRuleJson.normalize("enum", "  ", mapper)).isEqualTo("  ");
    }
}
