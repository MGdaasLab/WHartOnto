package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.agent.FallbackToolCall;
import com.mgdaas.whartonto.ai.agent.FallbackToolDispatcher;
import com.mgdaas.whartonto.ai.agent.FallbackToolPlan;
import com.mgdaas.whartonto.ai.agent.tool.ModelingToolContext;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
import com.mgdaas.whartonto.ai.model.AiToolEvent;
import com.mgdaas.whartonto.ai.model.AiToolStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FallbackToolDispatcherTests {
    @Test
    void dispatchesStructuredToolPlanThroughSharedTools() {
        ModelingToolContext ctx = new ModelingToolContext(AiModelingContext.empty());
        FallbackToolPlan plan = new FallbackToolPlan(List.of(new FallbackToolCall(
                "create_object_type",
                Map.of("name", "Customer", "code", "customer")
        )));

        new FallbackToolDispatcher().dispatch(plan, ctx);

        assertThat(ctx.events()).hasSize(1);
        assertThat(ctx.events().getFirst().status()).isEqualTo(AiToolStatus.APPLIED);
        assertThat(ctx.events().getFirst().type()).isEqualTo("object.create");
    }

    @Test
    void normalizesPropertyAliasAcrossFallbackToolCalls() {
        ModelingToolContext ctx = new ModelingToolContext(AiModelingContext.empty());
        FallbackToolPlan plan = new FallbackToolPlan(List.of(
                new FallbackToolCall(
                        "create_object_type",
                        Map.of("name", "Product", "code", "product")
                ),
                new FallbackToolCall(
                        "add_property",
                        Map.of(
                                "object", "product",
                                "name", "Price",
                                "code", "price",
                                "dataType", "decimal"
                        )
                )
        ));

        new FallbackToolDispatcher().dispatch(plan, ctx);

        assertThat(ctx.events()).hasSize(2);
        assertThat(ctx.events()).extracting(event -> event.status())
                .containsExactly(AiToolStatus.APPLIED, AiToolStatus.APPLIED);
        Object after = ctx.events().get(1).change().get("after");
        assertThat(after).isInstanceOf(Map.class);
        assertThat(((Map<?, ?>) after).get("dataType")).isEqualTo("number");
    }

    @Test
    void recordsUnknownToolAsFailedEvent() {
        ModelingToolContext ctx = new ModelingToolContext(AiModelingContext.empty());
        FallbackToolPlan plan = new FallbackToolPlan(List.of(new FallbackToolCall("rename_everything", Map.of())));

        new FallbackToolDispatcher().dispatch(plan, ctx);

        assertThat(ctx.events()).hasSize(1);
        assertThat(ctx.events().getFirst().status()).isEqualTo(AiToolStatus.FAILED);
        assertThat(ctx.events().getFirst().errorCode()).isEqualTo("AI_TOOL_UNKNOWN");
    }

    @Test
    void dispatchesPropertyLevelPrimaryKeyToolsWithSharedSemantics() {
        ModelingToolContext ctx = new ModelingToolContext(AiModelingContext.empty());
        FallbackToolPlan plan = new FallbackToolPlan(List.of(
                new FallbackToolCall(
                        "create_object_type",
                        Map.of("name", "Customer", "code", "customer")
                ),
                new FallbackToolCall(
                        "add_property",
                        Map.of(
                                "object", "customer",
                                "name", "Customer ID",
                                "code", "customer_id",
                                "dataType", "string",
                                "primaryKey", true
                        )
                ),
                new FallbackToolCall(
                        "set_primary_key",
                        Map.of("object", "customer", "property", "customer_id")
                ),
                new FallbackToolCall(
                        "clear_primary_key",
                        Map.of("object", "customer")
                )
        ));

        new FallbackToolDispatcher().dispatch(plan, ctx);

        assertThat(ctx.events()).extracting(AiToolEvent::type)
                .containsExactly(
                        "object.create",
                        "property.create",
                        "object.update",
                        "object.update",
                        "object.update"
                );
        assertThat(ctx.events()).extracting(AiToolEvent::status)
                .containsOnly(AiToolStatus.APPLIED);
        assertThat(ctx.resolveObjectType("customer").orElseThrow())
                .containsEntry("primaryKeyProperty", null);
    }
}
