package com.mgdaas.whartonto.runtime.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.Locale;
import java.util.Map;

@Component
public class FunnelValueConverter {
    private final ObjectMapper objectMapper;

    public FunnelValueConverter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public String identity(Object value, long rowNumber) {
        if (value == null) {
            throw invalid("Primary key is required", rowNumber, null);
        }
        String normalized;
        if (value instanceof Number number) {
            normalized = decimal(number).stripTrailingZeros().toPlainString();
        } else {
            normalized = value.toString().trim();
        }
        if (normalized.isBlank()) {
            throw invalid("Primary key is required", rowNumber, null);
        }
        if (normalized.length() > 512) {
            throw invalid("Primary key exceeds 512 characters", rowNumber, null);
        }
        return normalized;
    }

    public String identityReference(Object value, long rowNumber) {
        if (value instanceof JsonNode
                || value instanceof Map<?, ?>
                || value instanceof Iterable<?>
                || (value != null && value.getClass().isArray())) {
            throw invalid("Link reference must be a scalar value", rowNumber, null);
        }
        return identity(value, rowNumber);
    }

    public Object required(String propertyCode, String dataType, Object value, long rowNumber) {
        return required(propertyCode, dataType, value, rowNumber, false);
    }

    public Object required(String propertyCode, String dataType, Object value, long rowNumber, boolean required) {
        if (value == null) {
            if (required) {
                throw invalid("Required property " + propertyCode + " is missing", rowNumber, null);
            }
            return null;
        }
        Object converted = property(dataType, value, rowNumber, propertyCode);
        if (required && converted instanceof String text && text.isBlank()) {
            throw invalid("Required property " + propertyCode + " is blank", rowNumber, null);
        }
        return converted;
    }

    public Object property(String dataType, Object value, long rowNumber, String propertyCode) {
        if (value == null) {
            return null;
        }
        try {
            return switch (dataType.toLowerCase(Locale.ROOT)) {
                case "string", "enum" -> value.toString();
                case "number" -> decimal(value);
                case "boolean" -> booleanValue(value);
                case "date" -> dateValue(value);
                case "datetime" -> dateTimeValue(value);
                case "json" -> jsonValue(value);
                case "reference" -> throw invalid("Reference property " + propertyCode + " is not supported", rowNumber, null);
                default -> throw invalid("Unsupported property type " + dataType + " for " + propertyCode, rowNumber, null);
            };
        } catch (FunnelDataException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw invalid("Invalid " + dataType + " value for " + propertyCode, rowNumber, exception);
        }
    }

    private BigDecimal decimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        return new BigDecimal(value.toString().trim());
    }

    private boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value instanceof Number number) {
            BigDecimal decimal = decimal(number);
            if (decimal.compareTo(BigDecimal.ZERO) == 0 || decimal.compareTo(BigDecimal.ONE) == 0) {
                return decimal.compareTo(BigDecimal.ONE) == 0;
            }
        }
        return switch (value.toString().trim().toLowerCase(Locale.ROOT)) {
            case "true", "1" -> true;
            case "false", "0" -> false;
            default -> throw new IllegalArgumentException("Not a boolean");
        };
    }

    private String dateValue(Object value) {
        if (value instanceof LocalDate localDate) {
            return localDate.toString();
        }
        if (value instanceof java.sql.Date sqlDate) {
            return sqlDate.toLocalDate().toString();
        }
        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime.toLocalDate().toString();
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime().toLocalDate().toString();
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toLocalDate().toString();
        }
        if (value instanceof Instant instant) {
            return instant.atOffset(ZoneOffset.UTC).toLocalDate().toString();
        }
        if (value instanceof Date date) {
            return date.toInstant().atOffset(ZoneOffset.UTC).toLocalDate().toString();
        }
        String text = value.toString().trim();
        try {
            return LocalDate.parse(text).toString();
        } catch (DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(text).toLocalDate().toString();
            } catch (DateTimeParseException second) {
                try {
                    return Instant.parse(text).atOffset(ZoneOffset.UTC).toLocalDate().toString();
                } catch (DateTimeParseException third) {
                    return LocalDateTime.parse(text).toLocalDate().toString();
                }
            }
        }
    }

    private String dateTimeValue(Object value) {
        if (value instanceof LocalDate localDate) {
            return localDate.atStartOfDay().toInstant(ZoneOffset.UTC).toString();
        }
        if (value instanceof java.sql.Date sqlDate) {
            return sqlDate.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toString();
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toString();
        }
        if (value instanceof Instant instant) {
            return instant.toString();
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toInstant().toString();
        }
        if (value instanceof Date date) {
            return date.toInstant().toString();
        }
        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime.atOffset(ZoneOffset.UTC).toInstant().toString();
        }
        String text = value.toString().trim();
        try {
            return Instant.parse(text).toString();
        } catch (DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(text).toString();
            } catch (DateTimeParseException second) {
                try {
                    return LocalDateTime.parse(text).atOffset(ZoneOffset.UTC).toInstant().toString();
                } catch (DateTimeParseException third) {
                    return LocalDate.parse(text).atStartOfDay().toInstant(ZoneOffset.UTC).toString();
                }
            }
        }
    }

    private JsonNode jsonValue(Object value) {
        if (value instanceof JsonNode jsonNode) {
            return jsonNode;
        }
        try {
            return objectMapper.readTree(value.toString());
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Not valid JSON", exception);
        }
    }

    private FunnelDataException invalid(String message, long rowNumber, Throwable cause) {
        return new FunnelDataException("FUNNEL_VALUE_INVALID", message, rowNumber, cause);
    }
}
