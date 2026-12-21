package com.mgdaas.whartonto.ai.harness.api;

import com.mgdaas.whartonto.ai.harness.service.AgentRunService;
import com.mgdaas.whartonto.ai.harness.skill.SkillDescriptor;
import com.mgdaas.whartonto.ai.harness.skill.SkillRegistry;
import com.mgdaas.whartonto.common.api.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * 技能目录只读端点:供前端 / 选择菜单与自动选择展示使用。
 * 权限与 run 读路径一致(AI_CONFIG_READ),技能内容正文不在此返回——渐进加载由 run 执行器消费。
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/ai/skills")
public class SkillCatalogController {
    private final SkillRegistry skillRegistry;
    private final AgentRunService runService;

    public SkillCatalogController(SkillRegistry skillRegistry, AgentRunService runService) {
        this.skillRegistry = skillRegistry;
        this.runService = runService;
    }

    @GetMapping
    public ApiResponse<List<SkillDto>> list(@PathVariable UUID projectId) {
        runService.requireProjectAccess(projectId);
        return ApiResponse.ok(skillRegistry.list().stream()
                .map(SkillDto::from)
                .toList());
    }

    public record SkillDto(String key, String name, String description) {
        static SkillDto from(SkillDescriptor skill) {
            return new SkillDto(skill.key(), skill.name(), skill.description());
        }
    }
}
