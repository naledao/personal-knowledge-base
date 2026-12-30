#!/usr/bin/env bash
set -Eeuo pipefail

repo="${1:?缺少仓库名称}"
port="${2:-8080}"
if [[ ! "$repo" =~ ^[A-Za-z0-9._-]+$ ]] || [[ ! "$port" =~ ^[0-9]+$ ]] || (( 10#$port < 1 || 10#$port > 65535 )); then
  echo '仓库名称或服务端口不合法' >&2
  exit 1
fi

dir="/root/service/$repo"
jar="$dir/app.jar"
pidfile="$dir/app.pid"
logfile="$dir/app.log"

# JVM 资源限制：初始堆 64m、最大堆 256m、线程栈 256k、串行 GC，并限制代码缓存与元空间。
# EnableJVMCI 是实验参数，必须先解锁；关闭 JVMCI 后使用标准 C2 编译器。
jvm_opts=(
  -Xms64m
  -Xmx256m
  -Xss256k
  -XX:+UseSerialGC
  -XX:ReservedCodeCacheSize=64m
  -XX:MaxMetaspaceSize=128m
  -XX:+UnlockExperimentalVMOptions
  -XX:-EnableJVMCI
)
# 应用启动参数：限制 Tomcat 工作线程数量。
app_opts=(
  --server.tomcat.threads.max=10
  --server.tomcat.threads.min-spare=2
)

java_bin="$(command -v java || true)"
if [[ -z "$java_bin" ]] || ! command -v nohup >/dev/null || ! command -v curl >/dev/null; then
  echo '服务器必须安装 Java 17+、nohup 和 curl' >&2
  exit 1
fi
if [[ ! -f "$dir/.env" ]]; then
  echo "缺少服务器环境配置：$dir/.env" >&2
  exit 1
fi
if [[ ! -s "$jar.next" ]]; then
  echo '上传的 JAR 不存在或为空' >&2
  exit 1
fi

# 若存在同名 systemd 单元，优先交由 systemd 启停，避免 Restart=always 与手工 kill 冲突。
systemd_unit="${repo}.service"
use_systemd=false
if command -v systemctl >/dev/null 2>&1 && [[ -f "/etc/systemd/system/$systemd_unit" ]]; then
  use_systemd=true
fi

# 仅管理 PID 文件记录且命令行确实包含当前应用 JAR 的进程，避免误杀其他 Java 服务。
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
  if [[ "$cmdline" == *"$jar"* ]]; then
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

# 独立配置仅接受明确允许的键；不执行文件内容，也不输出配置值。
agent_enabled=false
agent_jar=''
agent_env=()
if [[ -f "$dir/skywalking.env" ]]; then
  while IFS= read -r line || [[ -n "$line" ]]; do
    line="${line%$'\r'}"
    case "$line" in
      SW_ENABLED=*) agent_enabled="${line#*=}" ;;
      SW_AGENT_JAR=*) agent_jar="${line#*=}" ;;
      SW_AGENT_NAME=*|SW_AGENT_COLLECTOR_BACKEND_SERVICES=*|SW_AGENT_INSTANCE_NAME=*|SW_AGENT_SAMPLE_N_PER_3_SECS=*) agent_env+=("$line") ;;
    esac
  done < "$dir/skywalking.env"
fi

start_app() {
  local -a opts=("${jvm_opts[@]}") env_opts=()
  if [[ "$use_systemd" == true ]]; then
    if [[ "${1:-rollback}" == new && "$agent_enabled" == true && -f "$agent_jar" ]]; then
      echo "提示：已启用 $systemd_unit 托管，未动态挂载 SkyWalking Agent；如需挂载请在 systemd 单元中配置。" >&2
    fi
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
  # 回滚始终使用原 JVM 参数，不挂载 Agent。
  if [[ "${1:-rollback}" == new && "$agent_enabled" == true && -f "$agent_jar" ]]; then
    opts+=(-javaagent:"$agent_jar" -Xss512k -XX:MaxMetaspaceSize=256m --add-exports java.base/sun.net.www=ALL-UNNAMED)
    env_opts=("${agent_env[@]}")
  fi
  # 关闭标准输入并重定向输出，确保 SSH 会话结束后 Java 进程继续运行。
  cd "$dir"
  nohup env "${env_opts[@]}" "$java_bin" "${opts[@]}" -jar "$jar" "--server.port=$port" "${app_opts[@]}" </dev/null >>"$logfile" 2>&1 &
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
    sleep 2
  done
  return 1
}

# 替换之前先备份，并停止旧版本，避免覆盖正在运行的 JAR。
if [[ -f "$jar" ]]; then
  cp -f "$jar" "$jar.previous"
fi
old_pid="$(managed_pid)"
stop_app "$old_pid"
rm -f "$pidfile"
mv -f "$jar.next" "$jar"
start_app new
new_pid="$(cat "$pidfile")"

if check_health "$new_pid"; then
  echo "部署成功：$repo，PID：$new_pid，目录：$dir"
  exit 0
fi

echo '新版本健康检查失败，尝试回滚' >&2
stop_app "$(managed_pid)"
rm -f "$pidfile"
if [[ -f "$jar.previous" ]]; then
  cp -f "$jar.previous" "$jar"
  start_app rollback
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
