#!/usr/bin/env bash
set -Eeuo pipefail

repo="${1:?缺少仓库名称}"
port="${2:-8080}"
if [[ ! "$repo" =~ ^[A-Za-z0-9._-]+$ ]] || [[ ! "$port" =~ ^[0-9]+$ ]] || (( 10#$port < 1 || 10#$port > 65535 )); then
  echo '仓库名称或服务端口不合法' >&2
  exit 1
fi

dir="/root/service/$repo"
bin="$dir/app-native"
pidfile="$dir/app.pid"
logfile="$dir/app.log"

# 原生二进制运行参数：限制堆上限与 Tomcat 工作线程数。
native_opts=(
  -Xmx192m
)
app_opts=(
  --server.tomcat.threads.max=10
  --server.tomcat.threads.min-spare=2
)

if ! command -v nohup >/dev/null || ! command -v curl >/dev/null; then
  echo '服务器必须安装 nohup 和 curl' >&2
  exit 1
fi
if [[ ! -f "$dir/.env" ]]; then
  echo "缺少服务器环境配置：$dir/.env" >&2
  exit 1
fi
if [[ ! -s "$bin.next" ]]; then
  echo '待部署的原生二进制不存在或为空' >&2
  exit 1
fi

# 若存在同名 systemd 单元，优先交由 systemd 启停，避免 Restart=always 与手工 kill 冲突。
systemd_unit="${repo}.service"
use_systemd=false
if command -v systemctl >/dev/null 2>&1 && [[ -f "/etc/systemd/system/$systemd_unit" ]]; then
  use_systemd=true
fi

# 仅管理 PID 文件记录且命令行确实包含当前应用二进制的进程，避免误杀其他服务。
managed_pid() {
  local pid cmdline
  if [[ "$use_systemd" == true ]]; then
    pid="$(systemctl show -p MainPID --value "$systemd_unit" 2>/dev/null || true)"
    if [[ "$pid" =~ ^[1-9][0-9]*$ ]] && kill -0 "$pid" 2>/dev/null; then
      printf '%s\n' "$pid"
    fi
    return 0
  fi
  [[ -f "$pidfile" ]] || return 0
  pid="$(cat "$pidfile")"
  [[ "$pid" =~ ^[0-9]+$ ]] || return 0
  kill -0 "$pid" 2>/dev/null || return 0
  [[ -r "/proc/$pid/cmdline" ]] || return 0
  cmdline="$(tr '\0' ' ' < "/proc/$pid/cmdline")"
  if [[ "$cmdline" == *"$bin"* ]]; then
    printf '%s\n' "$pid"
  fi
}

stop_app() {
  local pid="$1" i
  if [[ "$use_systemd" == true ]]; then
    systemctl stop "$systemd_unit" || true
    return 0
  fi
  [[ -n "$pid" ]] || return 0
  kill "$pid" 2>/dev/null || true
  for ((i=0; i<15; i++)); do
    kill -0 "$pid" 2>/dev/null || return 0
    sleep 1
  done
  kill -9 "$pid" 2>/dev/null || true
}

start_app() {
  if [[ "$use_systemd" == true ]]; then
    systemctl start "$systemd_unit"
    local pid='' i
    for ((i=0; i<10; i++)); do
      pid="$(systemctl show -p MainPID --value "$systemd_unit" 2>/dev/null || true)"
      [[ "$pid" =~ ^[1-9][0-9]*$ ]] && break
      sleep 0.5
    done
    printf '%s\n' "${pid:-0}" > "$pidfile"
    return 0
  fi
  cd "$dir"
  nohup "$bin" "${native_opts[@]}" "--server.port=$port" "${app_opts[@]}" </dev/null >>"$logfile" 2>&1 &
  printf '%s\n' "$!" > "$pidfile"
}

check_health() {
  local pid="$1" i
  [[ "$pid" =~ ^[1-9][0-9]*$ ]] || return 1
  for ((i=0; i<30; i++)); do
    if kill -0 "$pid" 2>/dev/null && curl -fsS -o /dev/null --max-time 3 "http://127.0.0.1:$port/"; then
      sleep 1
      if kill -0 "$pid" 2>/dev/null; then
        return 0
      fi
    fi
    sleep 1
  done
  return 1
}

# 替换之前先备份，并停止旧版本，避免覆盖正在运行的可执行文件（ETXTBSY）。
if [[ -f "$bin" ]]; then
  cp -f "$bin" "$bin.previous"
fi
old_pid="$(managed_pid)"
stop_app "$old_pid"
rm -f "$pidfile"
mv -f "$bin.next" "$bin"
chmod 755 "$bin"
if [[ -d "$dir/native-libs.next" ]]; then
  shopt -s nullglob
  for lib in "$dir/native-libs.next/"*.so; do
    cp -f -- "$lib" "$dir/"
  done
  shopt -u nullglob
  rm -rf "$dir/native-libs.next"
fi
start_app
new_pid="$(cat "$pidfile")"

if check_health "$new_pid"; then
  echo "部署成功：$repo（原生二进制），PID：$new_pid，目录：$dir"
  exit 0
fi

echo '新版本健康检查失败，尝试回滚' >&2
stop_app "$(managed_pid)"
rm -f "$pidfile"
if [[ -f "$bin.previous" ]]; then
  cp -f "$bin.previous" "$bin"
  chmod 755 "$bin"
  start_app
  rollback_pid="$(cat "$pidfile")"
  if check_health "$rollback_pid"; then
    echo '上一版本已恢复运行' >&2
  else
    echo "回滚版本启动失败，请检查 $logfile" >&2
  fi
else
  echo '没有可用的上一版本' >&2
fi
exit 1
