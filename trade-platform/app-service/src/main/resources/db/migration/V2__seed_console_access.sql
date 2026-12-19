-- 与既有 IAM 管理控制台及默认演示租户对齐，保证首次部署后已有登录会话可访问交易接口。
-- 新业务应用和新增租户仍须通过 /internal/v1/apps 管理接口登记与绑定。
INSERT INTO app_registry (app_id, app_name, app_type, status, contact, created_at, updated_at)
VALUES ('c7b0e833-8206-55db-8c0f-93057db3415c', 'Agent 平台管理控制台', 'CONSOLE',
        'ACTIVE', NULL, NOW(), NOW())
ON CONFLICT DO NOTHING;

INSERT INTO app_tenant_binding (app_id, tenant_id, status, created_at, updated_at)
VALUES ('c7b0e833-8206-55db-8c0f-93057db3415c', 'd47aa065-d3a5-53c6-969d-05a715272e79',
        'ACTIVE', NOW(), NOW())
ON CONFLICT DO NOTHING;

INSERT INTO app_tenant_binding (app_id, tenant_id, status, created_at, updated_at)
VALUES ('c7b0e833-8206-55db-8c0f-93057db3415c', '16ec5aac-4c02-5556-b389-d72fcd3a3623',
        'ACTIVE', NOW(), NOW())
ON CONFLICT DO NOTHING;
