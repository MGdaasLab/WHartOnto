package com.mgdaas.whartonto.analysis;

import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import com.mgdaas.whartonto.analysis.query.AggregationRequest;
import com.mgdaas.whartonto.analysis.query.AggregationTimeWindow;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AggregationValidatorTests {
    private static final String TIME_WINDOW_ERROR = "ANALYSIS_TIME_WINDOW_INVALID";

    private final UUID projectId = UUID.randomUUID();
    private final UUID objectTypeId = UUID.randomUUID();

    private AggregationValidator validator(OntologyProperty... properties) {
        OntologyMapper ontologyMapper = mock(OntologyMapper.class);
        OntologyObjectType type = new OntologyObjectType();
        type.setId(objectTypeId);
        type.setProjectId(projectId);
        when(ontologyMapper.findObjectType(projectId, objectTypeId)).thenReturn(Optional.of(type));
        when(ontologyMapper.findProperties(projectId, objectTypeId)).thenReturn(List.of(properties));
        return new AggregationValidator(ontologyMapper);
    }

    private OntologyProperty property(String code, String dataType) {
        OntologyProperty property = new OntologyProperty();
        property.setProjectId(projectId);
        property.setObjectTypeId(objectTypeId);
        property.setCode(code);
        property.setName(code);
        property.setDataType(dataType);
        return property;
    }

    private AggregationRequest request(AggregationTimeWindow timeWindow) {
        return new AggregationRequest(
                objectTypeId, null,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                null, null, timeWindow
        );
    }

    @Test
    void acceptsSystemTimestampsAndDeclaredDateProperties() {
        AggregationValidator validator = validator(
                property("status", "string"), property("created", "datetime"), property("archived", "date"));

        for (String range : List.of("7d", "30d", "90d", "qtd")) {
            assertThatCode(() -> validator.validate(projectId, request(new AggregationTimeWindow("updatedAt", "DAY", range))))
                    .doesNotThrowAnyException();
        }
        assertThatCode(() -> validator.validate(projectId, request(new AggregationTimeWindow("createdAt", "WEEK", "30d"))))
                .doesNotThrowAnyException();
        assertThatCode(() -> validator.validate(projectId, request(new AggregationTimeWindow("created", "MONTH", "90d"))))
                .doesNotThrowAnyException();
        assertThatCode(() -> validator.validate(projectId, request(new AggregationTimeWindow("archived", "DAY", "qtd"))))
                .doesNotThrowAnyException();
    }

    @Test
    void returnsTheValidatedTimeWindowForTheExecutor() {
        AggregationValidator validator = validator(property("created", "datetime"));

        AggregationValidator.ValidatedAggregation validated = validator.validate(
                projectId, request(new AggregationTimeWindow("created", "MONTH", "qtd")));

        assertThat(validated.timeWindow()).isEqualTo(new AggregationTimeWindow("created", "MONTH", "qtd"));
    }

    @Test
    void acceptsRequestsWithoutATimeWindow() {
        AggregationValidator validator = validator(property("status", "string"));

        AggregationValidator.ValidatedAggregation validated = validator.validate(projectId, request(null));

        assertThat(validated.timeWindow()).isNull();
    }

    @Test
    void rejectsUnknownTimeWindowRange() {
        AggregationValidator validator = validator(property("created", "datetime"));

        assertThatThrownBy(() -> validator.validate(projectId, request(new AggregationTimeWindow("updatedAt", "DAY", "1y"))))
                .isInstanceOf(AppException.class)
                .extracting(exception -> ((AppException) exception).getErrorCode())
                .isEqualTo(TIME_WINDOW_ERROR);

        assertThatThrownBy(() -> validator.validate(projectId, request(new AggregationTimeWindow("updatedAt", "DAY", null))))
                .isInstanceOf(AppException.class)
                .extracting(exception -> ((AppException) exception).getErrorCode())
                .isEqualTo(TIME_WINDOW_ERROR);
    }

    @Test
    void rejectsUnknownTimeWindowInterval() {
        AggregationValidator validator = validator(property("created", "datetime"));

        assertThatThrownBy(() -> validator.validate(projectId, request(new AggregationTimeWindow("updatedAt", "HOUR", "30d"))))
                .isInstanceOf(AppException.class)
                .extracting(exception -> ((AppException) exception).getErrorCode())
                .isEqualTo(TIME_WINDOW_ERROR);

        assertThatThrownBy(() -> validator.validate(projectId, request(new AggregationTimeWindow("updatedAt", null, "30d"))))
                .isInstanceOf(AppException.class)
                .extracting(exception -> ((AppException) exception).getErrorCode())
                .isEqualTo(TIME_WINDOW_ERROR);
    }

    @Test
    void rejectsTimeWindowOnNonDateOrUndeclaredProperties() {
        AggregationValidator validator = validator(property("status", "string"), property("amount", "number"));

        assertThatThrownBy(() -> validator.validate(projectId, request(new AggregationTimeWindow("status", "DAY", "30d"))))
                .isInstanceOf(AppException.class)
                .extracting(exception -> ((AppException) exception).getErrorCode())
                .isEqualTo(TIME_WINDOW_ERROR);

        assertThatThrownBy(() -> validator.validate(projectId, request(new AggregationTimeWindow("amount", "DAY", "30d"))))
                .isInstanceOf(AppException.class)
                .extracting(exception -> ((AppException) exception).getErrorCode())
                .isEqualTo(TIME_WINDOW_ERROR);

        assertThatThrownBy(() -> validator.validate(projectId, request(new AggregationTimeWindow("nope", "DAY", "30d"))))
                .isInstanceOf(AppException.class)
                .extracting(exception -> ((AppException) exception).getErrorCode())
                .isEqualTo(TIME_WINDOW_ERROR);

        assertThatThrownBy(() -> validator.validate(projectId, request(new AggregationTimeWindow(null, "DAY", "30d"))))
                .isInstanceOf(AppException.class)
                .extracting(exception -> ((AppException) exception).getErrorCode())
                .isEqualTo(TIME_WINDOW_ERROR);
    }
}
