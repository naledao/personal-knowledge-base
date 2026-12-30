#!/usr/bin/env bash
set -Eeuo pipefail

repo_full="${1:?缺少仓库全名（owner/repo）}"
repo="${2:?缺少仓库名称}"
port="${3:-8080}"
git_sha="${4:?缺少目标提交 SHA}"
base_path="${5:-/pkb/}"
proxy="${6:-http://127.0.0.1:7897}"

if [[ ! "$repo_full" =~ ^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$ ]] \
  || [[ ! "$repo" =~ ^[A-Za-z0-9._-]+$ ]] \
  || [[ ! "$port" =~ ^[0-9]+$ ]] || (( 10#$port < 1 || 10#$port > 65535 )) \
  || [[ ! "$git_sha" =~ ^[0-9a-fA-F]{7,40}$ ]]; then
  echo '部署参数不合法' >&2
  exit 1
fi

export PATH="/usr/local/bin:/usr/bin:/bin:${PATH:-}"
for cmd in git mvn node npm java jar curl nohup flock; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "目标机缺少命令: $cmd" >&2
    exit 1
  fi
done

dir="/root/service/$repo"
src="$dir/src"
lockfile="$dir/.deploy.lock"
repo_url="https://github.com/${repo_full}.git"

if [[ ! -f "$dir/.env" ]]; then
  echo "缺少服务器环境配置：$dir/.env" >&2
  exit 1
fi

mkdir -p "$dir"
exec 9>"$lockfile"
echo "等待部署锁：$lockfile"
flock 9

# git、npm、mvn 统一走本机代理（默认为 http://127.0.0.1:7897）。
net_env=(env -u HTTP_PROXY -u HTTPS_PROXY -u ALL_PROXY -u http_proxy -u https_proxy -u all_proxy)
mvn_proxy_args=()
if [[ -n "$proxy" ]]; then
  net_env=(env "HTTP_PROXY=$proxy" "HTTPS_PROXY=$proxy" "ALL_PROXY=$proxy" "http_proxy=$proxy" "https_proxy=$proxy" "all_proxy=$proxy" "NO_PROXY=localhost,127.0.0.1,::1" "no_proxy=localhost,127.0.0.1,::1")
  hostport="${proxy#*://}"
  hostport="${hostport%%/*}"
  proxy_host="${hostport%%:*}"
  proxy_port="${hostport##*:}"
  if [[ -n "$proxy_host" && "$proxy_port" =~ ^[0-9]+$ ]]; then
    mvn_proxy_args=(
      "-Dhttp.proxyHost=$proxy_host" "-Dhttp.proxyPort=$proxy_port"
      "-Dhttps.proxyHost=$proxy_host" "-Dhttps.proxyPort=$proxy_port"
      "-Dhttp.nonProxyHosts=localhost|127.0.0.1"
    )
  fi
fi

echo "=== 1. 拉取源码 $repo_full @ $git_sha ==="
if [[ ! -d "$src/.git" ]]; then
  rm -rf "$src"
  "${net_env[@]}" git clone --no-checkout --filter=blob:none "$repo_url" "$src"
fi
cd "$src"
"${net_env[@]}" git fetch --depth=1 origin "$git_sha"
git checkout --force --detach "$git_sha"
echo "当前构建提交：$(git rev-parse --short HEAD) $(git log -1 --format=%s)"

echo "=== 2. 本机构建前端 (VITE_BASE_PATH=$base_path) ==="
cd "$src/frontend"
lock_hash="$(sha256sum package-lock.json | awk '{print $1}')"
lock_stamp="node_modules/.pkb-lock-sha256"
if [[ -f "$lock_stamp" && "$(cat "$lock_stamp")" == "$lock_hash" ]]; then
  echo "package-lock.json 未变化，跳过 npm ci"
else
  "${net_env[@]}" npm ci --no-audit --no-fund --prefer-offline
  printf '%s\n' "$lock_hash" > "$lock_stamp"
fi
"${net_env[@]}" env "VITE_BASE_PATH=$base_path" npm run build

echo "=== 3. 本机构建后端并将前端资源打入 JAR ==="
cd "$src"
"${net_env[@]}" mvn -B -ntp "${mvn_proxy_args[@]}" -f backend/pom.xml -Dexec.skip=true -DskipTests package

jar_file="$(find backend/target -maxdepth 1 -type f -name 'backend-*.jar' ! -name '*.original' | head -n 1)"
if [[ -z "$jar_file" || ! -s "$jar_file" ]]; then
  echo '未找到有效的后端 JAR 产物' >&2
  exit 1
fi
jar tf "$jar_file" | grep -qx 'BOOT-INF/classes/static/index.html'
cp -f -- "$jar_file" "$dir/app.jar.next"
echo "本地打包完成：$(ls -lh "$dir/app.jar.next" | awk '{print $5}')，SHA-256：$(sha256sum "$dir/app.jar.next" | awk '{print $1}')"

echo "=== 4. 替换并重启服务 ==="
bash "$src/.github/scripts/deploy-remote.sh" "$repo" "$port"
