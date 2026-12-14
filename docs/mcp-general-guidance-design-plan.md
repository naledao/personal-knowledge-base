# 将本地 Agent 约束集成至 MCP 的通用引导体系设计规划

> 本文档面向后续负责落地实现的开发 Agent，基于当前 `backend/`（Spring AI MCP Server，无状态 Streamable HTTP）、`frontend/`、`prompts/knowledge-organize.md` 及本地 `AGENTS.md` 约束实践，规划一套**跨客户端通用、可配置领域画像、DDD 分层清晰、分阶段演进**的 MCP 引导能力集成方案。

## 1. 背景与现状诊断

### 1.1 当前痛点
1. **约束强绑定本机文件，无法跨端复用**：目前出题规范、58 项题目范围、解答风格（含 `eli5` 图解讲解）以及知识库整理细则（追问拆分、IDE 风格代码卡片）散落在本地 `AGENTS.md` 中，切换客户端（Web、桌面端、不同 IDE/CLI Agent）或换设备时无法自动生效。
2. **确定性动作依赖本地 Shell/Python**：原 `AGENTS.md` 第 5 条要求 Agent 自行执行代码获取高精度时间戳（如 `time.time_ns()`）并在 `1..N` 中抽号；但在无终端权限或纯对话 MCP 客户端中无法稳定执行，容易退化为模型主观偏好选题。
3. **内容与特定用户/客户端耦合，不够通用**：
   - 58 项题目范围和「默认 Java 后端 / Vue 前端」硬编码在文档里，无法平滑复用到其他学科或技术方向。
   - `/root/.gemini/config/skills/eli5/SKILL.md` 属于特定机器路径，远端 MCP 无法要求任意客户端读取该路径。
   - `agy mcp disable knowledge-mcp && agy mcp enable knowledge-mcp` 属于特定 CLI 客户端的刷新指令，不应进入通用 MCP 规范。

### 1.2 现有 MCP 能力盘点
- **协议与能力**：`backend/src/main/resources/application.yaml` 已配置 Spring AI MCP Server（`protocol: STATELESS`、`type: SYNC`、`capabilities.tool: true`、`capabilities.prompt: true`、`capabilities.resource: false`）。
- **已有双入口模式**：`KnowledgeOrganizePrompt` 已通过 `@McpTool(name = "get_knowledge_organize_rules")` + `@McpPrompt(name = "organize_knowledge")` 共享 `classpath:prompts/knowledge-organize.md`。
- **已有硬校验**：`McpHtmlAnswerValidator` 已校验 `answerText` 的完整 HTML 文档结构、内联 `<style>`、移动端 `viewport` 与禁用外链资源。
- **缺口**：
  - 缺少「出题（含服务端随机抽选）」与「讲解/解答」两类 MCP 引导入口；
  - 缺少可配置的学习画像（Profile）与动态范围源（自定义清单 vs 知识库现有分类/专题）；
  - `prompts/knowledge-organize.md` 尚未吸收本地约束中的**对话追问逐条拆分规则**与**浅色主题 IDE 风格代码卡片规范**。

## 2. 设计目标与红线约束

### 2.1 设计目标
1. **协议层通用**：兼容所有 MCP 客户端——以「极简 `instructions` 路由 + `@McpTool` 通用兜底 + `@McpPrompt` 快捷指令」作为核心分发机制。
2. **确定性逻辑服务端化**：高精度时间戳随机抽号、已有条目去重摘要查询由 MCP 服务端完成，不再依赖客户端 Shell。
3. **业务域通用**：将“题目范围、默认技术栈、讲解风格”抽象为可配置的 **Study Profile（学习/自测画像）**；默认开箱内置当前 Java/Vue/AI 58 项范围，同时支持直接从知识库现有 `Category`/`Topic` 动态抽题。
4. **平滑演进与向后兼容**：保留现有所有 MCP 工具名、参数及 `get_knowledge_organize_rules` / `organize_knowledge` 入口，增量扩展。

### 2.2 开发红线（遵守 `project-notes.md` 与项目约定）
1. **后端严格采用 DDD 分层**：`domain` / `application` / `infrastructure` / `interfaces/mcp`（及二期 `interfaces/rest`），全部后端代码编写清晰中文注释。
2. **禁止泄露本机强绑定内容**：通用 MCP 规则与代码中不得包含 `/root/.gemini/...` 等本机路径，也不得包含 `agy mcp ...` 等特定客户端命令。
3. **数据库增量演进**：二期持久化必须通过 Flyway 增量脚本（`V9+`，MySQL `InnoDB` + `utf8mb4`）完成，禁止破坏现有 `V1`–`V8` 表结构。
4. **前端交互规范**：二期若在前端新增 Profile 配置界面，所有解释性提示语不直接平铺展开，统一采用问号图标（`?`）点击后弹出/展示说明。
5. **仓库规范**：未经明确要求不执行 `git push`；本地提交时按需同步更新 `README.md`。

