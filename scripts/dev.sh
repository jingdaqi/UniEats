#!/usr/bin/env bash
# Foreground launcher for a private local demo, backed by separate H2 files.
set -euo pipefail
cd "$(dirname "$0")/.."
project_dir=$PWD
sample_dir=
web_dir="$project_dir/web"
run_dir="${UNIEATS_STATE_DIR:-$PWD/.local}"
gateway_port=8080
web_port=5173
redis_port=16379
case "${1:-}" in
  --sample)
    sample_dir=$(mktemp -d "${TMPDIR:-/tmp}/unieats-sample.XXXXXXXX")
    run_dir="$sample_dir"
    web_dir="$run_dir/web"
    gateway_port=18080
    web_port=5174
    redis_port=16380
    ;;
  "") ;;
  *) echo "Usage: ./scripts/dev.sh [--sample]" >&2; exit 2 ;;
esac
user_port=$((gateway_port+21))
menu_port=$((gateway_port+22))
order_port=$((gateway_port+23))
notification_port=$((gateway_port+24))
mkdir -p "$run_dir/logs" "$run_dir/redis" "$run_dir/db"
umask 077
for cmd in java mvn node npm openssl redis-server redis-cli curl; do
  command -v "$cmd" >/dev/null || { echo "需要先安装 $cmd" >&2; exit 1; }
done
# Check that no existing service will be used or interrupted.
node --input-type=module - "$redis_port" "$user_port" "$menu_port" "$order_port" "$notification_port" "$gateway_port" "$web_port" <<'JS'
import net from 'node:net';
for (const port of process.argv.slice(2).map(Number)) {
  const probe=net.createServer();
  try {
    await new Promise((ok,fail)=>{probe.once('error',fail);probe.listen(port,'127.0.0.1',ok)});
    await new Promise(ok=>probe.close(ok));
  } catch { console.error('端口已被占用或不可用',port);process.exit(1); }
}
JS

mvn -B -ntp -DskipTests package
if [[ -n "$sample_dir" ]]; then
  mkdir "$web_dir"
  cp -R web/{index.html,package.json,package-lock.json,vite.config.js,public,src} "$web_dir/"
  cp -R scripts/demo/art "$web_dir/public/menu"
  scripts/demo/seed.sh "$run_dir"
fi
(cd "$web_dir" && npm ci && npm run build)
for name in service-key jwt-secret; do
  if [[ ! -s "$run_dir/$name" ]]; then openssl rand -hex 32 >"$run_dir/$name"; fi
done
export SERVICE_KEY="$(cat "$run_dir/service-key")" JWT_SECRET="$(cat "$run_dir/jwt-secret")"
export DEMO_ACCOUNTS=true DEMO_PAYMENT=true WX_PAY_ENABLED=false
export REDIS_PORT="$redis_port" REDIS_HOST=127.0.0.1 SERVER_ADDRESS=127.0.0.1
export USER_URL="http://127.0.0.1:$user_port" MENU_URL="http://127.0.0.1:$menu_port"
export ORDER_URL="http://127.0.0.1:$order_port" NOTIFICATION_URL="http://127.0.0.1:$notification_port"
export UNIEATS_GATEWAY="http://127.0.0.1:$gateway_port"
export IMAGE_DIR="$run_dir/images" DB_USER=sa DB_PASSWORD= REDIS_PASSWORD=
export VITE_DEMO_ACCOUNTS=true VITE_DEMO_PAYMENT=true
pids=()
stop() {
  local status=$?
  trap - EXIT INT TERM
  for pid in "${pids[@]}"; do kill "$pid" 2>/dev/null || true; done
  wait || true
  if [[ -n "$sample_dir" && ( $status == 0 || $status == 130 || $status == 143 ) ]]; then
    rm -rf -- "$sample_dir"
  fi
}
trap stop EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
redis-server --bind 127.0.0.1 --port "$REDIS_PORT" --dir "$run_dir/redis" --save "" --appendonly no >"$run_dir/logs/redis.log" 2>&1 &
pids+=("$!")
for n in {1..50}; do if redis-cli -p "$REDIS_PORT" ping 2>/dev/null | grep -q PONG; then break; fi; sleep .1; done
start() {
  local name=$1 port=$2
  local -a debug_args=()
  if [[ "${UNIEATS_DEBUG:-false}" == "true" ]]; then
    debug_args+=("-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=127.0.0.1:$((port+1000))")
  fi
  PORT="$port" DB_URL="jdbc:h2:file:$run_dir/db/$name;MODE=MySQL;DATABASE_TO_LOWER=TRUE" \
    java ${debug_args[@]+"${debug_args[@]}"} -Xms32m -Xmx220m -jar "$project_dir/$name/target/$name-1.0.0.jar" >"$run_dir/logs/$name.log" 2>&1 &
  pids+=("$!")
}
start user-service "$user_port"
start menu-service "$menu_port"
start order-service "$order_port"
start notification-service "$notification_port"
start gateway "$gateway_port"
(cd "$web_dir" && exec ./node_modules/.bin/vite --host 127.0.0.1 --port "$web_port" --strictPort) >"$run_dir/logs/web.log" 2>&1 &
pids+=("$!")
for n in {1..100}; do
  for pid in "${pids[@]}"; do kill -0 "$pid" 2>/dev/null || { echo "服务启动失败，请查看 $run_dir/logs" >&2; exit 1; }; done
  if curl -fsS "$UNIEATS_GATEWAY/health" >/dev/null 2>&1 && \
     curl -fsS "$UNIEATS_GATEWAY/api/auth/login" -H 'Content-Type: application/json' -d '{"username":"student","password":"UniEats123!"}' >/dev/null 2>&1 && \
     curl -fsS "http://127.0.0.1:$web_port" >/dev/null 2>&1 &&
     curl -s "$MENU_URL/api/menu/shops" >/dev/null && curl -s "$ORDER_URL/api/orders" >/dev/null && \
     curl -s "$NOTIFICATION_URL/api/notifications/inbox" >/dev/null; then
    if [[ -n "$sample_dir" ]]; then node scripts/demo/prepare.mjs; fi
    echo "UniEats 已启动 http://127.0.0.1:$web_port （Ctrl+C 停止）。日志位于 $run_dir/logs"
    while true; do
      for pid in "${pids[@]}"; do kill -0 "$pid" 2>/dev/null || { echo '有服务已退出，请检查服务日志' >&2; exit 1; }; done
      sleep 2
    done
  fi
  sleep 1
done
echo "启动超时，请查看 $run_dir/logs" >&2; exit 1
