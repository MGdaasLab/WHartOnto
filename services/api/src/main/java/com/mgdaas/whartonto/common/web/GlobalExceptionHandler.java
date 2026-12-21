package com.mgdaas.whartonto.common.web;

import com.mgdaas.whartonto.common.api.ApiResponse;
import com.mgdaas.whartonto.common.error.AppException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(AppException.class)
    public ResponseEntity<ApiResponse<Void>> handleAppException(AppException exception) {
        HttpStatus status = switch (exception.getErrorCode()) {
            case "PROJECT_NOT_FOUND", "PROJECT_MEMBER_NOT_FOUND", "SYSTEM_USER_NOT_FOUND", "SYSTEM_USER_LOCAL_IDENTITY_NOT_FOUND", "ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "ONTOLOGY_PROPERTY_NOT_FOUND", "ONTOLOGY_LINK_TYPE_NOT_FOUND", "ONTOLOGY_PROPOSAL_NOT_FOUND", "ONTOLOGY_VERSION_NOT_FOUND", "ONTOLOGY_BRANCH_NOT_FOUND", "DATA_SOURCE_NOT_FOUND", "DATASET_NOT_FOUND", "DATA_FIELD_NOT_FOUND", "DATA_SCHEMA_SNAPSHOT_NOT_FOUND", "ONTOLOGY_MAPPING_NOT_FOUND", "MAPPING_DRAFT_NOT_FOUND", "DATASET_VERSION_NOT_FOUND", "FUNNEL_RUN_NOT_FOUND", "OBJECT_RECORD_NOT_FOUND", "OBJECT_SET_NOT_FOUND", "AI_PROVIDER_NOT_FOUND", "AI_CONVERSATION_NOT_FOUND", "ANALYSIS_CONTEXT_NOT_FOUND", "QUIVER_DASHBOARD_NOT_FOUND", "AI_RUN_NOT_FOUND", "AI_INVOCATION_NOT_FOUND", "AI_SKILL_NOT_FOUND", "AI_TOOL_NOT_FOUND", "API_TOKEN_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "AUTH_UNAUTHORIZED", "AUTH_INVALID_CREDENTIALS", "AUTH_INVALID_TOKEN", "AUTH_EXPIRED", "AUTH_REVOKED", "AUTH_PASSWORD_LOGIN_DISABLED", "AUTH_STRATEGY_MISMATCH", "AUTH_PASSWORD_RESET_REQUIRED" -> HttpStatus.UNAUTHORIZED;
            case "ACTION_TYPE_NOT_FOUND", "ACTION_RUN_NOT_FOUND", "ACTION_SIDE_EFFECT_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "API_TOKEN_NAME_REQUIRED", "API_TOKEN_SCOPES_REQUIRED", "API_TOKEN_SCOPE_INVALID" -> HttpStatus.BAD_REQUEST;
            case "ACTION_TYPE_DUPLICATE", "ACTION_TYPE_VERSION_CONFLICT", "ACTION_TYPE_DISABLED", "ACTION_TYPE_INVALID", "ACTION_SIDE_EFFECT_REQUIRED", "ACTION_PROPERTY_TYPE_MISMATCH", "ACTION_EXPRESSION_INVALID", "ACTION_WEBHOOK_HEADERS_INVALID", "ACTION_PARAMS_INVALID", "ACTION_TARGET_REQUIRED", "ACTION_TARGET_LIMIT_EXCEEDED", "ACTION_OBJECT_NOT_FOUND", "ACTION_OBJECT_TYPE_MISMATCH", "ACTION_REVERT_UNSUPPORTED_STATE", "ACTION_SIDE_EFFECT_RETRY_UNSUPPORTED", "ACTION_OVERLAY_INVALID", "ACTION_PUBLISH_CONFLICT" -> HttpStatus.BAD_REQUEST;
            case "PROJECT_FORBIDDEN", "SYSTEM_FORBIDDEN", "AI_RUN_MODE_FORBIDDEN" -> HttpStatus.FORBIDDEN;
            case "OAUTH_CLIENT_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "OAUTH_SCOPES_INVALID", "OAUTH_GRANT_TYPES_INVALID", "OAUTH_REDIRECT_URIS_REQUIRED",
                    "OAUTH_REDIRECT_URI_INVALID", "OAUTH_REDIRECT_URI_REQUIRED", "OAUTH_REDIRECT_URI_MISMATCH",
                    "OAUTH_CLIENT_NOT_CONFIDENTIAL", "OAUTH_CLIENT_STATUS_INVALID", "OAUTH_SCOPE_NOT_ALLOWED",
                    "OAUTH_CONSENT_INVALID_QUERY", "OAUTH_CONSENT_STATE_EXPIRED" -> HttpStatus.BAD_REQUEST;
            case "PROJECT_CODE_EXISTS", "PROJECT_MENU_FIXED_DISABLED", "PROJECT_LAST_ADMIN", "INVALID_PROJECT_ROLE", "SYSTEM_USERNAME_EXISTS", "INVALID_SYSTEM_ROLE", "INVALID_USER_STATUS", "AUTH_CURRENT_PASSWORD_INVALID", "AUTH_PASSWORD_UPDATE_FAILED", "AUTH_AVATAR_INVALID", "AUTH_AVATAR_TOO_LARGE", "SYSTEM_MENU_DUPLICATE_ITEM", "SYSTEM_MENU_FIXED_DISABLED", "ONTOLOGY_OBJECT_TYPE_CODE_EXISTS", "ONTOLOGY_PROPERTY_CODE_EXISTS", "ONTOLOGY_LINK_TYPE_CODE_EXISTS", "ONTOLOGY_INVALID_DATA_TYPE", "ONTOLOGY_INVALID_CARDINALITY", "ONTOLOGY_OBJECT_TYPE_IN_USE", "ONTOLOGY_LINK_TYPE_IN_USE", "ONTOLOGY_PROPERTY_IN_USE", "ONTOLOGY_PROPOSAL_INVALID_STATUS", "ONTOLOGY_SNAPSHOT_FAILED", "ONTOLOGY_BRANCH_NAME_EXISTS", "ONTOLOGY_BRANCH_NOT_OPEN", "ONTOLOGY_BRANCH_EMPTY", "ONTOLOGY_PRIMARY_KEY_INVALID", "ONTOLOGY_BRANCH_OUTDATED", "ONTOLOGY_COMMIT_DIFF_EMPTY", "ONTOLOGY_COMMIT_DIFF_INVALID", "INVALID_DATA_SOURCE_TYPE", "INVALID_CONNECTOR_ENGINE", "INTEGRATION_ADAPTER_NOT_FOUND", "DATA_SOURCE_CONNECTOR_UNSUPPORTED", "DATA_SOURCE_CODE_EXISTS", "INVALID_DATA_SOURCE_CONFIG", "INVALID_DATA_SOURCE_STATUS", "INVALID_DATA_SOURCE_NAME", "INVALID_MAPPING_NAME", "INVALID_MAPPING_REQUEST", "INVALID_MAPPING_FIELD_ROLE", "MAPPING_REFERENCE_INVALID", "MAPPING_VALIDATION_FAILED", "MAPPING_STATUS_INVALID", "MAPPING_SCHEMA_OUTDATED", "MAPPING_DRAFT_OUTDATED", "MAPPING_DRAFT_UNSUPPORTED_SOURCE", "MAPPING_UPDATE_ACTIVE_RUN", "MAPPING_LINK_REMOVAL_IN_USE", "INVALID_SYNC_MODE", "DATASET_VERSION_ACTIVE", "DATASET_VERSION_INVALID_STATE", "DATASET_VERSION_SCHEMA_MISMATCH", "DATASET_VERSION_PREDECESSOR_INVALID", "DATASET_LOCATOR_MISSING", "FUNNEL_MAPPING_NOT_READY", "FUNNEL_MAPPING_CONFLICT", "FUNNEL_LINK_MAPPING_CONFLICT", "FUNNEL_SCHEMA_MISMATCH", "FUNNEL_UNSUPPORTED_TRANSFORM", "FUNNEL_REFERENCE_UNSUPPORTED", "FUNNEL_PRIMARY_KEY_INVALID", "FUNNEL_ONTOLOGY_VERSION_MISSING", "OBJECT_KEY_INVALID", "OBJECT_PAGE_INVALID", "ACTION_PAGE_INVALID", "OBJECT_LINK_DIRECTION_INVALID", "OBJECT_QUERY_TYPE_REQUIRED", "OBJECT_QUERY_TEXT_TOO_LONG", "OBJECT_QUERY_PAGE_INVALID", "OBJECT_QUERY_WINDOW_EXCEEDED", "OBJECT_QUERY_DEPTH_EXCEEDED", "OBJECT_QUERY_OPERATOR_INVALID", "OBJECT_QUERY_GROUP_INVALID", "OBJECT_QUERY_PREDICATE_LIMIT", "OBJECT_QUERY_PROPERTY_INVALID", "OBJECT_QUERY_VALUE_INVALID", "OBJECT_QUERY_SORT_LIMIT", "OBJECT_QUERY_SORT_INVALID", "OBJECT_QUERY_TOO_BROAD", "OBJECT_SET_NAME_INVALID", "OBJECT_SET_REQUEST_INVALID", "OBJECT_SET_NAME_EXISTS", "OBJECT_SET_MEMBER_LIMIT", "OBJECT_TRAVERSAL_INVALID", "AI_DISABLED", "AI_PROVIDER_CONFIG_INVALID", "AI_MODEL_NOT_CONFIGURED", "AI_TOOL_OUTPUT_INVALID", "AI_CONVERSATION_TITLE_INVALID", "ANALYSIS_GROUP_PROPERTY_INVALID", "ANALYSIS_DATE_PROPERTY_INVALID", "ANALYSIS_METRIC_PROPERTY_INVALID", "ANALYSIS_TOO_MANY_BUCKETS", "ANALYSIS_TIME_WINDOW_INVALID", "ANALYSIS_AGGREGATION_INVALID", "ANALYSIS_CONTEXT_SOURCE_INVALID", "ANALYSIS_CONTEXT_REQUEST_INVALID", "ANALYSIS_CARD_CONFIG_INVALID", "QUIVER_DASHBOARD_NAME_INVALID", "QUIVER_DASHBOARD_REQUEST_INVALID", "QUIVER_DASHBOARD_NAME_EXISTS", "QUIVER_DASHBOARD_VERSION_CONFLICT", "AI_RUN_MODE_INVALID", "AI_RUN_STATUS_CONFLICT", "AI_INVOCATION_ALREADY_DECIDED", "AI_APPROVAL_EXPIRED", "AI_APPROVAL_ARGS_MISMATCH", "AI_SKILL_INVALID", "AI_RUN_NOT_RUNNING", "AI_RUN_NOT_WAITING_APPROVAL", "AI_SCENARIO_UNKNOWN", "AI_SCENARIO_INVALID" -> HttpStatus.BAD_REQUEST;
            // WHONTO-38: marking 被 object_marking/marking_rule 引用属于资源状态冲突（重复删除/仍被引用）
            case "MARKING_IN_USE" -> HttpStatus.CONFLICT;
            case "MARKING_NOT_FOUND", "MARKING_RULE_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "MARKING_CODE_EXISTS", "MARKING_RULE_NAME_EXISTS", "REFERENCED_MARKING_NOT_FOUND",
                    "REFERENCED_OBJECT_TYPE_NOT_FOUND", "REFERENCED_PROPERTY_NOT_FOUND",
                    "REFERENCED_ACTION_TYPE_NOT_FOUND", "GRANT_ENTRY_INVALID",
                    "OBJECT_MARKING_REQUEST_INVALID" -> HttpStatus.BAD_REQUEST;
            case "SCHEMA_DISCOVERY_FAILED", "AI_MODEL_TIMEOUT", "AI_MODEL_CALL_FAILED" -> HttpStatus.BAD_GATEWAY;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return ResponseEntity.status(status).body(ApiResponse.error(exception.getErrorCode(), exception.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleMethodArgumentNotValid(MethodArgumentNotValidException exception) {
        String message = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(GlobalExceptionHandler::formatFieldErrorMessage)
                .orElse("Request validation failed");
        return ResponseEntity.badRequest().body(ApiResponse.error("VALIDATION_FAILED", message));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleConstraintViolation(ConstraintViolationException exception) {
        return ResponseEntity.badRequest().body(ApiResponse.error("VALIDATION_FAILED", exception.getMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleHttpMessageNotReadable(HttpMessageNotReadableException exception) {
        return ResponseEntity.badRequest().body(ApiResponse.error(
                "VALIDATION_FAILED",
                "Request body is invalid. UUID fields must use the standard 36-character format."
        ));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiResponse<Void>> handleHttpRequestMethodNotSupported(HttpRequestMethodNotSupportedException exception) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(ApiResponse.error("METHOD_NOT_SUPPORTED", "Request method is not supported for this endpoint"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleException(Exception exception) {
        LOGGER.error("Unhandled API exception traceId={}", MDC.get(TraceIdFilter.TRACE_ID_MDC_KEY), exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error("INTERNAL_ERROR", "Unexpected internal error"));
    }

    private static String formatFieldErrorMessage(FieldError error) {
        String defaultMessage = error.getDefaultMessage();
        if (defaultMessage == null || defaultMessage.isBlank()) {
            return error.getField() + " validation failed";
        }
        if (defaultMessage.startsWith("数据源编码")) {
            return defaultMessage;
        }
        return error.getField() + " " + defaultMessage;
    }
}