## 3. 原 `AGENTS.md` 能力拆解与归属矩阵

| 原文档能力 | 归属目标 | 处理策略 |
| :--- | :--- | :--- |
| 出题规则（8 条核心红线）+ 固定输出格式 | `prompts/quiz-rules.md` + `prepare_quiz_question` / `quiz_question` | 完整保留「只出题不给答案、一次一题、单一知识点+具体场景、不泄露线索、时效性、先联网检索（客户端支持时）」 |
| 高精度时间戳随机抽号（1..N） | `QuizScopeDrawDomainService`（服务端领域服务） | 使用 `System.nanoTime()` 结合 `SecureRandom` 在服务端等概率抽选，返回命中方向与规则，零本地命令依赖 |
| 58 项题目范围 | `StudyProfile`（一期 YAML 默认内置，二期入库可编辑） | 支持三种范围源：`CUSTOM_LIST`（自定义大纲）、`KB_CATEGORY`（知识库分类）、`KB_TOPIC`（知识库专题） |
| 解答规则（具体场景、Java/Vue 技术栈、范围优先） | `prompts/explain-rules.md` + `get_answer_explain_rules` / `explain_answer` | 技术栈与优先范围由当前激活 `StudyProfile` 动态注入，默认保持 Java 后端 + Vue 前端 |
| `eli5` 图解讲解要求 | 内联至 `prompts/explain-rules.md` | 剥离本机路径，将“直觉类比 → 核心机制拆解 → 结构化图解/流程 → 落地示例与边界”方法论直接写入模板 |
| 对话顺序逐条拆解原题与独立追问 | 合并至 `prompts/knowledge-organize.md` | 明确原题及每个独立追问单独入库、补齐上下文、合并同义问法 |
| 浅色主题 IDE 风格代码卡片规范 | 合并至 `prompts/knowledge-organize.md` | 明确语言头栏、一键复制（兼容 HTTPS Clipboard API 与 HTTP `execCommand` 降级）、内联词法高亮、不可选中行号槽、横向滚动，并附精简参考模板 |
| `agy mcp disable/enable` 刷新命令 | 剔除 | 不进入 MCP，仅由用户按需保留在个人客户端配置中 |

## 4. MCP 协议层设计

### 4.1 精简 `application.yaml` 的 `instructions`（常驻路由层）
保持简短（约 350–450 字），避免每轮对话浪费上下文 Token，同时明确三大场景的工具路由：
- **出题场景**：当用户索要题目/自测/抽题时，**必须先调用** `prepare_quiz_question`（或使用 `quiz_question` 提示词），并严格遵守“只输出题目，绝不输出答案、提示或解析”的最高优先级红线。
- **解答场景**：当用户明确要求回答、解析、讲解原理或展开讨论时，先调用 `get_answer_explain_rules`（或使用 `explain_answer` 提示词）获取当前生效的讲解风格与技术栈偏好。
- **整理场景**：保留现有对 `get_knowledge_organize_rules` / `organize_knowledge`、标签必填、浅色 HTML 格式及收尾 `backup_database` 的核心提示。

### 4.2 新增与升级的 MCP 工具与提示词清单

#### 1. 出题引导：`prepare_quiz_question`（Tool）+ `quiz_question`（Prompt）
- **Tool 名称**：`prepare_quiz_question`
- **只读性质**：只读，不修改任何知识库数据。
- **入参**：
  - `topic`（`String`，可选）：用户明确指定的方向（如 `Redis`、`Spring Security`）；传入时跳过随机抽号，直接围绕该方向生成出题约束。
  - `profileCode`（`String`，可选）：指定学习画像标识，缺省使用当前默认画像。
  - `scopeSource`（`String`，可选）：覆盖画像默认范围来源，支持 `profile`（默认自定义大纲）、`kb_category`（知识库现有分类）、`kb_topic`（知识库现有专题）。
  - `includeExistingHints`（`Boolean`，可选，默认 `true`）：是否附带该方向下知识库已收录的最近若干条题目标题摘要，供 Agent 避开重复出题。
- **返回内容**：结构化组装后的纯文本/Markdown 引导指令，包含：
  1. **本次锁定方向**（随机抽中项或用户指定项，明确禁止因搜索结果更换方向或重抽）；
  2. **已有收录去重提示**（可选，最多列出最近 5–8 条相关标题，避免出完全重复的题）；
  3. **完整出题红线与输出格式**（来自 `prompts/quiz-rules.md`，置于返回文本首尾强化近因遵循）。
