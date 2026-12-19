CREATE TABLE app_registry (
    app_id      VARCHAR(64) PRIMARY KEY,
    app_name    VARCHAR(128) NOT NULL,
    app_type    VARCHAR(32) NOT NULL,
    status      VARCHAR(16) NOT NULL,
    contact     VARCHAR(256),
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE app_tenant_binding (
    app_id      VARCHAR(64) NOT NULL,
    tenant_id   VARCHAR(64) NOT NULL,
    status      VARCHAR(16) NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_app_tenant_binding PRIMARY KEY (app_id, tenant_id),
    CONSTRAINT fk_app_tenant_binding_app FOREIGN KEY (app_id) REFERENCES app_registry (app_id)
);

CREATE INDEX idx_app_tenant_binding_tenant_status
    ON app_tenant_binding (tenant_id, status);
