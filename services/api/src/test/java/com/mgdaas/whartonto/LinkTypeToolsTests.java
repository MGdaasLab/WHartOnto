package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.agent.tool.LinkTypeTools;
import com.mgdaas.whartonto.ai.agent.tool.ModelingToolContext;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
import com.mgdaas.whartonto.ai.model.AiToolEvent;
import com.mgdaas.whartonto.ai.model.AiToolStatus;
import io.agentscope.core.tool.ToolParam;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import static com.mgdaas.whartonto.ai.agent.tool.ModelingValueConstraints.CARDINALITY_PARAMETER_DESCRIPTION;
import static org.assertj.core.api.Assertions.assertThat;

class LinkTypeToolsTests {
    @Test
    void createLinkTypeRecordsCreateChange() {
        ModelingToolContext ctx = contextWithoutLink();

        String result = new LinkTypeTools(ctx).createLinkType(
                "customer", "order", "Customer Order", "customer_order", null, "ONE_TO_MANY", null);

        assertThat(result).contains("\"status\":\"applied\"");
        AiToolEvent event = ctx.events().getFirst();
        assertThat(event.status()).isEqualTo(AiToolStatus.APPLIED);
        assertThat(event.type()).isEqualTo("link.create");
        Map<String, Object> change = event.change();
        assertThat(change.get("id")).isEqualTo("change-" + change.get("entityId"));
        assertThat(after(change)).containsEntry("sourceObjectTypeId", "obj-1")
                .containsEntry("targetObjectTypeId", "obj-2")
                .containsEntry("name", "Customer Order")
                .containsEntry("code", "customer_order")
                .containsEntry("cardinality", "ONE_TO_MANY")
                .containsEntry("ruleJson", "{}");
    }

    @Test
    void createLinkTypeNormalizesCardinalityVariants() {
        Map.of(
                "one-to-many", "ONE_TO_MANY",
                "1:n", "ONE_TO_MANY",
                "n:1", "MANY_TO_ONE"
        ).forEach((input, expected) -> {
            ModelingToolContext ctx = contextWithoutLink();

            String result = new LinkTypeTools(ctx).createLinkType(
                    "customer", "order", "Variant " + input, "variant_" + input, null, input, null);

            assertThat(result).contains("\"status\":\"applied\"");
            assertThat(after(ctx.events().getFirst().change())).containsEntry("cardinality", expected);
        });
    }

    @Test
    void createRejectsInvalidCardinalityAndDuplicateCode() {
        ModelingToolContext ctx = contextWithLink();
        LinkTypeTools tools = new LinkTypeTools(ctx);

        String invalid = tools.createLinkType("customer", "order", "Invalid", "invalid", null, "MANY", null);
        String duplicate = tools.createLinkType("customer", "order", "Copy", "customer_order", null, "ONE_TO_MANY", null);

        assertThat(invalid)
                .contains("ONTOLOGY_INVALID_CARDINALITY")
                .contains("MANY")
                .contains("ONE_TO_ONE, ONE_TO_MANY, MANY_TO_ONE, MANY_TO_MANY");
        assertThat(ctx.events().getFirst().message())
                .contains("MANY")
                .contains("ONE_TO_ONE, ONE_TO_MANY, MANY_TO_ONE, MANY_TO_MANY");
        assertThat(ctx.events().getFirst().targetRef()).isEqualTo("customer->order");
        assertThat(duplicate).contains("ONTOLOGY_LINK_TYPE_CODE_EXISTS");
        assertThat(ctx.events()).extracting(AiToolEvent::status)
                .containsExactly(AiToolStatus.FAILED, AiToolStatus.FAILED);
    }

    @Test
    void createLinkTypeReturnsParseableFailureForControlCharacters() throws Exception {
        String rawCardinality = "MANY\n\t\rVALUE";

        String result = new LinkTypeTools(contextWithoutLink()).createLinkType(
                "customer", "order", "Invalid", "invalid", null, rawCardinality, null);

        JsonNode parsed = new ObjectMapper().readTree(result);
        assertThat(parsed.path("status").asText()).isEqualTo("failed");
        assertThat(parsed.path("errorCode").asText()).isEqualTo("ONTOLOGY_INVALID_CARDINALITY");
        assertThat(parsed.path("reason").asText())
                .isEqualTo("关系基数无效：%s；支持 ONE_TO_ONE, ONE_TO_MANY, MANY_TO_ONE, MANY_TO_MANY"
                        .formatted(rawCardinality));
    }

