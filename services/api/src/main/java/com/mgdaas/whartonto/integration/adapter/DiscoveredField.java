package com.mgdaas.whartonto.integration.adapter;

public class DiscoveredField {
    private String code;
    private String name;
    private String dataType;
    private boolean nullable;
    private int ordinal;
    private String rawType;

    public DiscoveredField() {
    }

    public DiscoveredField(String code, String name, String dataType, boolean nullable, int ordinal, String rawType) {
        this.code = code;
        this.name = name;
        this.dataType = dataType;
        this.nullable = nullable;
        this.ordinal = ordinal;
        this.rawType = rawType;
    }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDataType() { return dataType; }
    public void setDataType(String dataType) { this.dataType = dataType; }
    public boolean isNullable() { return nullable; }
    public void setNullable(boolean nullable) { this.nullable = nullable; }
    public int getOrdinal() { return ordinal; }
    public void setOrdinal(int ordinal) { this.ordinal = ordinal; }
    public String getRawType() { return rawType; }
    public void setRawType(String rawType) { this.rawType = rawType; }
}
