-- services/api/src/main/resources/db/migration/V53__make_agent_run_skill_key_nullable.sql
-- 技能选择是执行期模型的决定(AgentScope DynamicSkillMiddleware 模式),创建 run 时可不指定。
ALTER TABLE ai_agent_run ALTER COLUMN skill_key DROP NOT NULL;
