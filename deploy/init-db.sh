#!/bin/sh
set -eu
for service in users menu orders notices; do
    case "$service" in
      users) db_pass=$USERS_DB_PASSWORD ;;
      menu) db_pass=$MENU_DB_PASSWORD ;;
      orders) db_pass=$ORDERS_DB_PASSWORD ;;
      notices) db_pass=$NOTICES_DB_PASSWORD ;;
    esac
    case "$db_pass" in ''|*[!0-9a-fA-F]*) echo "Database passwords must be generated hex values" >&2; exit 1 ;; esac
    MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot <<SQL
CREATE DATABASE IF NOT EXISTS ue_${service} CHARACTER SET utf8mb4;
CREATE USER IF NOT EXISTS 'ue_${service}'@'%' IDENTIFIED BY '${db_pass}';
GRANT ALL ON ue_${service}.* TO 'ue_${service}'@'%';
SQL
done