    @Test
    void createLinkTypeKeepsBlankCardinalityAsInvalidRequest() {
        ModelingToolContext ctx = contextWithoutLink();

        String result = new LinkTypeTools(ctx).createLinkType(
                "customer", "order", "Blank", "blank", null, " ", null);

        assertThat(result).contains("ONTOLOGY_INVALID_REQUEST");
        assertThat(ctx.events().getFirst().targetRef()).isEqualTo("customer->order");
    }

    @Test
    void updateLinkTypeRecordsBeforeAndAfter() {
        ModelingToolContext ctx = contextWithLink();

        String result = new LinkTypeTools(ctx).updateLinkType(
                "customer_order", null, null, "Customer Orders", null, "Orders of a customer", "MANY_TO_MANY", "{\"x\":1}");

        assertThat(result).contains("\"status\":\"applied\"");
        AiToolEvent event = ctx.events().getFirst();
        Map<String, Object> change = event.change();
        assertThat(event.type()).isEqualTo("link.update");
        assertThat(change.get("id")).isEqualTo("change-link-update-link-1");
        assertThat(before(change)).containsEntry("name", "Customer Order");
        assertThat(after(change)).containsEntry("name", "Customer Orders")
                .containsEntry("description", "Orders of a customer")
                .containsEntry("cardinality", "MANY_TO_MANY")
                .containsEntry("ruleJson", "{\"x\":1}");
    }

    @Test
    void updateLinkTypeNormalizesRequestedCardinality() {
        ModelingToolContext ctx = contextWithLink();

        String result = new LinkTypeTools(ctx).updateLinkType(
                "customer_order", null, null, null, null, null, "n:n", null);

        assertThat(result).contains("\"status\":\"applied\"");
        assertThat(after(ctx.events().getFirst().change())).containsEntry("cardinality", "MANY_TO_MANY");
    }

    @Test
    void updateLinkTypeNormalizesStoredCardinality() {
        ModelingToolContext ctx = contextWithLinkCardinality("one to many");

        String result = new LinkTypeTools(ctx).updateLinkType(
                "customer_order", null, null, "Customer Orders", null, null, null, null);

        assertThat(result).contains("\"status\":\"applied\"");
        assertThat(after(ctx.events().getFirst().change())).containsEntry("cardinality", "ONE_TO_MANY");
    }

    @Test
    void cardinalityParametersDescribeAcceptedValues() throws NoSuchMethodException {
        Method create = LinkTypeTools.class.getDeclaredMethod("createLinkType",
                String.class, String.class, String.class, String.class, String.class, String.class, String.class);
        Method update = LinkTypeTools.class.getDeclaredMethod("updateLinkType",
                String.class, String.class, String.class, String.class, String.class, String.class, String.class, String.class);

        assertThat(create.getParameters()[5].getAnnotation(ToolParam.class).description())
                .isEqualTo(CARDINALITY_PARAMETER_DESCRIPTION);
        assertThat(update.getParameters()[6].getAnnotation(ToolParam.class).description())
                .isEqualTo(CARDINALITY_PARAMETER_DESCRIPTION);
    }

    @Test
    void deleteLinkTypeRemovesItFromEffectiveView() {
        ModelingToolContext ctx = contextWithLink();

        String result = new LinkTypeTools(ctx).deleteLinkType("customer_order");

        assertThat(result).contains("\"status\":\"applied\"");
        AiToolEvent event = ctx.events().getFirst();
        assertThat(event.type()).isEqualTo("link.delete");
        assertThat(event.change().get("id")).isEqualTo("change-link-delete-link-1");
        assertThat(event.change().get("after")).isNull();
        assertThat(ctx.resolveLinkType("customer_order")).isEmpty();
    }

    private ModelingToolContext contextWithoutLink() {
        return new ModelingToolContext(new AiModelingContext(
                "p1",
                List.of(
                        Map.of("id", "obj-1", "name", "Customer", "code", "customer"),
                        Map.of("id", "obj-2", "name", "Order", "code", "order")
                ),
                List.of(),
                List.of(),
                List.of()
        ));
    }

    private ModelingToolContext contextWithLink() {
        return contextWithLinkCardinality("ONE_TO_MANY");
    }

    private ModelingToolContext contextWithLinkCardinality(String cardinality) {
        return new ModelingToolContext(new AiModelingContext(
                "p1",
                List.of(
                        Map.of("id", "obj-1", "name", "Customer", "code", "customer"),
                        Map.of("id", "obj-2", "name", "Order", "code", "order")
                ),
                List.of(),
                List.of(Map.of("id", "link-1", "name", "Customer Order", "code", "customer_order",
                        "sourceObjectTypeId", "obj-1", "targetObjectTypeId", "obj-2",
                        "cardinality", cardinality, "ruleJson", "{}")),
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
