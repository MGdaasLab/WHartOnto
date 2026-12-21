package com.mgdaas.whartonto.integration.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mgdaas.whartonto.integration.adapter.DiscoveredDataset;
import com.mgdaas.whartonto.integration.adapter.DiscoveredField;
import com.mgdaas.whartonto.integration.model.DataDataset;
import com.mgdaas.whartonto.integration.model.DataField;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 数据集 Schema 内容指纹: discover 落库前与数据集当前快照已持久化内容比对,
 * 内容未变则不发新快照版本(2026-10-27 设计)。
 * 发现侧与持久化侧共用同一规范化; 展示属性(name/ordinal)与 locator 键序不参与指纹。
 */
@Component
public class SchemaContentFingerprint {

    private final ObjectMapper objectMapper;

    public SchemaContentFingerprint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String ofDiscovered(DiscoveredDataset dataset) {
        List<String> entries = new ArrayList<>();
        for (DiscoveredField field : nullToEmpty(dataset.getFields())) {
            entries.add(fieldEntry(field.getCode(), field.getDataType(), field.isNullable(), field.getRawType()));
        }
        return datasetEntry(dataset.getDatasetType(), dataset.getLocatorJson(), entries);
    }

    public String ofPersisted(DataDataset dataset, List<DataField> fields) {
        List<String> entries = new ArrayList<>();
        for (DataField field : fields == null ? List.<DataField>of() : fields) {
            entries.add(fieldEntry(
                    field.getCode(),
                    field.getDataType(),
                    field.getNullable() != null && field.getNullable(),
                    field.getRawType()
            ));
        }
        return datasetEntry(dataset.getDatasetType(), dataset.getLocatorJson(), entries);
    }

    private String datasetEntry(String datasetType, String locatorJson, List<String> fieldEntries) {
        Collections.sort(fieldEntries);
        return "type=" + normalizeType(datasetType)
                + "|locator=" + canonicalLocator(locatorJson)
                + "|fields=" + String.join(",", fieldEntries);
    }

    private String fieldEntry(String code, String dataType, boolean nullable, String rawType) {
        return normalizeCode(code) + ":" + normalizeType(dataType) + ":" + nullable + ":"
                + (rawType == null ? "" : rawType.trim());
    }

    private String normalizeType(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeCode(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String canonicalLocator(String locatorJson) {
        if (locatorJson == null || locatorJson.isBlank()) {
            return "{}";
        }
        try {
            JsonNode node = objectMapper.readTree(locatorJson);
            if (!node.isObject()) {
                return locatorJson.trim();
            }
            return objectMapper.writeValueAsString(sortKeys(node));
        } catch (JsonProcessingException exception) {
            return locatorJson.trim();
        }
    }

    private JsonNode sortKeys(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = objectMapper.createObjectNode();
            List<String> keys = new ArrayList<>();
            node.properties().forEach(entry -> keys.add(entry.getKey()));
            Collections.sort(keys);
            for (String key : keys) {
                sorted.set(key, sortKeys(node.get(key)));
            }
            return sorted;
        }
        if (node.isArray()) {
            ArrayNode sorted = objectMapper.createArrayNode();
            node.forEach(item -> sorted.add(sortKeys(item)));
            return sorted;
        }
        return node;
    }

    private List<DiscoveredField> nullToEmpty(List<DiscoveredField> fields) {
        return fields == null ? List.of() : fields;
    }
}
