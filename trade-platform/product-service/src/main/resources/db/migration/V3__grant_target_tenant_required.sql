-- 目标租户是渠道授权的必填边界，历史空值只能回收为授权方自己的租户。
UPDATE product_channel_grant
   SET target_tenant_id = tenant_id
 WHERE target_tenant_id IS NULL;

ALTER TABLE product_channel_grant
    ALTER COLUMN target_tenant_id SET NOT NULL;
