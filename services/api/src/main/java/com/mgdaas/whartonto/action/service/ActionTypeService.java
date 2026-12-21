package com.mgdaas.whartonto.action.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mgdaas.whartonto.action.api.ActionDtos.ActionTypePage;
import com.mgdaas.whartonto.action.api.ActionDtos.ActionTypeSummary;
import com.mgdaas.whartonto.action.api.ActionDtos.ParameterDefinition;
import com.mgdaas.whartonto.action.api.ActionDtos.Precondition;
import com.mgdaas.whartonto.action.api.ActionDtos.PropertyRule;
import com.mgdaas.whartonto.action.api.ActionDtos.SaveActionTypeRequest;
import com.mgdaas.whartonto.action.api.ActionDtos.WebhookSideEffect;
import com.mgdaas.whartonto.action.mapper.ActionMapper;
import com.mgdaas.whartonto.action.model.ActionType;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ActionTypeService {

    private static final Set<String> PARAMETER_TYPES = Set.of("string", "number", "boolean", "enum");
    private static final Set<String> VALUE_SOURCES = Set.of("PARAM", "STATIC", "CURRENT_USER", "SUBMIT_TIME");
    private static final Set<String> OPERATORS = Set.of("EQ", "NE", "NOT_NULL");
    private static final Set<String> HTTP_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE", "GET");
    private static final Pattern PARAM_REF = Pattern.compile("\\{\\{\\s*params\\.([a-zA-Z][a-zA-Z0-9_]*)\\s*}}");

    private final ActionMapper actionMapper;
    private final OntologyMapper ontologyMapper;
    private final ProjectAuthorizationService authorization;
    private final AuditEventService auditEventService;
    private final ObjectMapper objectMapper;

    public ActionTypeService(ActionMapper actionMapper,
                             OntologyMapper ontologyMapper,
                             ProjectAuthorizationService authorization,
                             AuditEventService auditEventService,
                             ObjectMapper objectMapper) {
        this.actionMapper = actionMapper;
        this.ontologyMapper = ontologyMapper;
        this.authorization = authorization;
        this.auditEventService = auditEventService;
        this.objectMapper = objectMapper;
    }

    /* ===== Read ===== */

    public List<ActionTypeSummary> list(UUID projectId) {
        authorization.requirePermission(projectId, ProjectPermission.OBJECT_EXPLORE);
        return actionMapper.findActionTypes(projectId, null, null, false, Integer.MAX_VALUE, 0).stream()
                .map(type -> toSummary(projectId, type))
                .toList();
    }

    /**
     * Normalizes a search keyword: trim, blank → null (no keyword), lowercase for the
     * mapper's LOWER(...) LIKE comparison. LIKE wildcards are NOT stripped here — codes
     * are snake_case, so stripping '_' would break searching them; the mapper escapes
     * %/_ with ESCAPE '!' so they match literally.
     */
    static String normalizeKeyword(String q) {
        if (q == null) return null;
        String trimmed = q.trim();
        return trimmed.isEmpty() ? null : trimmed.toLowerCase(Locale.ROOT);
    }

    public ActionTypePage page(UUID projectId, String q, UUID targetObjectTypeId, boolean enabledOnly,
                               int page, int size) {
        authorization.requirePermission(projectId, ProjectPermission.OBJECT_EXPLORE);
        String keyword = normalizeKeyword(q);
        long total = actionMapper.countActionTypes(projectId, keyword, targetObjectTypeId, enabledOnly);
        long offset = pageOffset(page, size);
        List<ActionTypeSummary> items = actionMapper
                .findActionTypes(projectId, keyword, targetObjectTypeId, enabledOnly, size, offset).stream()
                .map(type -> toSummary(projectId, type))
                .toList();
        return new ActionTypePage(items, page, size, total, totalPages(total, size));
    }

    static long pageOffset(int page, int size) {
        try {
            return Math.multiplyExact((long) page, size);
        } catch (ArithmeticException exception) {
            throw new AppException("ACTION_PAGE_INVALID", "action page is too large");
        }
    }

    static int totalPages(long total, int size) {
        return total == 0
                ? 0
                : (int) Math.min(Integer.MAX_VALUE, ((total - 1) / size) + 1);
    }

    public ActionTypeSummary get(UUID projectId, UUID typeId) {
        authorization.requirePermission(projectId, ProjectPermission.OBJECT_EXPLORE);
        return toSummary(projectId, requireType(projectId, typeId));
    }

    /* ===== Create / Update ===== */

    @Transactional
    public ActionTypeSummary create(UUID projectId, SaveActionTypeRequest request) {
        authorization.requirePermission(projectId, ProjectPermission.ACTION_DEFINE);
        UUID actorId = CurrentUserContext.requireUserId();
        if (request.code() == null || request.code().isBlank()) {
            throw new AppException("ACTION_TYPE_INVALID", "code is required");
        }
        if (actionMapper.existsByCode(projectId, request.code())) {
            throw new AppException("ACTION_TYPE_DUPLICATE", "action code already exists in project");
        }
        ValidatedDefinition definition = validateDefinition(projectId, request);

        ActionType type = new ActionType();
        type.setId(UUID.randomUUID());
        type.setProjectId(projectId);
        type.setCode(request.code());
        type.setName(definition.name);
        type.setDescription(request.description());
        type.setTargetObjectTypeId(request.targetObjectTypeId());
        type.setStatus("DISABLED".equals(request.status()) ? "DISABLED" : "ENABLED");
        type.setParametersSchemaJson(writeJson(definition.parameters));
        type.setPropertyRulesJson(writeJson(definition.propertyRules));
        type.setPreconditionsJson(writeJson(definition.preconditions));
        type.setSideEffectsJson(writeJson(definition.webhooks));
        type.setVersion(1);
        type.setCreatedBy(actorId);
        type.setUpdatedBy(actorId);
        LocalDateTime now = LocalDateTime.now();
        type.setCreatedAt(now);
        type.setUpdatedAt(now);
        actionMapper.insertActionType(type);

        auditEventService.record(projectId, actorId, "ACTION_TYPE_CREATED", "ACTION_TYPE",
                type.getId().toString(), auditPayload(type, "created"));
        return toSummary(projectId, type);
    }

    @Transactional
    public ActionTypeSummary update(UUID projectId, UUID typeId, SaveActionTypeRequest request) {
        authorization.requirePermission(projectId, ProjectPermission.ACTION_DEFINE);
        UUID actorId = CurrentUserContext.requireUserId();
        ActionType existing = requireType(projectId, typeId);
        ValidatedDefinition definition = validateDefinition(projectId, request);

        existing.setName(definition.name);
        existing.setDescription(request.description());
        existing.setTargetObjectTypeId(request.targetObjectTypeId());
        existing.setStatus("DISABLED".equals(request.status()) ? "DISABLED" : "ENABLED");
        existing.setParametersSchemaJson(writeJson(definition.parameters));
        existing.setPropertyRulesJson(writeJson(definition.propertyRules));
        existing.setPreconditionsJson(writeJson(definition.preconditions));
        existing.setSideEffectsJson(writeJson(definition.webhooks));
        existing.setVersion(existing.getVersion() + 1);
        existing.setUpdatedBy(actorId);
        existing.setUpdatedAt(LocalDateTime.now());
        if (actionMapper.updateActionType(existing) != 1) {
            throw new AppException("ACTION_TYPE_VERSION_CONFLICT", "action type was modified concurrently");
        }

        auditEventService.record(projectId, actorId, "ACTION_TYPE_UPDATED", "ACTION_TYPE",
                existing.getId().toString(), auditPayload(existing, "updated"));
        return toSummary(projectId, existing);
    }

    @Transactional
    public ActionTypeSummary setStatus(UUID projectId, UUID typeId, String status) {
        authorization.requirePermission(projectId, ProjectPermission.ACTION_DEFINE);
        UUID actorId = CurrentUserContext.requireUserId();
        ActionType existing = requireType(projectId, typeId);
        String next = "DISABLED".equals(status) ? "DISABLED" : "ENABLED";
        if (actionMapper.bumpActionTypeVersion(projectId, typeId, existing.getVersion(), next, actorId,
                LocalDateTime.now()) != 1) {
            throw new AppException("ACTION_TYPE_VERSION_CONFLICT", "action type was modified concurrently");
        }
        auditEventService.record(projectId, actorId, "ACTION_TYPE_DISABLED".equals(next) ? "ACTION_TYPE_DISABLED" : "ACTION_TYPE_ENABLED",
                "ACTION_TYPE", typeId.toString(), "{\"status\":\"" + next + "\"}");
        return toSummary(projectId, requireType(projectId, typeId));
    }

    /* ===== Definition-time validation (spec: 5 checks) ===== */

    private ValidatedDefinition validateDefinition(UUID projectId, SaveActionTypeRequest request) {
        if (request.name() == null || request.name().isBlank()) {
            throw new AppException("ACTION_TYPE_INVALID", "name is required");
        }
        if (request.targetObjectTypeId() == null) {
            throw new AppException("ACTION_TYPE_INVALID", "target object type is required");
        }
        // target object type must belong to project
        ontologyMapper.findObjectType(projectId, request.targetObjectTypeId())
                .orElseThrow(() -> new AppException("ACTION_TYPE_INVALID", "target object type not found in project"));

        // parameters
        List<ParameterDefinition> parameters = request.parameters() == null ? List.of() : request.parameters();
        Set<String> declaredParams = new HashSet<>();
        for (ParameterDefinition parameter : parameters) {
            if (parameter.name() == null || !parameter.name().matches("[a-zA-Z][a-zA-Z0-9_]*")) {
                throw new AppException("ACTION_TYPE_INVALID", "parameter name must be a valid identifier");
            }
            if (!declaredParams.add(parameter.name())) {
                throw new AppException("ACTION_TYPE_INVALID", "duplicate parameter name: " + parameter.name());
            }
            if (parameter.type() == null || !PARAMETER_TYPES.contains(parameter.type())) {
                throw new AppException("ACTION_TYPE_INVALID", "unsupported parameter type: " + parameter.type());
            }
            if ("enum".equals(parameter.type()) && (parameter.enumValues() == null || parameter.enumValues().isEmpty())) {
                throw new AppException("ACTION_TYPE_INVALID", "enum parameter requires enumValues: " + parameter.name());
            }
        }

        // valid property codes of the target type
        Map<String, UUID> typeProperties = new HashMap<>();
        ontologyMapper.findProperties(projectId, request.targetObjectTypeId())
                .forEach(property -> typeProperties.put(property.getCode(), property.getId()));

        // property rules
        List<PropertyRule> propertyRules = request.propertyRules() == null ? List.of() : request.propertyRules();
        Set<String> modifiedCodes = new HashSet<>();
        for (PropertyRule rule : propertyRules) {
            if (rule.propertyCode() == null || !typeProperties.containsKey(rule.propertyCode())) {
                throw new AppException("ACTION_PROPERTY_TYPE_MISMATCH",
                        "property not defined on target object type: " + rule.propertyCode());
            }
            if (!modifiedCodes.add(rule.propertyCode())) {
                throw new AppException("ACTION_TYPE_INVALID", "duplicate property modification: " + rule.propertyCode());
            }
            if (rule.valueSource() == null || !VALUE_SOURCES.contains(rule.valueSource())) {
                throw new AppException("ACTION_TYPE_INVALID", "unsupported value source: " + rule.valueSource());
            }
            if ("PARAM".equals(rule.valueSource()) && !declaredParams.contains(rule.paramName())) {
                throw new AppException("ACTION_EXPRESSION_INVALID",
                        "property " + rule.propertyCode() + " references undeclared parameter: " + rule.paramName());
            }
            if ("STATIC".equals(rule.valueSource()) && rule.staticValue() == null) {
                throw new AppException("ACTION_TYPE_INVALID", "property " + rule.propertyCode() + " requires a static value");
            }
        }

        // preconditions
        List<Precondition> preconditions = request.preconditions() == null ? List.of() : request.preconditions();
        for (Precondition precondition : preconditions) {
            if (precondition.propertyCode() == null || !typeProperties.containsKey(precondition.propertyCode())) {
                throw new AppException("ACTION_PROPERTY_TYPE_MISMATCH",
                        "precondition property not defined on target object type: " + precondition.propertyCode());
            }
            if (precondition.operator() == null || !OPERATORS.contains(precondition.operator())) {
                throw new AppException("ACTION_TYPE_INVALID", "unsupported operator: " + precondition.operator());
            }
            if (!"NOT_NULL".equals(precondition.operator()) && precondition.value() == null) {
                throw new AppException("ACTION_TYPE_INVALID",
                        "precondition " + precondition.propertyCode() + " requires a comparison value");
            }
        }

        // webhooks (ordered)
        List<WebhookSideEffect> webhooks = request.webhooks() == null ? List.of() : request.webhooks();
        List<WebhookSideEffect> normalizedWebhooks = new ArrayList<>();
        for (WebhookSideEffect webhook : webhooks) {
            String method = webhook.method() == null ? "POST" : webhook.method().toUpperCase();
            if (!HTTP_METHODS.contains(method)) {
                throw new AppException("ACTION_TYPE_INVALID", "unsupported http method: " + method);
            }
            if (webhook.url() == null || !webhook.url().startsWith("https://")) {
                throw new AppException("ACTION_TYPE_INVALID", "webhook url must use https");
            }
            if (webhook.headersJson() != null && !webhook.headersJson().isBlank()) {
                try {
                    JsonNode headers = objectMapper.readTree(webhook.headersJson());
                    if (!headers.isObject()) {
                        throw new AppException("ACTION_WEBHOOK_HEADERS_INVALID", "webhook headers must be a JSON object");
                    }
                } catch (JsonProcessingException exception) {
                    throw new AppException("ACTION_WEBHOOK_HEADERS_INVALID", "webhook headers is not valid JSON");
                }
            }
            if (webhook.payloadTemplate() != null && !"GET".equals(method)) {
                Matcher matcher = PARAM_REF.matcher(webhook.payloadTemplate());
                while (matcher.find()) {
                    if (!declaredParams.contains(matcher.group(1))) {
                        throw new AppException("ACTION_EXPRESSION_INVALID",
                                "payload template references undeclared parameter: " + matcher.group(1));
                    }
                }
            }
            normalizedWebhooks.add(new WebhookSideEffect(method, webhook.url(), webhook.event(),
                    webhook.headersJson(), webhook.hmacSecret(), webhook.payloadTemplate()));
        }

        // at least one rule overall
        if (propertyRules.isEmpty() && normalizedWebhooks.isEmpty()) {
            throw new AppException("ACTION_SIDE_EFFECT_REQUIRED",
                    "action type must declare at least one property modification or webhook");
        }

        return new ValidatedDefinition(request.name(), parameters, propertyRules, preconditions, normalizedWebhooks);
    }

    private record ValidatedDefinition(
            String name,
            List<ParameterDefinition> parameters,
            List<PropertyRule> propertyRules,
            List<Precondition> preconditions,
            List<WebhookSideEffect> webhooks
    ) {
    }

    /* ===== Helpers ===== */

    public ActionType requireEnabledType(UUID projectId, UUID typeId) {
        ActionType type = requireType(projectId, typeId);
        if (!"ENABLED".equals(type.getStatus())) {
            throw new AppException("ACTION_TYPE_DISABLED", "action type is not enabled");
        }
        return type;
    }

    public ActionType requireType(UUID projectId, UUID typeId) {
        return actionMapper.findActionType(projectId, typeId)
                .orElseThrow(() -> new AppException("ACTION_TYPE_NOT_FOUND", "action type not found"));
    }

    public <T> T readJson(String json, TypeReference<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException exception) {
            throw new AppException("ACTION_TYPE_INVALID", "stored definition is not valid JSON");
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new AppException("ACTION_TYPE_INVALID", "definition is not serializable");
        }
    }

    private String auditPayload(ActionType type, String action) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("code", type.getCode());
        payload.put("action", action);
        payload.put("version", type.getVersion());
        payload.put("status", type.getStatus());
        return payload.toString();
    }

    ActionTypeSummary toSummary(UUID projectId, ActionType type) {
        List<ParameterDefinition> parameters = readJson(type.getParametersSchemaJson(),
                new TypeReference<List<ParameterDefinition>>() {
                });
        List<PropertyRule> propertyRules = readJson(type.getPropertyRulesJson(),
                new TypeReference<List<PropertyRule>>() {
                });
        List<Precondition> preconditions = readJson(type.getPreconditionsJson(),
                new TypeReference<List<Precondition>>() {
                });
        List<WebhookSideEffect> webhooks = readJson(type.getSideEffectsJson(),
                new TypeReference<List<WebhookSideEffect>>() {
                });
        String targetName = ontologyMapper.findObjectType(projectId, type.getTargetObjectTypeId())
                .map(value -> value.getName())
                .orElse(null);
        return new ActionTypeSummary(
                type.getId(), type.getCode(), type.getName(), type.getDescription(),
                type.getTargetObjectTypeId(), targetName, type.getStatus(),
                parameters, propertyRules, preconditions, webhooks,
                type.getVersion(),
                type.getUpdatedAt() == null ? null : type.getUpdatedAt().toString()
        );
    }
}
