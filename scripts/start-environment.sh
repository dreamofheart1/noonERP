#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MODE="${1:?environment required}"
export PATH="$HOME/.local/bin:$PATH"
RUNTIME="$ROOT/.workbuddy/runtime/$MODE"
mkdir -p "$RUNTIME/logs"
case "$MODE" in
  dev) CONFIG="$ROOT/config/secrets/application-noon-dev.yml" ;;
  prod) CONFIG="$ROOT/config/secrets/application-noon-prod.yml" ;;
  *) echo '无效的环境'; exit 1 ;;
esac
if [ ! -f "$CONFIG" ]; then echo "缺少配置：$CONFIG"; exit 1; fi
for cmd in java node npm python3 curl; do command -v "$cmd" >/dev/null || { echo "缺少命令：$cmd"; exit 1; }; done
UI="$ROOT/yx-erp/yxerp-ui"
JAR="$ROOT/yx-erp/yxerp-admin/target/yxerp-admin.jar"
[ -f "$JAR" ] || { echo '缺少后端构建文件，请先用 Maven 构建项目。'; exit 1; }
[ -d "$UI/node_modules" ] || { echo '缺少前端依赖，请先在前端目录安装依赖。'; exit 1; }
if ! python3 - <<'PYPORT'
import socket, sys
for port in (8080, 8081):
    sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        sock.bind(('0.0.0.0', port))
    except OSError:
        print(f'端口 {port} 已被占用或无法绑定；请先检查现有服务。', file=sys.stderr)
        sys.exit(1)
    finally:
        sock.close()
PYPORT
then
  exit 1
fi
if [ "$MODE" = prod ]; then
  (cd "$UI" && VITE_APP_BASE_API=/prod-api VITE_APP_TITLE='Noon ERP' npm run build:prod)
fi

start_detached() {
  local logfile="$1"; shift
  python3 - "$logfile" "$@" <<'PY'
import subprocess, sys
with open(sys.argv[1], 'ab', buffering=0) as log:
    p = subprocess.Popen(sys.argv[2:], stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
print(p.pid)
PY
}
export LOG_PATH="$RUNTIME/logs"
cd "$ROOT"
BACK_PID=$(start_detached "$RUNTIME/backend.log" java -jar "$JAR" "--spring.config.additional-location=file:$CONFIG")
echo "$BACK_PID" > "$RUNTIME/backend.pid"
ready=0
for _ in $(seq 1 60); do
  if curl -fsS --max-time 2 http://127.0.0.1:8080/captchaImage >/dev/null; then ready=1; break; fi
  if ! kill -0 "$BACK_PID" 2>/dev/null; then break; fi
  sleep 1
done
if [ "$ready" != 1 ]; then echo "后端启动失败，请查看 $RUNTIME/backend.log"; exit 1; fi
cd "$UI"
if [ "$MODE" = dev ]; then
  export VITE_APP_BASE_API=/dev-api VITE_APP_TITLE='Noon ERP'
  FRONT_PID=$(start_detached "$RUNTIME/frontend.log" node node_modules/vite/bin/vite.js --config vite.config.js --mode development --host 0.0.0.0 --port 8081 --strictPort)
else
  FRONT_PID=$(start_detached "$RUNTIME/frontend.log" node "$ROOT/scripts/noon-prod-http.mjs" "$UI/dist")
fi
echo "$FRONT_PID" > "$RUNTIME/frontend.pid"
for _ in $(seq 1 20); do
  if curl -fsS --max-time 2 http://127.0.0.1:8081/ >/dev/null; then
    echo "$MODE 环境已启动：http://localhost:8081/"; exit 0
  fi
  if ! kill -0 "$FRONT_PID" 2>/dev/null; then break; fi
  sleep 1
done
echo "前端启动失败，请查看 $RUNTIME/frontend.log"
exit 1
