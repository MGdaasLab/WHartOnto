package com.mgdaas.whartonto.ai.agent.tool;

import com.mgdaas.whartonto.ai.model.AiToolEvent;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

import java.util.Map;

import static com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes.INVALID_REQUEST;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.nullableText;

public class LayoutTools {
    private static final String LAYOUT_UPDATE = "layout.update";
    private static final String CANVAS_ENTITY_ID = "canvas";
    private static final String CANVAS_ENTITY_NAME = "画布布局";

    private final ModelingToolContext ctx;

    public LayoutTools(ModelingToolContext ctx) {
        this.ctx = ctx;
    }

    @Tool(name = "update_layout", description = "Update the ontology canvas layout JSON.")
    public String updateLayout(
            @ToolParam(name = "layoutJson", description = "Serialized canvas layout JSON") String layoutJson
    ) {
        String nextLayoutJson = nullableText(layoutJson);
        if (nextLayoutJson == null) {
            ctx.record(AiToolEvent.failed("update_layout", LAYOUT_UPDATE,
                    "update_layout(canvas) -> 必填字段缺失", CANVAS_ENTITY_ID, INVALID_REQUEST));
            return ToolResults.failed(INVALID_REQUEST, "必填字段缺失");
        }

        String summary = "更新画布布局";
        Map<String, Object> change = ModelingChanges.change(
                LAYOUT_UPDATE,
                CANVAS_ENTITY_ID,
                CANVAS_ENTITY_NAME,
                ctx.layoutJson(),
                nextLayoutJson,
                summary
        );
        ctx.record(AiToolEvent.applied("update_layout", LAYOUT_UPDATE,
                "update_layout(canvas) -> 已写入 diff", change, CANVAS_ENTITY_ID));
        return ToolResults.applied(CANVAS_ENTITY_ID, summary);
    }
}
