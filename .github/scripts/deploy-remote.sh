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
oap_mal_dir=''
oap_container=''
if [[ -f "$dir/skywalking.env" ]]; then
  while IFS= read -r line || [[ -n "$line" ]]; do
    line="${line%$'\r'}"
    case "$line" in
      ''|\#*) continue ;;
      SW_ENABLED=*) agent_enabled="${line#*=}" ;;
      SW_AGENT_JAR=*) agent_jar="${line#*=}" ;;
      SW_AGENT_NAME=*|SW_AGENT_COLLECTOR_BACKEND_SERVICES=*|SW_AGENT_INSTANCE_NAME=*|SW_AGENT_SAMPLE_N_PER_3_SECS=*)
        val="${line#*=}"
        if [[ "$val" =~ ^[A-Za-z0-9._:,@=-]+$ ]]; then
          agent_env+=("$line")
        else
          echo "警告：忽略包含非法字符的 SkyWalking 配置项：${line%%=*}" >&2
        fi
        ;;
      SW_OAP_MAL_DIR=*) oap_mal_dir="${line#*=}" ;;
      SW_OAP_CONTAINER=*) oap_container="${line#*=}" ;;
    esac
  done < "$dir/skywalking.env"
fi

mal_src=""
if [[ -n "${BASH_SOURCE[0]:-}" ]]; then
  script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
  if [[ -f "$script_dir/../../ops/skywalking/meter-analyzer-config/pkb.yaml" ]]; then
    mal_src="$script_dir/../../ops/skywalking/meter-analyzer-config/pkb.yaml"
  fi
fi
if [[ -z "$mal_src" && -f "$dir/src/ops/skywalking/meter-analyzer-config/pkb.yaml" ]]; then
  mal_src="$dir/src/ops/skywalking/meter-analyzer-config/pkb.yaml"
fi

sync_oap_mal() {
  [[ -n "$oap_mal_dir" ]] || return 0
  if [[ ! "$oap_mal_dir" =~ ^/[A-Za-z0-9._/-]+$ ]]; then
    echo "警告：SW_OAP_MAL_DIR 路径不合法，跳过同步：$oap_mal_dir" >&2
    return 0
  fi
  if [[ ! -d "$oap_mal_dir" ]]; then
    echo "警告：SW_OAP_MAL_DIR 目录不存在，跳过同步：$oap_mal_dir" >&2
    return 0
  fi
  if [[ ! -f "$mal_src" ]]; then
    echo "警告：未找到 MAL 配置文件，跳过同步：$mal_src" >&2
    return 0
  fi
  local dst="$oap_mal_dir/pkb.yaml"
  if [[ -f "$dst" ]] && cmp -s "$mal_src" "$dst"; then
    return 0
  fi
  local tmp="$oap_mal_dir/.pkb.yaml.tmp.$$"
  if [[ -f "$dst" ]]; then
    # 原地覆写以保留 inode，兼容 Docker 单文件 bind mount。
    cat -- "$mal_src" > "$dst"
    chmod 0644 "$dst"
  else
    cp -f -- "$mal_src" "$tmp"
    chmod 0644 "$tmp"
    mv -f -- "$tmp" "$dst"
  fi
  echo "已同步 SkyWalking MAL 配置：$dst"
  if [[ -n "$oap_container" ]]; then
    if [[ ! "$oap_container" =~ ^[A-Za-z0-9._-]+$ ]]; then
      echo "警告：SW_OAP_CONTAINER 名称不合法，跳过重启：$oap_container" >&2
      return 0
    fi
    if command -v docker >/dev/null 2>&1 && docker inspect -f '{{.State.Running}}' "$oap_container" 2>/dev/null | grep -qx true; then
      echo "检测到 pkb.yaml 变更，重启 OAP 容器：$oap_container"
      docker restart "$oap_container" >/dev/null
    else
      echo "提示：未检测到运行中的容器 $oap_container，请在变更后手动重启 OAP。" >&2
    fi
  fi
}

systemd_dropin_dir="/etc/systemd/system/${systemd_unit}.d"
systemd_dropin="$systemd_dropin_dir/10-skywalking.conf"

valid_agent_jar() {
  [[ "$agent_enabled" == true && -n "$agent_jar" && "$agent_jar" =~ ^/[A-Za-z0-9._/-]+$ && -f "$agent_jar" ]]
}

remove_systemd_dropin() {
  if [[ -f "$systemd_dropin" ]]; then
    rm -f -- "$systemd_dropin"
    rmdir "$systemd_dropin_dir" 2>/dev/null || true
    systemctl daemon-reload
  fi
}

write_systemd_dropin() {
  local -a opts=("$@")
  local tmp content="" kv
  mkdir -p "$systemd_dropin_dir"
  content+="# 由 deploy-remote.sh 自动维护；回滚或关闭 SW_ENABLED 时会移除。"$'\n'
  content+="[Service]"$'\n'
  for kv in "${agent_env[@]}"; do
    content+="Environment=\"${kv}\""$'\n'
  done
  content+="ExecStart="$'\n'
  content+="ExecStart=${java_bin}"
  local arg
  for arg in "${opts[@]}" -jar "$jar" "--server.port=$port" "${app_opts[@]}"; do
    content+=" ${arg}"
  done
  content+=$'\n'
  if [[ -f "$systemd_dropin" ]] && printf '%s' "$content" | cmp -s - "$systemd_dropin"; then
    return 0
  fi
  tmp="${systemd_dropin}.tmp.$$"
  printf '%s' "$content" > "$tmp"
  chmod 0644 "$tmp"
  mv -f -- "$tmp" "$systemd_dropin"
  systemctl daemon-reload
}

start_app() {
  local -a opts=("${jvm_opts[@]}") env_opts=()
  local mount_agent=false
  # 回滚始终使用原 JVM 参数，不挂载 Agent。
  if [[ "${1:-rollback}" == new && "$agent_enabled" == true ]]; then
    if valid_agent_jar; then
      mount_agent=true
      opts+=(-javaagent:"$agent_jar" -Xss512k -XX:MaxMetaspaceSize=256m --add-exports java.base/sun.net.www=ALL-UNNAMED)
      env_opts=("${agent_env[@]}")
    else
      echo "警告：SW_ENABLED=true 但未找到合法的 Agent JAR：${agent_jar:-<空>}，本次不挂载 Agent。" >&2
    fi
  fi
  if [[ "$use_systemd" == true ]]; then
    if [[ "$mount_agent" == true ]]; then
      write_systemd_dropin "${opts[@]}"
    else
      remove_systemd_dropin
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
  sync_oap_mal || echo "警告：同步 SkyWalking MAL 配置时出现异常，应用已正常运行。" >&2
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
