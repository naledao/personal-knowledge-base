# GitHub Actions 自动部署说明

## 触发与构建

推送或合并到 `main`（变更命中 `backend/**`、`frontend/**`、`ops/skywalking/**`、`.github/scripts/**` 或 `.github/workflows/deploy.yml`）后自动部署，也支持在 Actions 页面手动触发。

1. GitHub Runner 仅检出 `.github/scripts/build-and-deploy-local.sh`，通过 SSH 下发并在目标机本地执行。
2. 目标机经代理（默认 `http://127.0.0.1:7897`）拉取目标提交至 `/root/service/<repo>/src`。
3. 构建 Vue 前端（默认 `VITE_BASE_PATH=/pkb/`），再通过 Maven 将 `frontend/dist` 打入 Spring Boot JAR。
4. 调用 `.github/scripts/deploy-remote.sh` 替换 `/root/service/<repo>/app.jar` 并重启服务；健康检查失败时自动回滚至 `app.jar.previous`（回滚始终不挂载 SkyWalking Agent）。

## systemd 与 SkyWalking 集成

- 若目标机存在同名单元 `/etc/systemd/system/<repo>.service`，部署脚本优先通过 `systemctl` 启停。
- 读取 `/root/service/<repo>/skywalking.env`（仅接受白名单 `KEY=VALUE`，不执行 shell 内容；模板见 `ops/skywalking/skywalking.env.example`）：
  - `SW_ENABLED=true` 且 `SW_AGENT_JAR` 存在时：自动写入 `/etc/systemd/system/<repo>.service.d/10-skywalking.conf`（挂载 `-javaagent`、调整 `-Xss512k` / `-XX:MaxMetaspaceSize=256m` 并注入 `SW_AGENT_*` 环境变量），执行 `systemctl daemon-reload` 后启动。
  - 关闭 `SW_ENABLED`、Agent JAR 缺失或发生回滚时：自动移除 `10-skywalking.conf` 并 `daemon-reload`，确保以无 Agent 参数启动。
  - 健康检查通过后，若配置了 `SW_OAP_MAL_DIR` 且 `ops/skywalking/meter-analyzer-config/pkb.yaml` 内容有变化，会原地覆写目标文件（保留 inode，兼容 Docker 单文件 bind mount）；若同时配置了 `SW_OAP_CONTAINER` 且对应容器正在运行，则自动重启 OAP 容器加载新规则。

## GitHub Actions Secrets 与 Variables

在仓库 Settings → Secrets and variables → Actions 配置：

| 名称 | 类型 | 说明 |
| --- | --- | --- |
| `DEPLOY_HOST` | Secret | 服务器地址，例如 `frp.kangnasi.xyz` |
| `DEPLOY_USER` | Secret | 当前方案要求 `root` |
| `DEPLOY_PORT` | Secret | SSH 端口；不设置默认 `22` |
| `DEPLOY_SSH_KEY` | Secret | SSH 私钥全文，禁止提交到仓库 |
| `DEPLOY_KNOWN_HOSTS` | Secret | 核验指纹后的服务器 SSH 主机公钥条目 |
| `DEPLOY_APP_PORT` | Variable（可选） | 应用端口，默认 `8080`（本机部署为 `9881`） |
| `DEPLOY_BASE_PATH` | Variable（可选） | 前端 `VITE_BASE_PATH`，默认 `/pkb/` |
| `DEPLOY_GIT_PROXY` | Variable（可选） | 目标机构建代理，默认 `http://127.0.0.1:7897` |

## 服务器目录

- 环境配置：`/root/service/<repo>/.env`（权限建议 `600`，不会被 CI 覆盖）
- SkyWalking 配置：`/root/service/<repo>/skywalking.env`（权限建议 `600`）
- 部署产物：`/root/service/<repo>/app.jar`（上一版本 `app.jar.previous`）
- 运行日志：`/root/service/<repo>/app.log`
