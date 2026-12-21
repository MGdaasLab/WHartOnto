package com.mgdaas.whartonto.integration.secret;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.integration.model.DataSourceType;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Component
public class DataSourceConfigSplitter {
    public static final Pattern SENSITIVE_NAME = Pattern.compile(
            "(?i).*(password|passwd|token|secret|credential|api.?key|access.?key|private.?key).*"
    );

    private static final Set<String> KNOWN_SENSITIVE_KEYS = Set.of(
            "password",
            "authvalue",
            "accesskeyid",
            "secretaccesskey"
    );

    private final ObjectMapper objectMapper;

    public DataSourceConfigSplitter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Whether a config key must never leave the server in clear text.
     *
     * <p>Shared by the write-side splitter and read-side sanitization so stored secrets and
     * response payloads use exactly the same definition of a sensitive key.
     */
    public static boolean isSensitiveKey(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        return KNOWN_SENSITIVE_KEYS.contains(key.toLowerCase(Locale.ROOT))
                || SENSITIVE_NAME.matcher(key).matches();
    }

    public SplitDataSourceConfig split(DataSourceType type, String configJson) {
        ObjectNode root = parseObject(configJson);
        Map<String, String> secrets = new LinkedHashMap<>();
        for (String field : explicitSecretFields(type)) {
            extractText(root, field, field, secrets);
        }
        if (type == DataSourceType.CUSTOM) {
            extractCustomParameters(root, secrets);
        }
        return new SplitDataSourceConfig(write(root), secrets);
    }

    public String merge(String sanitizedConfigJson, Map<String, String> secrets) {
        ObjectNode root = parseObject(sanitizedConfigJson);
        secrets.forEach((path, value) -> setPath(root, path, value));
        return write(root);
    }

    private Set<String> explicitSecretFields(DataSourceType type) {
        return switch (type) {
            case POSTGRES, MYSQL, ORACLE, SQLSERVER -> Set.of("password");
            case REST_API -> Set.of("authValue");
            case S3 -> Set.of("accessKeyId", "secretAccessKey");
            case CUSTOM -> Set.of("password");
            default -> Set.of();
        };
    }

    private void extractCustomParameters(ObjectNode root, Map<String, String> secrets) {
        JsonNode parametersNode = root.get("parameters");
        if (!(parametersNode instanceof ObjectNode parameters)) {
            return;
        }
        List<String> sensitiveNames = parameters.properties().stream()
                .map(Map.Entry::getKey)
                .filter(DataSourceConfigSplitter::isSensitiveKey)
                .toList();
        sensitiveNames.forEach(name -> extractText(parameters, name, "parameters." + name, secrets));
    }

    private void extractText(ObjectNode node, String field, String path, Map<String, String> secrets) {
        JsonNode value = node.remove(field);
        if (value != null && value.isTextual() && !value.asText().isBlank()) {
            secrets.put(path, value.asText());
        }
    }

    private void setPath(ObjectNode root, String path, String value) {
        String[] segments = path.split("\\.");
        ObjectNode current = root;
        for (int index = 0; index < segments.length - 1; index++) {
            String segment = segments[index];
            JsonNode child = current.get(segment);
            if (child instanceof ObjectNode objectChild) {
                current = objectChild;
            } else {
                current = current.putObject(segment);
            }
        }
        current.put(segments[segments.length - 1], value);
    }

    private ObjectNode parseObject(String value) {
        try {
            JsonNode parsed = objectMapper.readTree(value == null || value.isBlank() ? "{}" : value);
            if (parsed instanceof ObjectNode objectNode) {
                return objectNode.deepCopy();
            }
        } catch (JsonProcessingException ignored) {
            // Converted to the stable application error below.
        }
        throw new AppException("INVALID_DATA_SOURCE_CONFIG", "Data source config must be a valid JSON object");
    }

    private String write(ObjectNode value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new AppException("INVALID_DATA_SOURCE_CONFIG", "Data source config must be a valid JSON object");
        }
    }
}
