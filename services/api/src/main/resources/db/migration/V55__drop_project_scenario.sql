-- 移除项目业务场景字段:新建/编辑项目不再选择业务场景,项目域统一按通用经营运作。
-- ai_agent_run.scenario 是 AI 运行场景,与项目业务场景无关,保持不变。
ALTER TABLE project DROP COLUMN IF EXISTS scenario;
