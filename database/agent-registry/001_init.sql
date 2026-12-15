-- Agent Registry（agent_registry_db）：Agent 定义、版本、模型/Skill/插件/知识库注册
CREATE TABLE IF NOT EXISTS agent_definition (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    agent_code VARCHAR(64) NOT NULL,
    agent_name VARCHAR(128) NOT NULL,
    description TEXT,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    current_version_id UUID,
    created_by UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    deleted_at TIMESTAMPTZ,
    UNIQUE (tenant_id, agent_code)
);

CREATE TABLE IF NOT EXISTS agent_version (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    agent_id UUID NOT NULL,
    version VARCHAR(32) NOT NULL,
    engine_type VARCHAR(32) NOT NULL,
    engine_version VARCHAR(64),
    agent_config JSONB NOT NULL DEFAULT '{}',
    engine_config JSONB NOT NULL DEFAULT '{}',
    engine_config_schema_version VARCHAR(32) NOT NULL DEFAULT 'v1',
    platform_config_schema_version VARCHAR(32) NOT NULL DEFAULT 'v1',
    publish_status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    created_by UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (agent_id, version)
);

CREATE INDEX IF NOT EXISTS idx_agent_version_agent ON agent_version(agent_id, created_at DESC);

CREATE TABLE IF NOT EXISTS model_registry (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    provider VARCHAR(64) NOT NULL,
    model_name VARCHAR(128) NOT NULL,
    api_base VARCHAR(255),
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    config JSONB NOT NULL DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, provider, model_name)
);

CREATE TABLE IF NOT EXISTS skill_registry (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    skill_code VARCHAR(64) NOT NULL,
    skill_name VARCHAR(128) NOT NULL,
    description TEXT,
    version VARCHAR(32) NOT NULL DEFAULT '1.0.0',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    schema JSONB NOT NULL DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, skill_code)
);

CREATE TABLE IF NOT EXISTS plugin_registry (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    plugin_code VARCHAR(64) NOT NULL,
    plugin_name VARCHAR(128) NOT NULL,
    plugin_type VARCHAR(20) NOT NULL DEFAULT 'TOOL',
    endpoint VARCHAR(255),
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    config JSONB NOT NULL DEFAULT '{}',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, plugin_code)
);

CREATE TABLE IF NOT EXISTS knowledge_base (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    kb_code VARCHAR(64) NOT NULL,
    kb_name VARCHAR(128) NOT NULL,
    description TEXT,
    document_count INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (tenant_id, kb_code)
);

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

ALTER TABLE agent_definition ENABLE ROW LEVEL SECURITY;
ALTER TABLE agent_definition FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON agent_definition;
CREATE POLICY tenant_isolation_policy ON agent_definition
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on')
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on');

ALTER TABLE agent_version ENABLE ROW LEVEL SECURITY;
ALTER TABLE agent_version FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON agent_version;
CREATE POLICY tenant_isolation_policy ON agent_version
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on')
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on');

ALTER TABLE model_registry ENABLE ROW LEVEL SECURITY;
ALTER TABLE model_registry FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON model_registry;
CREATE POLICY tenant_isolation_policy ON model_registry
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on')
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on');

ALTER TABLE skill_registry ENABLE ROW LEVEL SECURITY;
ALTER TABLE skill_registry FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON skill_registry;
CREATE POLICY tenant_isolation_policy ON skill_registry
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on')
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on');

ALTER TABLE plugin_registry ENABLE ROW LEVEL SECURITY;
ALTER TABLE plugin_registry FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON plugin_registry;
CREATE POLICY tenant_isolation_policy ON plugin_registry
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on')
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on');

ALTER TABLE knowledge_base ENABLE ROW LEVEL SECURITY;
ALTER TABLE knowledge_base FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON knowledge_base;
CREATE POLICY tenant_isolation_policy ON knowledge_base
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on')
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid
           OR current_setting('app.bypass_rls', true) = 'on');
