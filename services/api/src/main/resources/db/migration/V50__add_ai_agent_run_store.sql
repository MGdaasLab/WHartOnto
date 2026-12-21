-- services/api/src/main/resources/db/migration/V50__add_ai_agent_run_store.sql
CREATE TABLE ai_agent_run (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES project(id) ON DELETE CASCADE,
    conversation_id UUID,
    scenario VARCHAR(50) NOT NULL,
    skill_key VARCHAR(100) NOT NULL,
    skill_scope VARCHAR(20) NOT NULL,
    execution_mode VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    principal_type VARCHAR(20) NOT NULL,
    principal_id UUID NOT NULL,
    lease_owner VARCHAR(100),
    lease_until TIMESTAMP WITH TIME ZONE,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    finished_at TIMESTAMP WITH TIME ZONE,
    error_code VARCHAR(60),
    error_message VARCHAR(512)
);

CREATE INDEX idx_ai_agent_run_project_created ON ai_agent_run(project_id, created_at DESC);
CREATE INDEX idx_ai_agent_run_conversation ON ai_agent_run(conversation_id);

CREATE TABLE ai_agent_event (
    id UUID PRIMARY KEY,
    run_id UUID NOT NULL REFERENCES ai_agent_run(id) ON DELETE CASCADE,
    project_id UUID NOT NULL,
    sequence_number BIGINT NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    payload_json TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uk_ai_agent_event_seq UNIQUE (run_id, sequence_number)
);

CREATE INDEX idx_ai_agent_event_run ON ai_agent_event(run_id, sequence_number);

CREATE TABLE ai_agent_invocation (
    id UUID PRIMARY KEY,
    run_id UUID NOT NULL REFERENCES ai_agent_run(id) ON DELETE CASCADE,
    project_id UUID NOT NULL,
    tool_name VARCHAR(150) NOT NULL,
    args_json TEXT NOT NULL,
    args_hash VARCHAR(64) NOT NULL,
    risk VARCHAR(20) NOT NULL,
    execution_mode VARCHAR(30) NOT NULL,
    decision VARCHAR(20) NOT NULL,
    status VARCHAR(30) NOT NULL,
    idempotency_key VARCHAR(100),
    result_json TEXT,
    error_code VARCHAR(60),
    approved_by UUID,
    approved_at TIMESTAMP WITH TIME ZONE,
    expires_at TIMESTAMP WITH TIME ZONE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_ai_agent_invocation_run ON ai_agent_invocation(run_id, created_at);
-- PostgreSQL NULLS DISTINCT 语义下多行 NULL 不冲突；H2 同样允许，幂等键唯一性由服务层按需校验
CREATE UNIQUE INDEX uk_ai_agent_invocation_idem ON ai_agent_invocation(idempotency_key);
