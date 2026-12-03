#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
python3 - "$ROOT" "${1:-}" <<'PY'
import os, signal, subprocess, sys, time
from pathlib import Path
root = Path(sys.argv[1]); check = sys.argv[2] == '--check'
if sys.argv[2] not in ('', '--check'):
    print('用法：./stop.sh [--check]'); sys.exit(2)
found = False
for env in ('dev', 'prod'):
    runtime = root / '.workbuddy' / 'runtime' / env
    for service in ('frontend', 'backend'):
        pidfile = runtime / (service + '.pid')
        if not pidfile.exists(): continue
        try:
            pid = int(pidfile.read_text().strip())
            if pid <= 1: raise ValueError('无效的进程编号')
            result = subprocess.run(['ps', '-p', str(pid), '-o', 'command='], capture_output=True, text=True)
            command = result.stdout.strip()
            if result.returncode or not command:
                if not check: pidfile.unlink(missing_ok=True)
                continue
            if service == 'backend':
                matches = str(root / 'yx-erp/yxerp-admin/target/yxerp-admin.jar') in command and ('application-noon-' + env + '.yml') in command
            elif env == 'prod':
                matches = str(root / 'scripts/noon-prod-http.mjs') in command
            else:
                matches = 'node_modules/vite/bin/vite.js' in command and '--port 8081' in command
            if not matches:
                print(f'{env} {service} 进程不匹配，未停止，请检查 {pidfile}'); continue
            found = True
            if check:
                print(f'{env} {service} 正在运行')
                continue
            os.kill(pid, signal.SIGTERM)
            for _ in range(80):
                state = subprocess.run(['ps', '-p', str(pid), '-o', 'stat='], capture_output=True, text=True).stdout.strip()
                if not state or state.startswith('Z'): break
                time.sleep(0.25)
            else:
                print(f'{env} {service} 尚未停止，请稍后检查'); continue
            pidfile.unlink(missing_ok=True)
            print(f'{env} {service} 已停止')
        except (ValueError, OSError) as e:
            print(f'{env} {service} 无法检查或停止：{e}')
if not found: print('没有发现由本项目脚本记录的运行服务。')
PY
