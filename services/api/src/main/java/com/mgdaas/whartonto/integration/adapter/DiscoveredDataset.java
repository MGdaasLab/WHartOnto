package com.mgdaas.whartonto.integration.adapter;

import java.util.ArrayList;
import java.util.List;

public class DiscoveredDataset {
    private String code;
    private String name;
    private String datasetType;
    private String externalName;
    private String locatorJson;
    private List<DiscoveredField> fields = new ArrayList<>();

    public DiscoveredDataset() {
    }

    public DiscoveredDataset(String code, String name, String datasetType, String externalName, List<DiscoveredField> fields) {
        this(code, name, datasetType, externalName, "{}", fields);
    }

    public DiscoveredDataset(String code, String name, String datasetType, String externalName, String locatorJson, List<DiscoveredField> fields) {
        this.code = code;
        this.name = name;
        this.datasetType = datasetType;
        this.externalName = externalName;
        this.locatorJson = locatorJson;
        this.fields = fields;
    }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDatasetType() { return datasetType; }
    public void setDatasetType(String datasetType) { this.datasetType = datasetType; }
    public String getExternalName() { return externalName; }
    public void setExternalName(String externalName) { this.externalName = externalName; }
    public String getLocatorJson() { return locatorJson; }
    public void setLocatorJson(String locatorJson) { this.locatorJson = locatorJson; }
    public List<DiscoveredField> getFields() { return fields; }
    public void setFields(List<DiscoveredField> fields) { this.fields = fields; }
}
