-- 渠道级有效发布状态。product_publish_record 保留不可变历史，
-- 本表通过复合主键保证同一应用、租户、商品、渠道仅有一条当前状态。
CREATE TABLE product_channel_publish_state (
    app_id          VARCHAR(64)  NOT NULL,
    tenant_id       VARCHAR(64)  NOT NULL,
    product_id      VARCHAR(64)  NOT NULL,
    channel_code    VARCHAR(64)  NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    product_version BIGINT       NOT NULL,
    published_at    TIMESTAMP WITH TIME ZONE,
    updated_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_product_channel_publish_state
        PRIMARY KEY (app_id, tenant_id, product_id, channel_code),
    CONSTRAINT ck_product_channel_publish_status
        CHECK (status IN ('PUBLISHED', 'OFF_SHELF'))
);

CREATE INDEX idx_channel_publish_product
    ON product_channel_publish_state (app_id, tenant_id, product_id, status);
