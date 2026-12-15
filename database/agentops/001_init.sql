-- AgentOps（agent_ops_db）：执行、用量与事件；事件表按时间分区，支持高频写入
CREATE TABLE IF NOT EXISTS agent_execution (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    agent_id UUID NOT NULL,
    agent_version_id UUID NOT NULL,
    engine_type VARCHAR(32) NOT NULL,
    user_id UUID,
    session_id VARCHAR(128),
    trace_id VARCHAR(128) NOT NULL,
    execution_status VARCHAR(32) NOT NULL,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    duration_ms BIGINT,
    error_code VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_execution_tenant_time ON agent_execution(tenant_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_execution_trace ON agent_execution(trace_id);
CREATE INDEX IF NOT EXISTS idx_execution_agent ON agent_execution(tenant_id, agent_id, created_at DESC);

CREATE TABLE IF NOT EXISTS agent_usage_record (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    execution_id UUID NOT NULL,
    model_provider VARCHAR(64),
    model_name VARCHAR(128),
    prompt_tokens BIGINT NOT NULL DEFAULT 0,
    completion_tokens BIGINT NOT NULL DEFAULT 0,
    total_tokens BIGINT NOT NULL DEFAULT 0,
    estimated_cost NUMERIC(20, 8) NOT NULL DEFAULT 0,
    currency VARCHAR(8) NOT NULL DEFAULT 'USD',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_usage_tenant_time ON agent_usage_record(tenant_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_usage_execution ON agent_usage_record(execution_id);

CREATE TABLE IF NOT EXISTS agent_event (
    id UUID NOT NULL,
    tenant_id UUID NOT NULL,
    execution_id UUID NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    event_payload JSONB NOT NULL DEFAULT '{}',
    trace_id VARCHAR(128),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (id, created_at)
) PARTITION BY RANGE (created_at);

CREATE TABLE IF NOT EXISTS agent_event_default PARTITION OF agent_event DEFAULT;

CREATE INDEX IF NOT EXISTS idx_event_execution ON agent_event(execution_id, created_at);
CREATE INDEX IF NOT EXISTS idx_event_tenant_type ON agent_event(tenant_id, event_type, created_at DESC);

CREATE TABLE IF NOT EXISTS event_outbox (
    id UUID PRIMARY KEY,
    aggregate_type VARCHAR(64) NOT NULL,
    aggregate_id VARCHAR(128) NOT NULL,
    tenant_id UUID,
    event_type VARCHAR(128) NOT NULL,
    payload JSONB NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    retry_count INTEGER NOT NULL DEFAULT 0,
    next_retry_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    published_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_outbox_pending ON event_outbox(status, next_retry_at, created_at);

ALTER TABLE agent_execution ENABLE ROW LEVEL SECURITY;
ALTER TABLE agent_execution FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON agent_execution;
CREATE POLICY tenant_isolation_policy ON agent_execution
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on')
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on');

ALTER TABLE agent_usage_record ENABLE ROW LEVEL SECURITY;
ALTER TABLE agent_usage_record FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON agent_usage_record;
CREATE POLICY tenant_isolation_policy ON agent_usage_record
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on')
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on');

ALTER TABLE agent_event ENABLE ROW LEVEL SECURITY;
ALTER TABLE agent_event FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON agent_event;
CREATE POLICY tenant_isolation_policy ON agent_event
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on')
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on');
