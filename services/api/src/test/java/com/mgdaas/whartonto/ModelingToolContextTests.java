package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.agent.tool.ModelingChanges;
import com.mgdaas.whartonto.ai.agent.tool.ModelingToolContext;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
import com.mgdaas.whartonto.ai.model.AiToolEvent;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ModelingToolContextTests {
    @Test
    void recordsAppliedChangeAndResolvesCreatedObject() {
        ModelingToolContext ctx = new ModelingToolContext(AiModelingContext.empty());
        Map<String, Object> change = ModelingChanges.change(
                "object.create",
                "obj-1",
                "Customer",
                null,
                Map.of("id", "obj-1", "name", "Customer", "code", "customer"),
                "create customer"
        );

        ctx.record(AiToolEvent.applied("tool-1", "object.create", "ok", change, "Customer"));

        assertThat(ctx.resolveObjectType("Customer")).isPresent();
        assertThat(ctx.resolveObjectType("customer")).isPresent();
        assertThat(ctx.resolveObjectType("obj-1")).isPresent();
        assertThat(ctx.hasObjectCode("customer")).isTrue();
        assertThat(ctx.events()).hasSize(1);
        assertThat(ctx.workingChanges()).containsExactly(change);
    }

    @Test
    void workingUpdateReplacesEntityAndDeleteRemovesIt() {
        AiModelingContext base = new AiModelingContext(
                "p1",
                List.of(
                        Map.of("id", "obj-1", "name", "Customer", "code", "customer"),
                        Map.of("id", "obj-2", "name", "Order", "code", "order")
                ),
                List.of(),
                List.of(),
                List.of(
                        ModelingChanges.change(
                                "object.update",
                                "obj-1",
                                "Account",
                                Map.of("id", "obj-1", "name", "Customer", "code", "customer"),
                                Map.of("id", "obj-1", "name", "Account", "code", "customer"),
                                "update object"
                        ),
                        ModelingChanges.change(
                                "object.delete",
                                "obj-2",
                                "Order",
                                Map.of("id", "obj-2", "name", "Order", "code", "order"),
                                null,
                                "delete object"
                        )
                )
        );

        ModelingToolContext ctx = new ModelingToolContext(base);

        assertThat(ctx.resolveObjectType("Account")).isPresent();
        assertThat(ctx.resolveObjectType("Customer")).isEmpty();
        assertThat(ctx.resolveObjectType("Order")).isEmpty();
        assertThat(ctx.objectTypes()).hasSize(1);
    }

    @Test
    void resolvesPropertiesWithinEffectiveObjectScope() {
        AiModelingContext base = new AiModelingContext(
                "p1",
                List.of(Map.of("id", "obj-1", "name", "Customer", "code", "customer")),
                List.of(Map.of("id", "prop-1", "objectTypeId", "obj-1", "name", "Name", "code", "name")),
                List.of(),
                List.of(ModelingChanges.change(
                        "property.create",
                        "prop-2",
                        "Level",
                        null,
                        Map.of("id", "prop-2", "objectTypeId", "obj-1", "name", "Level", "code", "level"),
                        "create property"
                ))
        );

        ModelingToolContext ctx = new ModelingToolContext(base);

        assertThat(ctx.resolveProperty("obj-1", "name")).isPresent();
        assertThat(ctx.resolveProperty("obj-1", "Level")).isPresent();
        assertThat(ctx.hasPropertyCode("obj-1", "level")).isTrue();
        assertThat(ctx.resolveProperty("other", "level")).isEmpty();
    }

    @Test
    void changeIdFollowsFrontendConventions() {
        assertThat(ModelingChanges.changeId("object.create", "e1")).isEqualTo("change-e1");
        assertThat(ModelingChanges.changeId("object.update", "e1")).isEqualTo("change-object-update-e1");
        assertThat(ModelingChanges.changeId("object.delete", "e1")).isEqualTo("change-delete-e1");
        assertThat(ModelingChanges.changeId("property.create", "e1")).isEqualTo("change-property-e1");
        assertThat(ModelingChanges.changeId("property.update", "e1")).isEqualTo("change-property-update-e1");
        assertThat(ModelingChanges.changeId("property.delete", "e1")).isEqualTo("change-property-delete-e1");
        assertThat(ModelingChanges.changeId("link.create", "e1")).isEqualTo("change-e1");
        assertThat(ModelingChanges.changeId("link.update", "e1")).isEqualTo("change-link-update-e1");
        assertThat(ModelingChanges.changeId("link.delete", "e1")).isEqualTo("change-link-delete-e1");
        assertThat(ModelingChanges.changeId("layout.update", "e1")).isEqualTo("change-layout-e1");
    }

    @Test
    void deterministicEntityIdIsStableForSameInputs() {
        Map<String, Object> args = Map.of("name", "Customer", "code", "customer");

        String first = ModelingChanges.deterministicEntityId("create_object_type", "object.create", 1, args);
        String second = ModelingChanges.deterministicEntityId("create_object_type", "object.create", 1, args);

        assertThat(first).isEqualTo(second);
        assertThat(ModelingChanges.deterministicEntityId("create_object_type", "object.create", 2, args))
                .isNotEqualTo(first);
    }
}
