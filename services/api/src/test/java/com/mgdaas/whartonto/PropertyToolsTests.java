package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.agent.tool.ModelingToolContext;
import com.mgdaas.whartonto.ai.agent.tool.PropertyTools;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
import com.mgdaas.whartonto.ai.model.AiToolEvent;
import com.mgdaas.whartonto.ai.model.AiToolStatus;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PropertyToolsTests {
    @Test
    void addPropertyRecordsCreateChange() {
        ModelingToolContext ctx = context();

        String result = new PropertyTools(ctx).addProperty(
                "customer", "Customer Name", "customer_name", "STRING", true, null, "crm.customer.name", null, null);

        assertThat(result).contains("\"status\":\"applied\"");
        AiToolEvent event = ctx.events().getFirst();
        assertThat(event.status()).isEqualTo(AiToolStatus.APPLIED);
        assertThat(event.type()).isEqualTo("property.create");
        Map<String, Object> change = event.change();
        assertThat(change.get("id")).isEqualTo("change-property-" + change.get("entityId"));
        assertThat(after(change)).containsEntry("objectTypeId", "obj-1")
                .containsEntry("name", "Customer Name")
                .containsEntry("code", "customer_name")
                .containsEntry("dataType", "string")
                .containsEntry("required", true)
                .containsEntry("ruleJson", "{}")
                .containsEntry("sourceRef", "crm.customer.name")
                .containsEntry("sortOrder", 10);
    }

    @Test
    void addPropertyReturnsParseableAppliedResultForControlCharacters() throws Exception {
        String rawName = "Customer\n\t\rLabel";

        String result = new PropertyTools(context()).addProperty(
                "customer", rawName, "customer_label", "string", false, null, null, null, null);

        JsonNode parsed = new ObjectMapper().readTree(result);
        assertThat(parsed.path("status").asText()).isEqualTo("applied");
        assertThat(parsed.path("entityId").asText()).isNotBlank();
        assertThat(parsed.path("summary").asText()).isEqualTo("新增属性：" + rawName);
    }

    @Test
    void addPropertyNormalizesClearDataTypeAliases() {
        Map.of("text", "string", "integer", "number", "decimal", "number", "bool", "boolean")
                .forEach((input, expected) -> {
                    ModelingToolContext ctx = context();

                    new PropertyTools(ctx).addProperty(
                            "customer", "Alias " + input, "alias_" + input, input, false, null, null, null, null);

                    assertThat(after(ctx.events().getFirst().change())).containsEntry("dataType", expected);
                });
    }

    @Test
    void addPropertyRejectsInvalidDataTypeAndDuplicateCode() {
        ModelingToolContext ctx = contextWithProperty();
        PropertyTools tools = new PropertyTools(ctx);

        String invalid = tools.addProperty("customer", "Level", "level", "money", false, null, null, null, null);
        String duplicate = tools.addProperty("customer", "Name Copy", "name", "string", false, null, null, null, null);

        assertThat(invalid).contains("ONTOLOGY_INVALID_DATA_TYPE");
        assertThat(ctx.events().getFirst().message())
                .contains("customer.Level")
                .contains("money")
                .contains("string, number, boolean");
        assertThat(ctx.events().getFirst().targetRef()).isEqualTo("customer.Level");
        assertThat(duplicate).contains("ONTOLOGY_PROPERTY_CODE_EXISTS");
        assertThat(ctx.events()).extracting(AiToolEvent::status)
                .containsExactly(AiToolStatus.FAILED, AiToolStatus.FAILED);
    }

    @Test
    void addPropertyReturnsParseableFailureForControlCharacters() throws Exception {
        String rawDataType = "money\n\t\rvalue";

        String result = new PropertyTools(context()).addProperty(
                "customer", "Level", "level", rawDataType, false, null, null, null, null);

        JsonNode parsed = new ObjectMapper().readTree(result);
        assertThat(parsed.path("status").asText()).isEqualTo("failed");
        assertThat(parsed.path("errorCode").asText()).isEqualTo("ONTOLOGY_INVALID_DATA_TYPE");
        assertThat(parsed.path("reason").asText())
                .isEqualTo("属性类型无效：%s；支持 string, number, boolean, date, datetime, enum, reference, json"
                        .formatted(rawDataType));
    }

    @Test
    void updatePropertyRecordsBeforeAndAfter() {
        ModelingToolContext ctx = contextWithProperty();

        String result = new PropertyTools(ctx).updateProperty(
                "customer", "name", "Full Name", null, null, true, "{\"max\":64}", null, 20);

        assertThat(result).contains("\"status\":\"applied\"");
        AiToolEvent event = ctx.events().getFirst();
        Map<String, Object> change = event.change();
        assertThat(event.type()).isEqualTo("property.update");
        assertThat(change.get("id")).isEqualTo("change-property-update-prop-1");
        assertThat(before(change)).containsEntry("name", "Name");
        assertThat(after(change)).containsEntry("name", "Full Name")
                .containsEntry("code", "name")
                .containsEntry("required", true)
                .containsEntry("ruleJson", "{\"max\":64}")
                .containsEntry("sortOrder", 20);
        assertThat(ctx.resolveProperty("obj-1", "Full Name")).isPresent();
    }

    @Test
    void updatePropertyNormalizesAlias() {
        ModelingToolContext ctx = contextWithProperty();

        new PropertyTools(ctx).updateProperty(
                "customer", "name", null, null, "decimal", null, null, null, null);

        assertThat(after(ctx.events().getFirst().change())).containsEntry("dataType", "number");
    }

    @Test
    void updatePropertyRejectsInvalidDataTypeWithCorrectiveContext() {
        ModelingToolContext ctx = contextWithProperty();

        String result = new PropertyTools(ctx).updateProperty(
                "customer", "name", null, null, "money", null, null, null, null);

        assertThat(result).contains("ONTOLOGY_INVALID_DATA_TYPE")
                .contains("money")
                .contains("string, number, boolean");
        assertThat(ctx.events().getFirst().message())
                .contains("customer.name")
                .contains("money")
                .contains("string, number, boolean");
        assertThat(ctx.events().getFirst().targetRef()).isEqualTo("customer.name");
    }

    @Test
    void deletePropertyRemovesItFromEffectiveView() {
        ModelingToolContext ctx = contextWithProperty();

        String result = new PropertyTools(ctx).deleteProperty("customer", "name");

        assertThat(result).contains("\"status\":\"applied\"");
        AiToolEvent event = ctx.events().getFirst();
        assertThat(event.type()).isEqualTo("property.delete");
        assertThat(event.change().get("id")).isEqualTo("change-property-delete-prop-1");
        assertThat(event.change().get("after")).isNull();
        assertThat(ctx.resolveProperty("obj-1", "name")).isEmpty();
    }

    @Test
    void addPropertyCanSelectTheCreatedPropertyAsPrimaryKey() {
        ModelingToolContext ctx = context();

        new PropertyTools(ctx).addProperty(
                "customer", "Customer ID", "customer_id", "string", true, null, null, 10, true);

        assertThat(ctx.events()).extracting(AiToolEvent::type)
                .containsExactly("property.create", "object.update");
        assertThat(after(ctx.events().get(1).change()))
                .containsEntry("primaryKeyProperty", "customer_id");
        assertThat(ctx.resolveObjectType("customer").orElseThrow())
                .containsEntry("primaryKeyProperty", "customer_id");
    }

    @Test
    void addPropertyWithFalseDoesNotChangeExistingPrimaryKey() {
        ModelingToolContext ctx = contextWithPrimaryKey("name");

        new PropertyTools(ctx).addProperty(
                "customer", "Email", "email", "string", false, null, null, 20, false);

        assertThat(ctx.events()).extracting(AiToolEvent::type).containsExactly("property.create");
        assertThat(ctx.resolveObjectType("customer").orElseThrow())
                .containsEntry("primaryKeyProperty", "name");

        ModelingToolContext omittedContext = contextWithPrimaryKey("name");
        new PropertyTools(omittedContext).addProperty(
                "customer", "Phone", "phone", "string", false, null, null, 30, null);
        assertThat(omittedContext.events()).extracting(AiToolEvent::type)
                .containsExactly("property.create");
        assertThat(omittedContext.resolveObjectType("customer").orElseThrow())
                .containsEntry("primaryKeyProperty", "name");
    }

    @Test
    void setPrimaryKeyRepairsLegacyReferenceAndRejectsPropertyFromAnotherObject() {
        ModelingToolContext repairContext = contextWithPrimaryKey("missing_property");

        new PropertyTools(repairContext).setPrimaryKey("customer", "name");

        assertThat(after(repairContext.events().getFirst().change()))
                .containsEntry("primaryKeyProperty", "name");

        ModelingToolContext wrongObjectContext = contextWithTwoObjects();
        String result = new PropertyTools(wrongObjectContext).setPrimaryKey("customer", "order_id");

        assertThat(result).contains("AI_TOOL_TARGET_NOT_FOUND");
        assertThat(wrongObjectContext.events()).hasSize(1);
        assertThat(wrongObjectContext.events().getFirst().status()).isEqualTo(AiToolStatus.FAILED);
        assertThat(wrongObjectContext.workingChanges()).isEmpty();
    }

    @Test
    void clearPrimaryKeyIsExplicitAndIdempotent() {
        ModelingToolContext ctx = context();

        new PropertyTools(ctx).clearPrimaryKey("customer");

        assertThat(ctx.events()).extracting(AiToolEvent::type).containsExactly("object.update");
        assertThat(after(ctx.events().getFirst().change()))
                .containsEntry("primaryKeyProperty", null);
        assertThat(ctx.resolveObjectType("customer").orElseThrow())
                .containsEntry("primaryKeyProperty", null);

        ModelingToolContext configuredContext = contextWithPrimaryKey("name");
        new PropertyTools(configuredContext).clearPrimaryKey("customer");
        assertThat(after(configuredContext.events().getFirst().change()))
                .containsEntry("primaryKeyProperty", null);
    }

    @Test
    void renamingPrimaryPropertyCodeSynchronizesObjectReference() {
        ModelingToolContext ctx = contextWithPrimaryKey("name");

        new PropertyTools(ctx).updateProperty(
                "customer", "name", null, "full_name", null, null, null, null, null);

        assertThat(ctx.events()).extracting(AiToolEvent::type)
                .containsExactly("property.update", "object.update");
        assertThat(after(ctx.events().get(1).change()))
                .containsEntry("primaryKeyProperty", "full_name");
    }

    @Test
    void deletingPrimaryPropertyClearsObjectReference() {
        ModelingToolContext ctx = contextWithPrimaryKey("name");

        new PropertyTools(ctx).deleteProperty("customer", "name");

        assertThat(ctx.events()).extracting(AiToolEvent::type)
                .containsExactly("property.delete", "object.update");
        assertThat(after(ctx.events().get(1).change()))
                .containsEntry("primaryKeyProperty", null);
    }

    @Test
    void mutatingNonPrimaryPropertyDoesNotUpdateObject() {
        ModelingToolContext updateContext = contextWithPrimaryKey("customer_id");

        new PropertyTools(updateContext).updateProperty(
                "customer", "name", "Display Name", null, null, null, null, null, null);
        assertThat(updateContext.events()).extracting(AiToolEvent::type)
                .containsExactly("property.update");

        ModelingToolContext deleteContext = contextWithPrimaryKey("customer_id");
        new PropertyTools(deleteContext).deleteProperty("customer", "name");
        assertThat(deleteContext.events()).extracting(AiToolEvent::type)
                .containsExactly("property.delete");
    }

    private ModelingToolContext context() {
        return new ModelingToolContext(new AiModelingContext(
                "p1",
                List.of(Map.of("id", "obj-1", "name", "Customer", "code", "customer")),
                List.of(),
                List.of(),
                List.of()
        ));
    }

    private ModelingToolContext contextWithProperty() {
        return new ModelingToolContext(new AiModelingContext(
                "p1",
                List.of(Map.of("id", "obj-1", "name", "Customer", "code", "customer")),
                List.of(Map.of("id", "prop-1", "objectTypeId", "obj-1", "name", "Name", "code", "name",
                        "dataType", "string", "required", false, "ruleJson", "{}", "sortOrder", 10)),
                List.of(),
                List.of()
        ));
    }

    private ModelingToolContext contextWithPrimaryKey(String primaryKeyProperty) {
        Map<String, Object> object = new LinkedHashMap<>();
        object.put("id", "obj-1");
        object.put("name", "Customer");
        object.put("code", "customer");
        object.put("primaryKeyProperty", primaryKeyProperty);
        return new ModelingToolContext(new AiModelingContext(
                "p1",
                List.of(object),
                List.of(Map.of("id", "prop-1", "objectTypeId", "obj-1", "name", "Name", "code", "name",
                        "dataType", "string", "required", false, "ruleJson", "{}", "sortOrder", 10)),
                List.of(),
                List.of()
        ));
    }

    private ModelingToolContext contextWithTwoObjects() {
        return new ModelingToolContext(new AiModelingContext(
                "p1",
                List.of(
                        Map.of("id", "obj-1", "name", "Customer", "code", "customer"),
                        Map.of("id", "obj-2", "name", "Order", "code", "order")
                ),
                List.of(
                        Map.of("id", "prop-1", "objectTypeId", "obj-1", "name", "Name", "code", "name"),
                        Map.of("id", "prop-2", "objectTypeId", "obj-2", "name", "Order ID", "code", "order_id")
                ),
                List.of(),
                List.of()
        ));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> before(Map<String, Object> change) {
        return (Map<String, Object>) change.get("before");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> after(Map<String, Object> change) {
        return (Map<String, Object>) change.get("after");
    }
}
