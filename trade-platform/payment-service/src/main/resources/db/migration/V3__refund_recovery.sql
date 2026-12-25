-- REF-006 退款卡住主动查单补偿：为 refund_order 增加连续查单尝试次数与最近查单时间。
-- 与 payment_order 在 V2 中的同名字段保持一致；PostgreSQL 与 H2(PostgreSQL 兼容模式) 均支持
-- ADD COLUMN IF NOT EXISTS，保证在已手工加列的环境可重复执行。

ALTER TABLE refund_order ADD COLUMN IF NOT EXISTS recovery_attempts INTEGER NOT NULL DEFAULT 0;
ALTER TABLE refund_order ADD COLUMN IF NOT EXISTS last_recovery_at TIMESTAMP WITH TIME ZONE;

CREATE INDEX IF NOT EXISTS idx_refund_order_stuck_recovery
    ON refund_order (status, updated_at);
