package com.mgdaas.whartonto.integration.adapter;

import java.util.ArrayList;
import java.util.List;

public class DiscoveredSchema {
    private List<DiscoveredDataset> datasets = new ArrayList<>();
    private String rawSchemaJson;

    public DiscoveredSchema() {
    }

    public DiscoveredSchema(List<DiscoveredDataset> datasets, String rawSchemaJson) {
        this.datasets = datasets;
        this.rawSchemaJson = rawSchemaJson;
    }

    public List<DiscoveredDataset> getDatasets() { return datasets; }
    public void setDatasets(List<DiscoveredDataset> datasets) { this.datasets = datasets; }
    public String getRawSchemaJson() { return rawSchemaJson; }
    public void setRawSchemaJson(String rawSchemaJson) { this.rawSchemaJson = rawSchemaJson; }
}
