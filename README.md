# Personal Knowledge Base · 个人通用知识库

一个面向个人学习、工作和日常生活的通用知识库系统，支持 Web、Android 客户端以及 MCP 接入，提供知识收集、分类整理、检索、复习与备份能力，帮助用户构建可持续积累的个人知识体系。

![Java](docs/assets/badges/java.svg)
![Spring Boot](docs/assets/badges/spring-boot.svg)
![Vue](docs/assets/badges/vue.svg)
![TypeScript](docs/assets/badges/typescript.svg)
![Android](docs/assets/badges/android.svg)
![MCP](docs/assets/badges/mcp.svg)

> [!NOTE]
> **Developed entirely with Web2Term**
>
> 本项目全程使用 [Web2Term](https://github.com/naledao/Web2Term) 进行 AI 协作开发，从需求分析、架构设计、代码实现到测试调试与版本管理，均通过自然语言交互与终端操作完成。
>
> [GitHub 开源仓库](https://github.com/naledao/Web2Term) · [官方网站](https://web2term.kangnasi.xyz/)

## 核心功能

| 功能 | 说明 |
| --- | --- |
| 知识管理 | 通过分类、主题、知识条目和标签组织知识 |
| 领域图标 | 支持在网页端分类详情页点击头部图标上传、替换或恢复默认（PNG/JPEG/WebP 自动缩放为 128×128 PNG 存入数据库，不支持 SVG），安卓端仅只读展示；未配置时按规则自动匹配并中性兜底 |
| 知识检索 | 支持关键词与精确 ID 搜索及多维筛选，基于纯文本检索列与 MySQL ngram 全文索引隔离 HTML 噪声并加速召回，支持热门搜索关键词管理 |
| 学习复习 | 支持基于相对平方反比权重的出题范围随机抽选与网页端随手回顾（初始权重一致、抽中递增、权重越小概率越大），支持查看分布与一键重置 |
| 内容展示 | 题干、摘要、正文均支持独立 iframe 沙箱渲染 HTML/CSS/JavaScript、交互演示与动态高度调整，兼容历史纯文本及 Markdown 正文，Web 端外部链接在新标签页打开 |
| MCP 接入 | 为 AI 助手提供知识分类、主题、条目、标签、搜索及备份相关工具 |
| 数据备份 | 集成坚果云授权、文件管理和数据库备份功能 |
| Android 客户端 | 提供移动端访问、AI 交互（支持切换至 T3 Code）、手写笔批注、独立 Activity 浏览外部网页及应用更新相关功能 |
| 访问控制 | 通过 API Key 保护受限接口 |
| 自动部署 | 基于 GitHub Actions 完成构建、发布及服务器部署 |

## 系统架构

```mermaid
flowchart TD
    Web[Web 客户端] --> API[Spring Boot REST API]
    Android[Android 客户端] --> API
    AI[支持 MCP 的 AI 助手] --> MCP[MCP Server]
    API --> App[应用层 Application]
    MCP --> App
    App --> Domain[领域层 Domain]
    App --> Infra[基础设施层 Infrastructure]
    Infra --> MySQL[(MySQL)]
    Infra --> Cloud[坚果云]
```

后端采用领域驱动设计（DDD），按业务模块组织代码，并通过应用层、领域层、基础设施层及接口适配层划分职责。

## 技术栈

| 模块 | 技术 |
| --- | --- |
| 后端 | Java 17、Spring Boot 4.0.9、Spring Security、Spring AI 2.0.2、jsoup |
| 数据访问 | MyBatis 4.0.1、PageHelper、HikariCP |
| 数据库 | MySQL、Flyway |
| 前端 | Vue 3、TypeScript、Vite、Pinia、Vue Router、Axios |
| UI 与内容渲染 | Nuxt UI、Tailwind CSS、Markdown-it、Highlight.js |
| Android | Java、Android WebView、AndroidX WebKit、Gradle |
| 构建与部署 | Maven、npm、GitHub Actions、SSH、rsync |

## 项目结构

```text
personal-knowledge-base/
├── backend/                 # Spring Boot 后端
│   ├── src/main/java/        # 业务源码及 DDD 分层实现
│   ├── src/main/resources/   # 应用配置、数据库迁移及 AI 提示词
│   ├── src/test/             # 后端测试
│   └── pom.xml              # Maven 构建配置
├── frontend/                # Vue Web 前端
│   ├── src/api/              # API 请求封装
│   ├── src/views/            # 业务页面
│   ├── src/router/           # 路由管理
│   └── src/composables/      # 可复用组合式逻辑
├── Android/                 # Android 客户端
├── docs/                    # 功能设计与重构方案
├── .github/                 # CI/CD 工作流及部署脚本
└── README.md
```

## 快速开始

### 1. 环境准备

- JDK 17
- Node.js 22（与 CI 构建环境一致）及 npm
- MySQL 数据库
- Maven（也可使用项目自带的 Maven Wrapper）
- Android SDK 34（仅构建 Android 客户端时需要）

### 2. 配置环境变量

在仓库根目录创建 `.env` 文件。以下为本地开发配置示例，请根据实际环境修改：

```dotenv
MYSQL_URL=jdbc:mysql://127.0.0.1:3306/knowledge_interview
MYSQL_USERNAME=root
MYSQL_PASSWORD=your_database_password
MCP_API_KEY=your_random_api_key
```

提前创建与 `MYSQL_URL` 对应的数据库。后端通过 Flyway 管理数据库表结构和版本迁移。

| 配置项 | 用途 |
| --- | --- |
| `MYSQL_URL` | MySQL JDBC 连接地址 |
| `MYSQL_USERNAME` | 数据库用户名 |
| `MYSQL_PASSWORD` | 数据库密码 |
| `MCP_API_KEY` | 接口认证密钥 |
| `MCP_SERVER_PROTOCOL` | MCP 服务协议，配置文件默认值为 `STATELESS` |
| `JIANGUOYUN_ENCRYPTION_KEY` | 坚果云授权信息相关加密配置（可选，配合数据库 `encryption_key` 列使用） |
| `GITHUB_RELEASE_TOKEN` | GitHub Release 访问相关配置 |

完整配置项及默认值请参阅 [application.yaml](backend/src/main/resources/application.yaml)。按需配置坚果云和应用更新相关参数。

**坚果云密码加密与 SQL 导入说明**：
- `jianguoyun_auth_config.encryption_key` 保存加密当前 `app_password` 所用的原始密钥，会随数据库备份 SQL 一并导出；导入新环境后即使未配置或配置了不同的 `JIANGUOYUN_ENCRYPTION_KEY` 也可直接解密使用。
- 读取优先级：明文直接使用；密文优先使用记录中的 `encryption_key`，该列为空时回退环境变量 `JIANGUOYUN_ENCRYPTION_KEY`。写入优先级：环境变量密钥优先于记录已有密钥；两者均为空时存明文且密钥列留空。
- 存量密文升级：在原环境携带原 `JIANGUOYUN_ENCRYPTION_KEY` 启动后端时会自动幂等补写 `encryption_key` 列（可通过 `jianguoyun.webdav.encryption-key-backfill-enabled=false` 关闭），之后再导出新备份即可导入即用。升级前导出且不含 `encryption_key` 的旧密文备份在无原密钥时无法恢复。
- **安全风险**：密钥与密文同库存放使静态加密防护基本等同明文，且备份 SQL 可能上传至同一个坚果云；请仅在你能严格控制数据库与备份访问权限的场景下使用，勿与其他系统共用密钥。一旦泄露，请立即在坚果云撤销对应第三方应用密码。

> 不要将真实密码、API Key、访问令牌或 `.env` 文件提交到 Git 仓库。

### 3. 启动 Web 前端

```bash
cd frontend
npm ci
npm run dev
```

默认开发访问地址：`http://localhost:5173`（以 Vite 实际输出为准）。

Vite 会将 `/api` 请求代理至 `http://127.0.0.1:8080`，可通过 `VITE_BACKEND_TARGET` 修改后端地址。

### 4. 启动后端

在另一个终端中，从仓库根目录执行：

Windows PowerShell：

```powershell
cd backend
.\mvnw.cmd -Dexec.skip=true spring-boot:run
```

Linux / macOS：

```bash
cd backend
./mvnw -Dexec.skip=true spring-boot:run
```

后端默认访问地址为 `http://localhost:8080`。打开 Web 前端后，按照页面提示输入配置好的 API Key。

## MCP 接入

### 对话设置

接入后对 AI 说「我要设置知识库」。AI 会列出默认画像、名称、出题范围、大纲、技术栈和讲解风格，可逐项填写或沿用已有值。只有在你确认、服务端成功保存后，首次设置才完成，知识库 MCP 的业务工具才开放。已有用户升级后也需要确认一次，现有画像不会被清除。

默认辅助 Skill 是 [Anthropic 社区 ELI5](https://github.com/anthropics/claude-plugins-community/blob/0e5d6c4c598f7e2d8d8086874e07964b1c49fde8/eli5/skills/eli5/SKILL.md)。所有接入的 Agent 都能通过 MCP 读取，不需要在客户端安装 `/eli5`。在「我要设置」中，主回答模式可选标准、简明、深入或自定义，也能保存自己的主回答提示词；辅助 Skill 可另选 ELI5、结构化讲解或关闭。默认在聊天正文答完整，HTML 或图解只补充，不替代正文。新增其他 Skill 时，维护后端 `answer-skills/catalog.json` 和相应的受审阅资源即可。

以后可以随时说「我要设置知识库」，也可以直接说「把默认画像的讲解风格改成先举例再讲原理」。再次设置时旧配置继续生效，确认保存后才切换；取消草稿不会关闭 MCP。使用 MCP 的 API Key 和现有 Web/Android 配置方式不变。

「知识库整理偏好」也能在对话里独立设置，例如默认的分类、专题、条目类型或标签。默认整理原题、最终解析和独立追问，入库前先查重、写后读回核对，正文多行代码使用浅色 IDE 风格卡片。清空自定义会恢复这些默认值；本次明确指定的要求优先，但不能放宽知识库的写入和格式校验。

「出题表述偏好」（`quizPhrasingPreference`）与「出题后动作」（`postQuizAction`）均为学习画像独立设置，分别用于控制 AI 通过 `prepare_quiz_question` 或 `quiz_question` 出题时的表述风格以及出题完成后的后续动作。两者留空时均无额外约束或动作，支持通过对话「我要设置」或在 Web 端「学习画像」页面（`/study-profiles`）选择对应画像后直接查看和编辑，且始终遵守绝不输出答案的红线。

项目基于 Spring AI 提供 MCP Server，允许兼容 MCP 的 AI 客户端调用知识库相关工具。

主要工具覆盖以下业务：

- 知识分类与主题管理
- 知识条目管理
- 标签管理与知识搜索
- 坚果云数据库备份

接入时需确保后端服务可访问，并根据实际 MCP 服务协议、接口地址和认证配置设置客户端。

服务端内置三类通用学习与整理引导入口（均同时提供只读 Tool 与 MCP Prompt）：

- **出题引导**：`prepare_quiz_question` 工具 / `quiz_question` 提示词（基于 [出题与自测规范](backend/src/main/resources/prompts/quiz-rules.md)，支持指定方向或由服务端按相对平方反比权重随机抽选（初始权重相同，每抽中一次权重加 1，权重越小抽中概率越大；指定方向命中当前范围时同步计入权重），默认内置学习画像并支持按知识库分类/专题抽选，附带已有条目标题去重参考）。
- **解答与图解讲解引导**：`get_answer_explain_rules` 工具 / `explain_answer` 提示词（基于 [解答与图解讲解规范](backend/src/main/resources/prompts/explain-rules.md)，按当前激活学习画像注入技术栈偏好与四步通俗图解方法论）。
- **学习画像管理**：提供 `list_study_profiles`、`get_study_profile`、`save_study_profile`、`set_default_study_profile`、`get_quiz_scope_weights`、`reset_quiz_scope_weights` 工具（持久化至 `knowledge_study_profile` 与 `knowledge_study_scope_weight` 表），并支持在 Web 端「学习画像」页面（`/study-profiles`）可视化维护多套大纲、技术栈偏好与出题权重分布。
- **知识整理引导**：`get_knowledge_organize_rules` 工具 / `organize_knowledge` 提示词（共用 [知识整理规范](backend/src/main/resources/prompts/knowledge-organize.md)，包含对话追问逐条拆分规则与浅色 IDE 风格代码卡片规范）。

## Android 客户端

Android 项目位于 `Android/` 目录，最低支持 Android 7.0（API 24），编译及目标 SDK 为 API 34。

可使用 Android Studio 打开该目录进行开发，也可以通过 Gradle Wrapper 构建 Debug APK。

Windows PowerShell：

```powershell
cd Android
.\gradlew.bat assembleDebug
```

APK 输出路径：

```text
Android/app/build/outputs/apk/debug/app-debug.apk
```

项目同时提供 `Android/run-android.ps1`，用于 Windows 下的模拟器启动与应用运行，使用前需准备脚本要求的 Android SDK 和 AVD 环境。

### 可选 Elasticsearch + 向量模型混合搜索

默认关闭，不影响原有 `search_knowledge` 工具。启用前准备 Elasticsearch 9.x（安装对应版本 IK 分词插件）及 Ollama，并执行 `ollama pull embeddinggemma`。

| 环境变量 | 默认值 |
| --- | --- |
| SEARCH_HYBRID_ENABLED | false |
| SEARCH_CACHE_ENABLED | false |
| SEARCH_CACHE_TTL_SECONDS | 120 |
| SEARCH_CACHE_TIMEOUT_MS | 500 |
| SEARCH_CACHE_KEY_PREFIX | pkb: |
| SEARCH_CACHE_REDIS_HOST | 127.0.0.1 |
| SEARCH_CACHE_REDIS_PORT | 6379 |
| SEARCH_CACHE_REDIS_DATABASE | 0 |
| SEARCH_CACHE_REDIS_USERNAME | 空 |
| SEARCH_CACHE_REDIS_PASSWORD | 空 |
| SEARCH_HYBRID_EMBEDDING_PROVIDER | ollama（可选 openai） |
| SEARCH_HYBRID_EMBEDDING_API_KEY | 空（仅 OpenAI 模式使用） |
| SEARCH_HYBRID_EMBEDDING_MAX_INPUT_CHARS | 900（仅 OpenAI 模式使用） |
| SEARCH_HYBRID_ES_URL | http://127.0.0.1:9200 |
| SEARCH_HYBRID_ES_INDEX | knowledge-questions |
| SEARCH_HYBRID_ES_USERNAME | 空 |
| SEARCH_HYBRID_ES_PASSWORD | 空 |
| SEARCH_HYBRID_OLLAMA_BASE_URL | http://127.0.0.1:11434 |
| SEARCH_HYBRID_OLLAMA_MODEL | embeddinggemma |
| SEARCH_HYBRID_OLLAMA_DIMENSIONS | 768 |
| SEARCH_HYBRID_OLLAMA_QUERY_PREFIX | task: search result \| query: |
| SEARCH_HYBRID_OLLAMA_DOCUMENT_PREFIX | title: none \| text: |

ES 用户名与密码必须同时配置或同时留空；配置后所有 ES 请求使用 HTTP Basic 鉴权。密码通过环境变量注入，不得提交到仓库。HTTP Basic 不提供传输加密，应使用 HTTPS 或可信的本地转发通道。

默认使用 Ollama。OpenAI 兼容模式复用上述 SEARCH_HYBRID_OLLAMA_* 连接与模型配置：将 provider 设为 openai，base URL 设为 http://127.0.0.1:11435（也可包含 /v1），model 设为服务端实际模型名称（如 bge-m3），dimensions 设为 1024，两个 prefix 均设为空字符串。API Key 通过环境变量安全注入，留空时不发送 Authorization 请求头，禁止将真实密钥提交到仓库。OpenAI 模式按 Unicode 码点预截断输入，仅在 HTTP 400/500 明确返回 too large to process 时减半重试，最多两次。切换提供方或截断长度后需重新生成对应向量。

两个 Ollama 前缀的默认值末尾均包含一个空格，覆盖配置时请注意保留所需分隔符。检索客户端读取超时为 5 秒，同步客户端为 60 秒。启用后注册 `search_similar_questions`，通过 RRF 融合关键词与向量检索，最多返回六条知识条目。向量模型异常时降级为 ES 关键词检索，ES 异常时降级为 MySQL 全文检索。

调用 `backup_database(addedIds, updatedIds, deletedIds)` 提交坚果云串行备份。启用混合搜索时，先按题目记录 PENDING，备份成功后仅同步指定 ID 及历史 PENDING ID，单题成功标记 COMPLETED，失败保留 PENDING；空列表或关闭混合搜索时仅备份。网页端直接修改不会自动同步。历史题目可由用户明确授权后手动调用 MCP 工具 `import_es_history`（无参数），或在网页「数据库备份」页面点击「导入历史题目」（POST `/api/search/import-history`，Bearer API Key 鉴权），独立于备份后台串行导入；修改向量维度时使用新索引名称后手动导入。ES 与 Ollama 应部署在可信网络内，不直接暴露到公网。

历史导入进度通过 V21 迁移持久化，仅保留最近一次任务。GET `/api/search/import-history/status` 使用 Bearer API Key 鉴权，返回任务状态、处理总数、成功失败计数及最多 10 个失败题目 ID。状态接口同时返回 ES 当前可搜索题数 esDocumentCount（索引不存在为 0，未启用或查询失败为 null）。网页每 2 秒查询进行中的任务，重复提交不会重复入队。单实例部署下，服务重启后遗留的排队或运行任务标记为 INTERRUPTED，需手动重新导入，不支持断点续传。

网页顶部、首页和搜索页默认使用关键词搜索，可手动切换智能搜索（GET `/api/search?mode=smart`）。智能模式仅返回题目，支持条目类型、标签和星标过滤，融合排名最多 30 条并分页；响应 engine 区分 hybrid、keyword_only、mysql_fallback 和 disabled。未启用混合搜索时回退关键词搜题，未同步的题目可通过关键词搜索或历史题目导入补齐。MCP 混合搜索仍最多返回 6 条。搜索结果卡片统一显示分数：智能融合使用双榜理论满分归一化 RRF（0–100），单榜降级使用单榜理论满分；精确搜索固定为 100 分，关键词及未启用智能搜索时保留原匹配分。

可选 Redis 排名缓存：同时开启 `SEARCH_HYBRID_ENABLED` 和 `SEARCH_CACHE_ENABLED` 后生效，仅缓存网页智能搜索正常融合排名的前 30 个题目 ID 及对应归一化分数。缓存 Key 使用 `smart:v2:` 版本，旧版缓存自然过期。同一查询及筛选条件的不同分页共享缓存，命中后仍实时检查 MySQL 筛选条件并加载正文。缓存默认 120 秒过期，读取不续期；新增题目或排名变化可能在 TTL 内暂未体现。降级结果不缓存，Redis 不可用时自动实时检索。连接池最多 4 个连接，连接、读取和池等待超时默认各 500 毫秒。支持 Redis ACL 用户名和密码，也支持无密码连接。生产环境建议使用独立逻辑库（如 DB 1），凭据通过环境变量注入。默认关闭时不创建 Redis 连接池，不影响 MCP 或关键词搜索。

本地 Redis 集成测试（需在 127.0.0.1:16379 启动无密码 Redis）：在 backend 目录执行 `mvnw.cmd -Dexec.skip=true -Dsearch.cache.integration=true -Dtest=RedisHybridSearchCacheTests test`。普通测试无需 Redis。

### SkyWalking 可选可观测性

默认不挂载 Agent；后端可独立运行，日志包含 tid。启用时仅 WARN 及以上日志通过 Toolkit gRPC 上报。部署脚本读取 `/root/service/<repo>/skywalking.env`，参考 `ops/skywalking/skywalking.env.example`，仅允许固定配置键，不执行 shell 内容。确认 Agent JAR 存在后设置 `SW_ENABLED=true`；回滚始终不挂载 Agent。保留 256 MiB 堆上限，启用时线程栈为 512 KiB、元空间上限为 256 MiB。

OAP 11.1.0：将 `ops/skywalking/meter-analyzer-config/pkb.yaml` 安装至对应配置目录，在 `SW_METER_ANALYZER_ACTIVE_FILES` 原有列表末尾追加 `pkb`，不得覆盖默认列表。Agent 9.8.0 默认连接本机 11800。OAP 与 UI 的实际部署及指标验证由运维阶段完成。

Horizon UI 1.0.1 自定义面板模板后续可通过 REST API [http://127.0.0.1:17128/ui-management/templates](http://127.0.0.1:17128/ui-management/templates) 导入。建议面板（实例维度，指标前缀 `meter_pkb_`）：

| 面板 | 指标与维度 |
| --- | --- |
| 智能搜索 | search_total、search_degrade_total、search_duration_ms_percentile；engine、page、outcome、cache |
| Redis | cache_ops_total、cache_duration_ms_percentile、cache_filtered_total；op、result、error_type |
| Embedding | embedding_total、embedding_duration_ms_percentile、embedding_input_chars_percentile、embedding_truncate_total、embedding_retry_total；kind、outcome |
| Elasticsearch | es_ops_total、es_duration_ms_percentile、es_hits_percentile；op、outcome |
| 后台任务 | sync_items_total、task_duration_ms_percentile、task_queue_wait_ms_percentile、task_queue_size；trigger、task、outcome |
| MCP 与鉴权 | mcp_tool_total、mcp_tool_duration_ms_percentile、auth_failure_total；tool、outcome、channel |

计数器为每分钟增量，直方图展示 P50/P90/P95/P99，耗时单位毫秒。缓存命中率及失败率由对应计数器计算。自定义指标标签仅接受固定白名单，不包含查询、正文、题目 ID 或凭据。无 Agent 测试：在 backend 目录执行 `mvnw.cmd -Dexec.skip=true test`。
