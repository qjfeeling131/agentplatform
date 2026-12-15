-- Release Manager（agent_release_db）：发布、灰度规则与流量分配
CREATE TABLE IF NOT EXISTS agent_release (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    agent_id UUID NOT NULL,
    agent_version_id UUID NOT NULL,
    release_status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    traffic_percentage INTEGER NOT NULL DEFAULT 100,
    release_config JSONB NOT NULL DEFAULT '{}',
    created_by UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_release_agent ON agent_release(tenant_id, agent_id, created_at DESC);

CREATE TABLE IF NOT EXISTS agent_release_rule (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    release_id UUID NOT NULL,
    rule_type VARCHAR(32) NOT NULL,
    rule_config JSONB NOT NULL DEFAULT '{}',
    priority INTEGER NOT NULL DEFAULT 100,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_release_rule_release ON agent_release_rule(release_id, priority);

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

ALTER TABLE agent_release ENABLE ROW LEVEL SECURITY;
ALTER TABLE agent_release FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON agent_release;
CREATE POLICY tenant_isolation_policy ON agent_release
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on')
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on');

ALTER TABLE agent_release_rule ENABLE ROW LEVEL SECURITY;
ALTER TABLE agent_release_rule FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON agent_release_rule;
CREATE POLICY tenant_isolation_policy ON agent_release_rule
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on')
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on');
