package com.mgdaas.whartonto.mcp;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WHONTO-38 Task 8：MCP 数据面工具文案与 API 同权声明。
 *
 * <p>数据级授权（对象类型可见性 / 属性查看脱敏 / 行标记 / 动作 Apply 拒绝）已在
 * Service 层对 MCP 工具同样生效；工具描述需显式告知 Agent：结果受这些授权约束。
 * 文档层面变更，无行为差异。
 */
@SpringBootTest
@ActiveProfiles("test")
class McpToolCatalogTests {

    private static final String DATA_GRANT_NOTICE =
            " Results are subject to data-level grants (object type visibility, property view masking,"
                    + " row markings, action apply).";

    @Autowired
    private McpToolCatalog catalog;

    @Test
    void dataFacingToolsDeclareDataLevelGrantNotice() {
        Map<String, String> descriptions = catalog.tools().stream()
                .collect(Collectors.toMap(
                        spec -> spec.tool().name(),
                        spec -> spec.tool().description() == null ? "" : spec.tool().description()));

        for (String toolName : List.of(
                "run.search_objects",
                "run.get_object",
                "run.aggregate_objects",
                "action.execute",
                "action.revert_run")) {
            assertThat(descriptions).containsKey(toolName);
            assertThat(descriptions.get(toolName))
                    .as("tool %s must end with the data-level grant notice", toolName)
                    .endsWith(DATA_GRANT_NOTICE);
        }
    }
}
