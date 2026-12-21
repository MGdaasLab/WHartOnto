package com.mgdaas.whartonto.ai.agent.tool;

public final class ModelingErrorCodes {
    public static final String TARGET_NOT_FOUND = "AI_TOOL_TARGET_NOT_FOUND";
    public static final String INVALID_REQUEST = "ONTOLOGY_INVALID_REQUEST";
    public static final String INVALID_DATA_TYPE = "ONTOLOGY_INVALID_DATA_TYPE";
    public static final String INVALID_CARDINALITY = "ONTOLOGY_INVALID_CARDINALITY";
    public static final String OBJECT_CODE_EXISTS = "ONTOLOGY_OBJECT_TYPE_CODE_EXISTS";
    public static final String PROPERTY_CODE_EXISTS = "ONTOLOGY_PROPERTY_CODE_EXISTS";
    public static final String LINK_CODE_EXISTS = "ONTOLOGY_LINK_TYPE_CODE_EXISTS";
    public static final String UNKNOWN_TOOL = "AI_TOOL_UNKNOWN";

    private ModelingErrorCodes() {
    }
}
