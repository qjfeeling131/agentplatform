#!/bin/bash
# 公共交易中心数据库与业务角色（订单 / 支付 / 商品）。
# 仅在 PostgreSQL 数据卷首次初始化时由官方镜像执行；已存在的库/角色会跳过，保证幂等。
# 注意：存量数据卷不会重跑本脚本，需手工 CREATE ROLE/DATABASE（见部署文档/实施计划）。
set -e

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres <<-'EOSQL'
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'order_center') THEN
        CREATE ROLE order_center LOGIN PASSWORD 'order_center';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'payment_center') THEN
        CREATE ROLE payment_center LOGIN PASSWORD 'payment_center';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'product_center') THEN
        CREATE ROLE product_center LOGIN PASSWORD 'product_center';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'app_registry') THEN
        CREATE ROLE app_registry LOGIN PASSWORD 'app_registry';
    END IF;
END
$$;

SELECT 'CREATE DATABASE order_center OWNER order_center'
 WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'order_center')\gexec
SELECT 'CREATE DATABASE payment_center OWNER payment_center'
 WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'payment_center')\gexec
SELECT 'CREATE DATABASE product_center OWNER product_center'
 WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'product_center')\gexec
SELECT 'CREATE DATABASE app_registry OWNER app_registry'
 WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'app_registry')\gexec
EOSQL
