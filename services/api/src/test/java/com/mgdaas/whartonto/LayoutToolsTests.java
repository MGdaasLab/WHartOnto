package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.agent.tool.LayoutTools;
import com.mgdaas.whartonto.ai.agent.tool.ModelingToolContext;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
import com.mgdaas.whartonto.ai.model.AiToolEvent;
import com.mgdaas.whartonto.ai.model.AiToolStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LayoutToolsTests {
    @Test
    void updateLayoutRecordsLayoutChange() {
        ModelingToolContext ctx = new ModelingToolContext(new AiModelingContext(
                "p1", List.of(), List.of(), List.of(), List.of(), "{\"nodes\":[]}"
        ));

        String result = new LayoutTools(ctx).updateLayout("{\"nodes\":[{\"id\":\"obj-1\",\"position\":{\"x\":1,\"y\":2}}]}");

        assertThat(result).contains("\"status\":\"applied\"");
        AiToolEvent event = ctx.events().getFirst();
        assertThat(event.status()).isEqualTo(AiToolStatus.APPLIED);
        assertThat(event.type()).isEqualTo("layout.update");
        Map<String, Object> change = event.change();
        assertThat(change.get("id")).isEqualTo("change-layout-canvas");
        assertThat(change.get("entityId")).isEqualTo("canvas");
        assertThat(change.get("entityName")).isEqualTo("画布布局");
        assertThat(change.get("before")).isEqualTo("{\"nodes\":[]}");
        assertThat(change.get("after")).isEqualTo("{\"nodes\":[{\"id\":\"obj-1\",\"position\":{\"x\":1,\"y\":2}}]}");
    }

    @Test
    void updateLayoutRejectsBlankPayload() {
        ModelingToolContext ctx = new ModelingToolContext(AiModelingContext.empty());

        String result = new LayoutTools(ctx).updateLayout(" ");

        assertThat(result).contains("\"status\":\"failed\"").contains("ONTOLOGY_INVALID_REQUEST");
        assertThat(ctx.events().getFirst().status()).isEqualTo(AiToolStatus.FAILED);
    }
}
