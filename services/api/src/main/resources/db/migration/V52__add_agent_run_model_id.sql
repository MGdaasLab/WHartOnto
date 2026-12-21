-- services/api/src/main/resources/db/migration/V52__add_agent_run_model_id.sql
-- 草稿会话发送时绑定模型;执行器(M5-B)按该模型解析凭据与路由。
ALTER TABLE ai_agent_run ADD COLUMN model_id UUID;
