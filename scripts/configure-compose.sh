#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
if [ -e .env ]; then echo '.env 已存在，已保留原配置'; exit 0; fi
umask 077
set -C
( for key in JWT_SECRET SERVICE_KEY MYSQL_ROOT_PASSWORD USERS_DB_PASSWORD MENU_DB_PASSWORD ORDERS_DB_PASSWORD NOTICES_DB_PASSWORD REDIS_PASSWORD BOOTSTRAP_OWNER_PASSWORD BOOTSTRAP_SECOND_OWNER_PASSWORD; do
    printf '%s=%s\n' "$key" "$(openssl rand -hex 32)"
  done
  printf '%s\n' 'DEMO_ACCOUNTS=false' 'DEMO_PAYMENT=false' 'WX_PAY_ENABLED=false' 'PUBLIC_BIND=127.0.0.1' 'HTTP_PORT=8088'
) > .env
echo '已创建 .env，可按 README 选择本地演示或真实微信支付。'
