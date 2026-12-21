package com.mgdaas.whartonto.integration.adapter;

import com.mgdaas.whartonto.integration.model.DataSourceType;

public class DataSourceConfig {
    private DataSourceType type;
    private String configJson;
    private String externalRefJson;

    public DataSourceConfig() {
    }

    public DataSourceConfig(DataSourceType type, String configJson, String externalRefJson) {
        this.type = type;
        this.configJson = configJson;
        this.externalRefJson = externalRefJson;
    }

    public DataSourceType getType() { return type; }
    public void setType(DataSourceType type) { this.type = type; }
    public String getConfigJson() { return configJson; }
    public void setConfigJson(String configJson) { this.configJson = configJson; }
    public String getExternalRefJson() { return externalRefJson; }
    public void setExternalRefJson(String externalRefJson) { this.externalRefJson = externalRefJson; }
}
