-- 渠道授权的目标租户不得隐式通配：历史空值收敛为授权方自己的租户，并强制非空。
UPDATE product_channel_grant
   SET target_tenant_id = tenant_id
 WHERE target_tenant_id IS NULL;

ALTER TABLE product_channel_grant
    ALTER COLUMN target_tenant_id SET NOT NULL;