- **Prompt 名称**：`quiz_question`（可选参数 `topic`、`profileCode`），与 Tool 共用同一应用服务输出。

#### 2. 解答引导：`get_answer_explain_rules`（Tool）+ `explain_answer`（Prompt）
- **Tool 名称**：`get_answer_explain_rules`
- **入参**：`profileCode`（`String`，可选）。
- **返回内容**：基于 `prompts/explain-rules.md` 渲染后的规范，包含：
  1. **通俗图解讲解方法论（内联 ELI5）**：先给核心直觉/生活类比 → 分步拆解底层原理与流转过程 → 给出清晰图解（流程图/状态表/结构对比）→ 落地到具体工程代码/配置示例与避坑边界。
  2. **当前画像技术栈约束**：例如后端默认 Java 生态、前端默认 Vue 生态，优先选用当前范围技术栈（无法满足时先说明局限再推荐外部方案）。
  3. **跨客户端时效性核对**：若客户端具备联网能力，涉及版本行为与 API 差异时先核对官方文档。
- **Prompt 名称**：`explain_answer`（可选参数 `profileCode`）。

#### 3. 画像查询（一期只读，二期可扩展写工具）：`list_study_profiles`（Tool）
- 返回当前可用学习画像列表（`profileCode`、`name`、`isDefault`、`scopeSource`、技术栈摘要、范围条目数），方便 Agent 或用户了解和切换画像。

#### 4. 知识整理升级：`get_knowledge_organize_rules`（Tool）+ `organize_knowledge`（Prompt）
- 保持接口签名与工具名 100% 不变。
- 在 `backend/src/main/resources/prompts/knowledge-organize.md` 中新增两个小节：
  1. **对话整理与追问拆分原则**：按对话顺序核对原题与全部独立追问（术语解释、原理、实践问题），每个独立追问单独建条、补齐上下文并合并同义问法。
  2. **多行代码/配置/命令的浅色 IDE 风格代码卡片规范**：禁止仅用纯文本单色 `<pre><code>`，明确语言头栏、一键复制（HTTPS Clipboard API + HTTP `execCommand` 降级）、内联 CSS 语法高亮、不可选中行号槽与横向滚动，并附一段精简自包含 HTML/CSS/JS 参考片段。

## 5. 后端 DDD 架构与代码规划

### 5.1 包结构（新增 `study` 子域）

```text
backend/src/main/java/com/example/backend/knowledge/study/
├── domain/
│   ├── model/
│   │   ├── StudyProfile.java              # 学习画像聚合根/值对象
│   │   ├── QuizScopeSource.java           # 枚举：PROFILE / KB_CATEGORY / KB_TOPIC
│   │   └── QuizPreparation.java           # 抽选结果值对象（锁定方向、来源、范围总数、去重参考标题）
│   ├── repository/
│   │   └── StudyProfileRepository.java    # 画像仓储接口（一期配置实现，二期 MyBatis 实现）
│   └── service/
│       └── QuizScopeDrawDomainService.java # 高精度时间戳随机抽选领域服务
├── application/
│   ├── StudyGuidanceApplicationService.java # 组装出题引导、解答规范与画像列表
│   └── StudyPromptTemplateLoader.java       # 加载 classpath 下 quiz-rules.md / explain-rules.md
├── infrastructure/
│   ├── config/
│   │   ├── StudyGuidanceProperties.java   # @ConfigurationProperties 绑定默认画像与 58 项范围
│   │   └── ConfigStudyProfileRepository.java # 一期基于配置的仓储实现
│   └── persistence/                       # 二期扩展：MyBatisStudyProfileRepository / Mapper / Row
└── interfaces/
    ├── mcp/
    │   └── KnowledgeStudyGuidanceTools.java # @McpTool 与 @McpPrompt 统一出口
    └── rest/                              # 二期扩展：StudyProfileController
```

### 5.2 关键领域逻辑设计
1. **高精度时间戳随机抽选（`QuizScopeDrawDomainService`）**
   - 接收候选列表 `List<String> candidates`（非空且去重保序，条目数 `N`）。
   - 使用 `System.nanoTime()` 与 `SecureRandom` 混合种子（如 `new SplittableRandom(System.nanoTime() ^ secureRandom.nextLong())`）在 `[0, N)` 中等概率抽取索引，确保高频连续调用也不出现时间片碰撞，且彻底无主观偏好。
