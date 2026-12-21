package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.agent.tool.ModelingValueConstraints;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ModelingValueConstraintsTests {
    @ParameterizedTest
    @CsvSource({
            "string, string",
            "STRING, string",
            "text, string",
            "varchar, string",
            "char, string",
            "number, number",
            "NUMBER, number",
            "int, number",
            "integer, number",
            "long, number",
            "float, number",
            "double, number",
            "decimal, number",
            "boolean, boolean",
            "BOOLEAN, boolean",
            "bool, boolean",
            "date, date",
            "DATE, date",
            "datetime, datetime",
            "DATETIME, datetime",
            "enum, enum",
            "ENUM, enum",
            "reference, reference",
            "REFERENCE, reference",
            "json, json",
            "JSON, json"
    })
    void normalizesSupportedDataTypes(String input, String expected) {
        assertThat(ModelingValueConstraints.normalizeDataType(input)).contains(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "money"})
    void rejectsUnsupportedDataTypes(String input) {
        assertThat(ModelingValueConstraints.normalizeDataType(input)).isEmpty();
    }

    @Test
    void rejectsNullDataType() {
        assertThat(ModelingValueConstraints.normalizeDataType(null)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "ONE_TO_ONE, ONE_TO_ONE",
            "one-to-one, ONE_TO_ONE",
            "ONE_TO_MANY, ONE_TO_MANY",
            "one to many, ONE_TO_MANY",
            "MANY_TO_ONE, MANY_TO_ONE",
            "many_to_one, MANY_TO_ONE",
            "MANY_TO_MANY, MANY_TO_MANY",
            "many-to-many, MANY_TO_MANY",
            "1:1, ONE_TO_ONE",
            "1:n, ONE_TO_MANY",
            "n:1, MANY_TO_ONE",
            "n:n, MANY_TO_MANY"
    })
    void normalizesSupportedCardinalities(String input, String expected) {
        assertThat(ModelingValueConstraints.normalizeCardinality(input)).contains(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "many"})
    void rejectsUnsupportedCardinalities(String input) {
        assertThat(ModelingValueConstraints.normalizeCardinality(input)).isEmpty();
    }

    @Test
    void rejectsNullCardinality() {
        assertThat(ModelingValueConstraints.normalizeCardinality(null)).isEmpty();
    }

    @Test
    void exposesStableSupportedValueDescriptions() {
        assertThat(ModelingValueConstraints.supportedDataTypes())
                .isEqualTo("string, number, boolean, date, datetime, enum, reference, json");
        assertThat(ModelingValueConstraints.supportedCardinalities())
                .isEqualTo("ONE_TO_ONE, ONE_TO_MANY, MANY_TO_ONE, MANY_TO_MANY");
    }

    @Test
    void exposesStableParameterDescriptions() {
        assertThat(ModelingValueConstraints.DATA_TYPE_PARAMETER_DESCRIPTION).isEqualTo(
                "Canonical data type: string, number, boolean, date, datetime, enum, reference, json"
                        + ". Clear aliases such as text, varchar, integer, decimal, and bool are accepted.");
        assertThat(ModelingValueConstraints.CARDINALITY_PARAMETER_DESCRIPTION).isEqualTo(
                "Canonical cardinality: ONE_TO_ONE, ONE_TO_MANY, MANY_TO_ONE, MANY_TO_MANY"
                        + ". Case, hyphen, spaces, and 1:1/1:n/n:1/n:n variants are accepted.");
    }
}
