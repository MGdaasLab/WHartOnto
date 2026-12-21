package com.mgdaas.whartonto.action.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mgdaas.whartonto.action.model.ObjectPropertyEdit;
import com.mgdaas.whartonto.common.error.AppException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure merge logic for the action edit overlay: {@code effective = base + ACTIVE edits}.
 * Edits are keyed by property code; when several ACTIVE edits target the same property,
 * the latest created_at wins (deterministic tie-break on id).
 */
@Service
public class ActionEditOverlayService {

    private final ObjectMapper objectMapper;

    public ActionEditOverlayService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Applies ACTIVE edits over the given base JSON and returns the merge outcome.
     */
    public MergeResult merge(String baseJson, List<ObjectPropertyEdit> activeEdits) {
        ObjectNode effective = parseObject(baseJson);
        boolean changed = false;
        for (ObjectPropertyEdit edit : latestPerProperty(activeEdits).values()) {
            String code = edit.getPropertyCode();
            JsonNode incoming = parseValue(edit.getValueJson());
            JsonNode current = effective.get(code);
            if (incoming == null && current == null) {
                continue;
            }
            if (incoming != null && incoming.equals(current)) {
                continue;
            }
            if (incoming == null) {
                effective.remove(code);
            } else {
                effective.set(code, incoming);
            }
            changed = true;
        }
        String effectiveJson = write(effective);
        return new MergeResult(effectiveJson, sha256(effectiveJson), changed);
    }

    /**
     * Deterministic winner per property: latest created_at, tie-break by id.
     */
    private Map<String, ObjectPropertyEdit> latestPerProperty(List<ObjectPropertyEdit> edits) {
        Map<String, ObjectPropertyEdit> winners = new LinkedHashMap<>();
        for (ObjectPropertyEdit edit : edits) {
            if (!"ACTIVE".equals(edit.getStatus())) {
                continue;
            }
            ObjectPropertyEdit current = winners.get(edit.getPropertyCode());
            if (current == null
                    || edit.getCreatedAt().isAfter(current.getCreatedAt())
                    || (edit.getCreatedAt().equals(current.getCreatedAt())
                        && edit.getId().compareTo(current.getId()) > 0)) {
                winners.put(edit.getPropertyCode(), edit);
            }
        }
        return winners;
    }

    private ObjectNode parseObject(String json) {
        try {
            JsonNode node = objectMapper.readTree(json == null || json.isBlank() ? "{}" : json);
            return node.isObject() ? (ObjectNode) node : objectMapper.createObjectNode();
        } catch (Exception exception) {
            throw new AppException("ACTION_OVERLAY_INVALID", "object properties are not a JSON object");
        }
    }

    private JsonNode parseValue(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (Exception exception) {
            throw new AppException("ACTION_OVERLAY_INVALID", "edit value is not valid JSON: " + json);
        }
    }

    private String write(ObjectNode node) {
        try {
            return objectMapper.writeValueAsString(node);
        } catch (Exception exception) {
            throw new AppException("ACTION_OVERLAY_INVALID", "merged properties are not serializable");
        }
    }

    public String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }

    public record MergeResult(String effectiveJson, String contentHash, boolean changed) {
    }
}
