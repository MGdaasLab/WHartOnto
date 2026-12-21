package com.mgdaas.whartonto.ai.harness.skill;

import com.mgdaas.whartonto.common.error.AppException;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class SkillRegistry {
    private static final String LOCATION_PATTERN = "classpath*:skills/*/SKILL.md";

    private final Map<String, SkillDescriptor> skills = new ConcurrentHashMap<>();

    public SkillRegistry() {
        try {
            for (Resource resource : new PathMatchingResourcePatternResolver().getResources(LOCATION_PATTERN)) {
                SkillDescriptor skill = parse(resource);
                skills.put(skill.key(), skill);
            }
        } catch (IOException exception) {
            throw new AppException("AI_SKILL_INVALID", "Failed to scan built-in skills");
        }
    }

    public List<SkillDescriptor> list() {
        return skills.values().stream()
                .sorted(Comparator.comparing(SkillDescriptor::key))
                .toList();
    }

    public SkillDescriptor require(String key) {
        SkillDescriptor skill = skills.get(key);
        if (skill == null) {
            throw new AppException("AI_SKILL_NOT_FOUND", "Skill not found: " + key);
        }
        return skill;
    }

    public String readBody(SkillDescriptor skill) {
        return skill.instructions();
    }

    private SkillDescriptor parse(Resource resource) {
        String key;
        String content;
        try {
            String url = resource.getURL().toString();
            key = url.substring(url.indexOf("/skills/") + "/skills/".length(), url.lastIndexOf("/SKILL.md"));
            try (var in = resource.getInputStream()) {
                content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (IOException | RuntimeException exception) {
            throw new AppException("AI_SKILL_INVALID", "Failed to read skill resource");
        }
        if (!content.startsWith("---")) {
            throw new AppException("AI_SKILL_INVALID", "Skill missing frontmatter: " + key);
        }
        String[] lines = content.split("\n", -1);
        String name = null;
        String description = "";
        int bodyStart = lines.length;
        int separators = 0;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].trim().equals("---")) {
                separators++;
                if (separators == 2) {
                    bodyStart = i + 1;
                    break;
                }
                continue;
            }
            if (separators == 1 && lines[i].contains(":")) {
                String[] pair = lines[i].split(":", 2);
                if (pair[0].trim().equals("name")) {
                    name = pair[1].trim();
                } else if (pair[0].trim().equals("description")) {
                    description = pair[1].trim();
                }
            }
        }
        if (name == null || bodyStart >= lines.length) {
            throw new AppException("AI_SKILL_INVALID", "Skill frontmatter missing name: " + key);
        }
        String instructions = String.join("\n", java.util.Arrays.asList(lines).subList(bodyStart, lines.length)).trim();
        return new SkillDescriptor(key, name, description, instructions);
    }
}
