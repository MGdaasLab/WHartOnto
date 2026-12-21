package com.mgdaas.whartonto.ai.agent.tool;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class ModelingValueConstraints {
    public static final String DATA_TYPE_VALUES =
            "string, number, boolean, date, datetime, enum, reference, json";
    public static final String CARDINALITY_VALUES =
            "ONE_TO_ONE, ONE_TO_MANY, MANY_TO_ONE, MANY_TO_MANY";
    public static final String DATA_TYPE_PARAMETER_DESCRIPTION =
            "Canonical data type: " + DATA_TYPE_VALUES
                    + ". Clear aliases such as text, varchar, integer, decimal, and bool are accepted.";
    public static final String CARDINALITY_PARAMETER_DESCRIPTION =
            "Canonical cardinality: " + CARDINALITY_VALUES
                    + ". Case, hyphen, spaces, and 1:1/1:n/n:1/n:n variants are accepted.";

    private static final Map<String, String> DATA_TYPE_ALIASES = Map.ofEntries(
            Map.entry("string", "string"),
            Map.entry("text", "string"),
            Map.entry("varchar", "string"),
            Map.entry("char", "string"),
            Map.entry("number", "number"),
            Map.entry("int", "number"),
            Map.entry("integer", "number"),
            Map.entry("long", "number"),
            Map.entry("float", "number"),
            Map.entry("double", "number"),
            Map.entry("decimal", "number"),
            Map.entry("boolean", "boolean"),
            Map.entry("bool", "boolean"),
            Map.entry("date", "date"),
            Map.entry("datetime", "datetime"),
            Map.entry("enum", "enum"),
            Map.entry("reference", "reference"),
            Map.entry("json", "json")
    );
    private static final Set<String> CANONICAL_CARDINALITIES = Set.of(
            "ONE_TO_ONE",
            "ONE_TO_MANY",
            "MANY_TO_ONE",
            "MANY_TO_MANY"
    );
    private static final Map<String, String> CARDINALITY_ABBREVIATIONS = Map.of(
            "1:1", "ONE_TO_ONE",
            "1:n", "ONE_TO_MANY",
            "n:1", "MANY_TO_ONE",
            "n:n", "MANY_TO_MANY"
    );

    private ModelingValueConstraints() {
    }

    public static Optional<String> normalizeDataType(Object value) {
        String input = ModelingValues.text(value).toLowerCase(Locale.ROOT);
        return Optional.ofNullable(DATA_TYPE_ALIASES.get(input));
    }

    public static Optional<String> normalizeCardinality(Object value) {
        String input = ModelingValues.text(value).toLowerCase(Locale.ROOT);
        String abbreviation = CARDINALITY_ABBREVIATIONS.get(input);
        if (abbreviation != null) {
            return Optional.of(abbreviation);
        }

        String canonical = input.toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_");
        return CANONICAL_CARDINALITIES.contains(canonical) ? Optional.of(canonical) : Optional.empty();
    }

    public static String supportedDataTypes() {
        return DATA_TYPE_VALUES;
    }

    public static String supportedCardinalities() {
        return CARDINALITY_VALUES;
    }
}