2. **去重参考提示（`StudyGuidanceApplicationService`）**
   - 当 `includeExistingHints = true` 时，复用现有 `KnowledgeSearchService` 按抽中方向关键词查询已有条目标题（最多取前 6 条，仅提取标题纯文本摘要，不返回正文以节约 Token），作为“以下题目已收录，请优先考察其他细分知识点或场景”的参考。
3. **与现有 `KnowledgeOrganizePrompt` 的关系**
   - 保留 `knowledge.organization.interfaces.mcp.KnowledgeOrganizePrompt` 不动（保持包路径与已有测试稳定），仅升级其加载的 `prompts/knowledge-organize.md`。

## 6. 二期扩展规划：数据库持久化与前端配置（通用平台化）

当一期在 MCP 侧稳定运行后，二期通过增量迁移实现多画像持久化与可视化配置：

### 6.1 数据库迁移（`V9__create_study_profile.sql`）
- 表名：`knowledge_study_profile`（`InnoDB`、`utf8mb4_unicode_ci`）
- 核心字段：
  - `id`（`BIGINT UNSIGNED AUTO_INCREMENT`）
  - `profile_code`（`VARCHAR(64) UNIQUE NOT NULL`，如 `java-fullstack-interview`、`ai-agent`、`general`）
  - `name`（`VARCHAR(128) NOT NULL`）
  - `is_default`（`TINYINT(1) NOT NULL DEFAULT 0`）
  - `scope_source`（`VARCHAR(32) NOT NULL DEFAULT 'PROFILE'`：`PROFILE` / `KB_CATEGORY` / `KB_TOPIC`）
  - `topics_json`（`MEDIUMTEXT NULL`，自定义出题范围 JSON 数组）
  - `tech_stack_rule`（`TEXT NULL`，默认技术栈与落地偏好）
  - `explain_style_rule`（`TEXT NULL`，额外讲解风格补充）
  - `created_at` / `updated_at`（`DATETIME`）
- 首次启动或迁移时写入默认画像（包含当前 58 项范围与 Java/Vue 偏好），实现平滑无痛切换。

### 6.2 二期管理能力与前端设置页
- **MCP 写工具**：新增 `save_study_profile`、`set_default_study_profile`，允许用户直接在对话中让 Agent 增删出题范围或新建学习画像。
- **前端设置页**：在现有设置区域新增「学习与出题画像」配置项（编辑画像名称、切换范围来源、批量维护大纲条目、配置默认技术栈）。所有字段说明文字遵循 `project-notes.md` 规范，不直接平铺展开，采用问号图标点击后弹出提示。

## 7. 实施路线与验收清单

### 阶段一（MVP，优先落地）
1. **升级知识整理模板**：更新 `backend/src/main/resources/prompts/knowledge-organize.md`，合入追问逐条拆分规则与浅色 IDE 风格代码卡片规范。
2. **新增模板文件**：新增 `backend/src/main/resources/prompts/quiz-rules.md` 与 `backend/src/main/resources/prompts/explain-rules.md`。
3. **实现 `study` 子域**：新增配置属性（默认内置 58 项大纲 + Java/Vue 画像）、`QuizScopeDrawDomainService`、`StudyGuidanceApplicationService` 与 `KnowledgeStudyGuidanceTools`（含 `@McpTool` 与 `@McpPrompt`）。
4. **更新 `application.yaml`**：精简并补齐 `spring.ai.mcp.server.instructions` 三大场景路由，添加默认 `app.study` 配置段。
5. **补充自动化测试**：
   - 单元测试：`QuizScopeDrawDomainServiceTests`（边界与均匀性校验）、`KnowledgeStudyGuidanceToolsTests`（指定方向 / 随机抽选 / `kb_category` 模式 / 去重提示 / 解答规范渲染）。
   - 集成测试：更新 `McpEndpointIntegrationTests`，验证 `tools/list`、`prompts/list`、`tools/call`（`prepare_quiz_question`、`get_answer_explain_rules`、`list_study_profiles`）与 `prompts/get`（`quiz_question`、`explain_answer`）端到端可用。
6. **文档同步**：更新 `README.md` 的 MCP 接入章节，补充新工具与提示词说明。

### 阶段二（通用平台化，按需推进）
1. 新增 Flyway `V9__create_study_profile.sql` 与 `MyBatisStudyProfileRepository`，无缝替换一期配置仓储。
2. 开放 REST 接口与 MCP 画像管理工具，并补齐前端「学习画像」设置界面（问号点击展示说明）。
3. 视使用反馈迭代：支持按分类/标签过滤抽题、错题/低掌握度加权抽题。