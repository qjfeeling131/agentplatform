#!/bin/bash
# 创建应用账号：非超级用户（保证 FORCE RLS 对应用账号生效），但允许自动建库
set -e

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres <<-EOSQL
    CREATE ROLE eap LOGIN CREATEDB PASSWORD '${EAP_PG_PASSWORD}';
EOSQL
