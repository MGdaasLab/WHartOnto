package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.agent.tool.ModelingToolContext;
import com.mgdaas.whartonto.ai.agent.tool.ObjectTypeTools;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
import com.mgdaas.whartonto.ai.model.AiToolEvent;
import com.mgdaas.whartonto.ai.model.AiToolStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ObjectTypeToolsTests {
    @Test
    void createRecordsAppliedEventWithFrontendCompatibleChange() {
        ModelingToolContext ctx = new ModelingToolContext(AiModelingContext.empty());

        String result = new ObjectTypeTools(ctx).createObjectType("Customer", "customer", "Customer object");

        assertThat(result).contains("\"status\":\"applied\"");
        AiToolEvent event = ctx.events().getFirst();
        assertThat(event.status()).isEqualTo(AiToolStatus.APPLIED);
        assertThat(event.type()).isEqualTo("object.create");
        Map<String, Object> change = event.change();
        assertThat(change.get("id")).isEqualTo("change-" + change.get("entityId"));
        assertThat(change.get("summary")).isEqualTo("新增对象：Customer");
        assertThat(change.get("before")).isNull();
        assertThat(after(change)).containsEntry("code", "customer")
                .containsEntry("name", "Customer")
                .containsEntry("description", "Customer object")
                .containsEntry("status", "DRAFT")
                .doesNotContainKey("primaryKeyProperty")
                .doesNotContainKey("icon");
    }

    @Test
    void createRejectsDuplicateCodeAndReportsFailureToModel() {
        ModelingToolContext ctx = new ModelingToolContext(new AiModelingContext(
                "p1",
                List.of(Map.of("id", "obj-1", "name", "Customer", "code", "customer")),
                List.of(),
                List.of(),
                List.of()
        ));

        String result = new ObjectTypeTools(ctx).createObjectType("Customer Copy", "customer", null);

        assertThat(result).contains("\"status\":\"failed\"")
                .contains("ONTOLOGY_OBJECT_TYPE_CODE_EXISTS");
        AiToolEvent event = ctx.events().getFirst();
        assertThat(event.status()).isEqualTo(AiToolStatus.FAILED);
        assertThat(event.change()).isEmpty();
        assertThat(event.errorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_CODE_EXISTS");
    }

    @Test
    void updateRecordsBeforeAndMergedAfterPayload() {
        ModelingToolContext ctx = new ModelingToolContext(new AiModelingContext(
                "p1",
                List.of(Map.of("id", "obj-1", "name", "Customer", "code", "customer")),
                List.of(),
                List.of(),
                List.of()
        ));

        String result = new ObjectTypeTools(ctx).updateObjectType(
                "customer", "Account", null, "Account object");

        assertThat(result).contains("\"status\":\"applied\"");
        AiToolEvent event = ctx.events().getFirst();
        Map<String, Object> change = event.change();
        assertThat(event.type()).isEqualTo("object.update");
        assertThat(change.get("id")).isEqualTo("change-object-update-obj-1");
        assertThat(before(change)).containsEntry("name", "Customer");
        assertThat(after(change)).containsEntry("name", "Account")
                .containsEntry("code", "customer")
                .containsEntry("description", "Account object");
        assertThat(ctx.resolveObjectType("Account")).isPresent();
    }

    @Test
    void deleteRecordsBeforeAndRemovesObjectFromEffectiveView() {
        ModelingToolContext ctx = new ModelingToolContext(new AiModelingContext(
                "p1",
                List.of(Map.of("id", "obj-1", "name", "Customer", "code", "customer")),
                List.of(),
                List.of(),
                List.of()
        ));

        String result = new ObjectTypeTools(ctx).deleteObjectType("customer");

        assertThat(result).contains("\"status\":\"applied\"");
        AiToolEvent event = ctx.events().getFirst();
        assertThat(event.type()).isEqualTo("object.delete");
        assertThat(event.change().get("id")).isEqualTo("change-delete-obj-1");
        assertThat(before(event.change())).containsEntry("code", "customer");
        assertThat(event.change().get("after")).isNull();
        assertThat(ctx.resolveObjectType("customer")).isEmpty();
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
