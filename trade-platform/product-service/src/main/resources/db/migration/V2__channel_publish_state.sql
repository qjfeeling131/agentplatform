-- 商品渠道级有效发布状态：与不可变的 product_publish_record 历史互补。
-- 复合主键保证同一商品在同一渠道只有一条当前状态，重复发布只更新不新增。
CREATE TABLE product_channel_publish_state (
    app_id          VARCHAR(64) NOT NULL,
    tenant_id       VARCHAR(64) NOT NULL,
    product_id      VARCHAR(64) NOT NULL,
    channel_code    VARCHAR(64) NOT NULL,
    status          VARCHAR(20) NOT NULL,
    product_version BIGINT      NOT NULL DEFAULT 0,
    published_at    TIMESTAMP WITH TIME ZONE,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_pcpstate PRIMARY KEY (app_id, tenant_id, product_id, channel_code)
);

CREATE INDEX idx_pcpstate_product ON product_channel_publish_state (app_id, tenant_id, product_id, status);
