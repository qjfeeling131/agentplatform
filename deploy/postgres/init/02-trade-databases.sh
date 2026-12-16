#!/bin/bash
# 创建公共交易平台的独立数据库与账号（订单中心 / 支付中心）。
set -e

: "${ORDER_DB_PASSWORD:=order_center}"
: "${PAYMENT_DB_PASSWORD:=payment_center}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres <<-EOSQL
DO \$\$
BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'order_center') THEN
    CREATE ROLE order_center LOGIN PASSWORD '${ORDER_DB_PASSWORD}';
  ELSE
    ALTER ROLE order_center WITH LOGIN PASSWORD '${ORDER_DB_PASSWORD}';
  END IF;
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'payment_center') THEN
    CREATE ROLE payment_center LOGIN PASSWORD '${PAYMENT_DB_PASSWORD}';
  ELSE
    ALTER ROLE payment_center WITH LOGIN PASSWORD '${PAYMENT_DB_PASSWORD}';
  END IF;
END
\$\$;
EOSQL

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres <<-EOSQL
SELECT 'CREATE DATABASE order_center OWNER order_center'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'order_center')\gexec
SELECT 'CREATE DATABASE payment_center OWNER payment_center'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'payment_center')\gexec
EOSQL
