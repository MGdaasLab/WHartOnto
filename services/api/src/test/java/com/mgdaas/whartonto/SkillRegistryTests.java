package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.harness.skill.SkillDescriptor;
import com.mgdaas.whartonto.ai.harness.skill.SkillRegistry;
import com.mgdaas.whartonto.common.error.AppException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SkillRegistryTests {

    private final SkillRegistry registry = new SkillRegistry();

    @Test
    void listsBothBuiltInSkillsSortedByKey() {
        List<SkillDescriptor> skills = registry.list();
        assertThat(skills).extracting(SkillDescriptor::key)
                .containsExactly("ontology-analysis", "ontology-modeling");
    }

    @Test
    void requireLoadsInstructionsBody() {
        SkillDescriptor skill = registry.require("ontology-modeling");
        assertThat(skill.name()).isEqualTo("Ontology Modeling");
        assertThat(registry.readBody(skill)).contains("建模指令");
    }

    @Test
    void requireRejectsUnknownSkill() {
        AppException exception = assertThrows(AppException.class, () -> registry.require("no-such-skill"));
        assertThat(exception.getErrorCode()).isEqualTo("AI_SKILL_NOT_FOUND");
    }
}
