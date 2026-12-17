# 随机题目权重优化设计规划文档

## 1. 背景与现状诊断

### 1.1 当前实现盘点

当前项目中涉及“随机题目”的能力分布在两个独立场景中：

| 场景 | 所属模块 | 当前实现 | 状态与特点 |
| --- | --- | --- | --- |
| **学习画像 / MCP 随机出题（本次核心优化目标）** | `knowledge/study`（`QuizScopeDrawDomainService`、`StudyGuidanceApplicationService`、`KnowledgeStudyGuidanceTools`） | 使用 `System.nanoTime() ^ secureRandom.nextLong()` 配合 `SplittableRandom` 在当前出题范围候选中**等概率无记忆抽取** | 支持 3 种范围来源：`profile`（自定义大纲，如默认 58 项）、`kb_category`（知识库分类）、`kb_topic`（知识库专题） |
| **网页端“随手回顾”（本次同步纳入改造）** | `knowledge/question`（`KnowledgeQuestionMapper.findRandomId`、`useRandomQuestion.ts`） | `SELECT id FROM knowledge_question [WHERE id <> excludeId] ORDER BY RAND() LIMIT 1` | 仅排除当前正在浏览的上一篇条目，无长期抽中记录 |

### 1.2 核心痛点

1. **纯均匀随机存在聚集效应**：在 58 项大纲下做无记忆等概率抽选，短期内很容易重复抽到同一批方向，而另一些知识点长期得不到覆盖。
2. **缺乏进度感知与可观测性**：用户无法直观查看每个出题方向已被抽中多少次、当前抽中概率是多少。
3. **缺少新一轮重置能力**：用户刷完一轮或调整复习阶段后，缺少将出题范围权重恢复为初始均等状态的能力。

---

## 2. 设计目标与开发红线

### 2.1 设计目标

1. **统一初始权重**：出题范围内的全部候选项初始化为相同的权重值（初始值统一为 `1`），初始阶段所有方向抽中概率完全一致。
2. **抽中递增权重**：每抽中某个方向一次，该方向的权重值自动递增（`weight + 1`），并记录累计抽中次数与最近抽中时间。
3. **低权重高概率**：权重值越小的方向，在下一次随机抽选中被抽中的概率越大；同时保持真正的随机性（不退化为死板的顺序轮询），并确保高权重项仍保有小概率复习机会。
4. **多范围来源隔离与动态同步**：完美兼容 `profile`、`kb_category`、`kb_topic` 三种范围来源及多套学习画像，能平滑处理大纲/分类/专题的新增、删除与重命名。
5. **可观测与可重置**：提供 REST 接口、前端页面视图与 MCP 查询/重置工具，支持查看当前权重分布与实时抽中概率，并支持一键重置权重。

### 2.2 开发红线（遵守 `project-notes.md` 与项目约定）

1. **后端采用 DDD 分层架构**：严格归属 `com.example.backend.knowledge.study` 子域的 `domain` / `application` / `infrastructure` / `interfaces` 四层，不破坏已有聚合边界。
2. **后端代码写全中文注释**：所有新增及改动的类、方法、字段、核心算法步骤均补充清晰中文注释。
3. **前端解释性语句采用问号点击展示**：`StudyProfilesView.vue` 中所有关于权重机制、概率计算、重置效果的说明均**不直接平铺展开**，统一收口到问号图标按钮（`<CircleHelp />` + `openHelp(...)`）点击后弹窗展示。
4. **不破坏现有并发编辑机制**：抽题引起的权重变化不得影响 `StudyProfileEditMcpTools` 对画像配置进行的乐观锁 `revision` 校验。
5. **备份兼容与零额外运维成本**：新表纳入 Flyway 迁移（`V15`），利用项目现有 `JdbcMysqlDatabaseBackupExporter`（基于 `information_schema.TABLES` 自动发现全库表）自动纳入坚果云数据库备份。
6. **仓库规范**：实现阶段未获指令不推送远端；本地提交时按改动范围核对是否需要同步更新 `README.md`。

---

## 3. 核心权重与概率算法设计

### 3.1 权重定义与状态流转

为贴合“初始都一样，每抽中一次权重增加，权重少的抽中概率越大”的业务语义，定义每个范围项的权重状态如下：

- **初始权重**：`INITIAL_WEIGHT = 1`（正整数，避免除零且语义直观）。
- **抽中递增值**：每次被抽中后 `weight = weight + 1`，同步 `draw_count = draw_count + 1`、`last_drawn_at = NOW()`。
- **语义关系**：`weight` 越大代表该方向近期/累计被抽中越多，其后续被抽中的概率权重（抽样得分）越低。

### 3.2 概率映射公式对比与选型

设当前候选集合中共有 $N$ 项，第 $i$ 项的权重为 $w_i \ge 1$，当前候选集合的最小权重为：

$$w_{\min} = \min_{1 \le j \le N} w_j$$

定义第 $i$ 项相对当前最小权重的超额差值：

$$\Delta_i = w_i - w_{\min} \ge 0$$

为什么推荐引入**相对差值 $\Delta_i$** 而非直接使用绝对值 $\frac{1}{w_i}$？

- **反例（绝对倒数 $\frac{1}{w_i}$ 的退化问题）**：第 1 轮时（$w \in \{1, 2\}$），未抽项得分 `1.0`，已抽项得分 `0.5`，概率比 `2 : 1`；但刷到第 10 轮时（$w \in \{10, 11\}$），得分变成 `0.10` vs `0.0909`，概率比缩小为 `1.1 : 1`，多轮之后权重机制会逐渐退化为纯均匀随机。
- **引入 $\Delta_i = w_i - w_{\min}$ 后的优势**：无论进行到第 1 轮还是第 100 轮，落后 1 次的项与领先项之间的相对概率倍率始终保持恒定，不随总抽题数增长而钝化。

三种候选映射策略对比：

| 方案 | 抽样得分公式 $s_i$ | $\Delta = 0 / 1 / 2 / 3$ 对应得分 | 优点 | 缺点与风险 |
| --- | --- | --- | --- | --- |
| **方案 A：相对线性反比** | $s_i = \frac{1}{1 + \Delta_i}$ | `1.00 / 0.50 / 0.33 / 0.25` | 极其直观、平滑温和、不易出现极端概率 | 58 项大纲下对已抽 1 次项的压制相对温和 |
| **方案 B：相对平方反比（推荐）** | $s_i = \frac{1}{(1 + \min(\Delta_i, 10))^2}$ | `1.00 / 0.25 / 0.11 / 0.06` | 低权重项优势明显（未抽项是已抽 1 次项的 4 倍、已抽 2 次项的 9 倍），又不至于绝对抽不到高权重项；轮次平移不变 | 相比方案 A 更偏向先覆盖完所有未抽项 |
| **方案 C：相对指数衰减** | $s_i = 0.5^{\min(\Delta_i, 10)}$ | `1.00 / 0.50 / 0.25 / 0.125` | 每多抽 1 次概率严格减半，数学性质干净，防高频复抽极强 | 当大纲新增一项且其他旧项权重已很大时，若不做 $\Delta$ 封顶易导致新项连续霸屏 |

> **推荐选型**：默认采用 **方案 B（相对平方反比）** 或 **方案 C（相对指数衰减，$\beta = 0.5$）**，并在代码上将得分计算独立为领域纯函数（如 `scoreOf(int weight, int minWeight)`），配合差值封顶 `MAX_DELTA = 10` 防止数值下溢与极端饥饿。待确认偏好后可直接固化为默认策略（或在配置项支持策略切换）。

### 3.3 抽中概率与轮盘赌抽样实现

1. 对当前候选列表计算每个候选项的抽样得分 $s_i > 0$，总得分 $S = \sum_{i=1}^{N} s_i$。
2. 每个候选项的理论抽中概率为：

$$P_i = \frac{s_i}{S}$$

3. **随机抽选**：沿用项目现有的高精度混合随机源 `long seed = System.nanoTime() ^ secureRandom.nextLong()`，使用 `new SplittableRandom(seed).nextDouble() * totalScore` 生成落点 `target`，顺序累加得分 `cumulative += score[i]`，首个满足 `cumulative > target` 的候选项即为本次抽中结果（末尾兜底返回最后一项，规避浮点精度边界）。
4. **单数据源一致性**：后端抽选与前端展示的“当前抽中概率（%）”统一调用 `QuizScopeDrawDomainService` 中的同一套概率计算函数，保证页面展示与真实抽题行为 100% 一致。

### 3.4 数值效果推演（以默认 58 项大纲为例，采用推荐方案 B）

- **初始状态（58 项全为 `weight = 1`）**：每项 $\Delta_i = 0, s_i = 1.0$，每项抽中概率均为 $1 / 58 \approx 1.72\%$。
- **抽中 1 次后（1 项为 `weight = 2`，57 项为 `weight = 1`）**：
  - 未抽中项：$s = 1.0$，概率 $1 / 57.25 \approx 1.75\%$；
  - 已抽中项：$s = 0.25$，概率 $0.25 / 57.25 \approx 0.44\%$（立即降至原来的约 1/4）。
- **已覆盖 50 项（50 项为 `weight = 2`，8 项仍为 `weight = 1`）**：
  - 8 个未抽中项合计概率为 $8 / (8 + 50 	imes 0.25) = 8 / 20.5 \approx 39.0\%$（单项 $4.88\%$），大幅加速扫盲；
  - 50 个已抽中项合计 $61.0\%$（单项 $1.22\%$），仍保留自然复查感。
- **全部 58 项均至少抽中 1 次后（全为 `weight = 2`）**：$w_{\min}$ 自动升至 `2`，所有项 $\Delta_i$ 归零，再次回到完全均匀的下一轮抽题！

---

## 4. 关键边界场景设计

| 边界场景 | 处理策略 | 设计原因 |
| --- | --- | --- |
| **三种范围来源切换**（`PROFILE` / `KB_CATEGORY` / `KB_TOPIC`） | 权重按 `(profile_code, scope_source, topic_name)` 三元组隔离持久化 | 同一画像在自定义大纲、分类、专题间切换或临时覆盖 `scopeSource` 时互不污染 |
| **首次使用 / 存量数据平滑升级** | 查询与抽选时对尚未建档的候选项执行惰性初始化（`INSERT IGNORE`，`weight = 1, draw_count = 0`） | 无需人工脚本初始化，兼容已有画像及后续新增的分类/专题 |
| **出题范围新增条目** | 新条目默认初始化为 `weight = 1`（最小基准），并在概率公式中通过 `MAX_DELTA = 10` 限制最大差值 | 新加入的知识点能优先获得考察机会，又不会在旧项权重极大时出现连续几十次霸屏 |
| **出题范围删除或重命名条目** | 抽选与查询始终以当前有效候选集为准过滤；保存 `PROFILE` 大纲时同步清理已移除条目的孤立权重 | 避免已删除条目残留在权重表或参与抽选；`KB_CATEGORY` / `KB_TOPIC` 保持子域松耦合 |
| **删除学习画像** | 删除 `StudyProfile` 时在事务内级联删除该 `profile_code` 的全部权重记录 | 保持数据整洁，防止重建同名画像时继承历史脏数据 |
| **用户显式指定方向**（`prepare_quiz_question(topic="Redis")`） | 若指定方向命中当前范围有效候选集，默认同步执行一次权重 `+1`；若不在当前范围内则不写入权重表 | 用户主动练过的方向也属于已考察，后续随机抽题自然应降低重复率（该策略可在实现前确认是否开启） |
| **并发抽题写入** | 抽中后采用单条原子 SQL `ON DUPLICATE KEY UPDATE weight = weight + 1, draw_count = draw_count + 1, last_drawn_at = NOW()` | 无全表锁风险，并发调用不丢计数 |
| **编辑画像乐观锁冲突** | 权重数据独立存表且不计入 `StudyProfileDetail` 的 `revision` 摘要计算 | 防止用户在 MCP 对话或网页修改画像期间，因一次抽题导致 `STUDY_PROFILE_CONFLICT` |

---

## 5. 数据库与持久化设计

### 5.1 Flyway 迁移脚本（`V15__create_random_weight_tables.sql`）

当前项目最新迁移为 `V14__add_question_plain_text_columns.sql`，本次新增 `V15__create_random_weight_tables.sql`：

```sql
CREATE TABLE IF NOT EXISTS knowledge_study_scope_weight (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键 ID',
    profile_code VARCHAR(64) NOT NULL COMMENT '所属学习画像标识',
    scope_source VARCHAR(32) NOT NULL COMMENT '出题范围来源：PROFILE / KB_CATEGORY / KB_TOPIC',
    topic_name VARCHAR(255) NOT NULL COMMENT '出题范围条目名称（自定义方向、分类名或专题标题）',
    weight INT NOT NULL DEFAULT 1 COMMENT '当前权重值，初始统一为 1，每抽中一次加 1；值越小抽中概率越大',
    draw_count INT NOT NULL DEFAULT 0 COMMENT '累计抽中次数',
    last_drawn_at DATETIME NULL COMMENT '最近一次抽中时间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_study_scope_weight (profile_code, scope_source, topic_name),
    KEY idx_study_scope_weight_profile (profile_code, scope_source)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学习画像出题范围权重表';
```

### 5.2 核心 SQL 约定

1. **批量初始化缺失项**：`INSERT IGNORE INTO knowledge_study_scope_weight (profile_code, scope_source, topic_name, weight, draw_count) VALUES ...`（初始 `weight = 1, draw_count = 0`）。
2. **抽中原子递增**：`INSERT INTO knowledge_study_scope_weight (profile_code, scope_source, topic_name, weight, draw_count, last_drawn_at) VALUES (#{profileCode}, #{scopeSource}, #{topicName}, 2, 1, #{drawnAt}) ON DUPLICATE KEY UPDATE weight = weight + 1, draw_count = draw_count + 1, last_drawn_at = VALUES(last_drawn_at)`。
3. **一键重置**：`UPDATE knowledge_study_scope_weight SET weight = 1, draw_count = 0, last_drawn_at = NULL WHERE LOWER(profile_code) = LOWER(#{profileCode}) AND scope_source = #{scopeSource}`。
4. **清理已移除条目 / 级联删除画像**：按 `(profile_code, scope_source)` 清理不在有效集合内的 `topic_name`；删除画像时按 `LOWER(profile_code)` 全量删除。

---

## 6. 后端 DDD 架构与代码规划

所有变更严格收口在 `com.example.backend.knowledge.study` 子域中，与 `StudyProfile` 聚合解耦为独立的权重模型。

### 6.1 模块文件清单

```text
backend/src/main/java/com/example/backend/knowledge/study/
├── domain/
│   ├── model/
│   │   ├── QuizScopeWeight.java              # [新增] 出题范围条目权重领域实体/值对象
│   │   ├── WeightedTopicCandidate.java       # [新增] 带权重与理论抽中概率的候选值对象
│   │   └── QuizPreparation.java              # [扩展] 补充本次抽中项的权重变更快照字段
│   ├── repository/
│   │   └── QuizScopeWeightRepository.java    # [新增] 权重仓储接口
│   └── service/
│       └── QuizScopeDrawDomainService.java   # [升级] 新增权重反比抽选与实时概率分布计算
├── application/
│   ├── StudyGuidanceApplicationService.java  # [升级] 编排惰性初始化、加权抽选与抽中递增
│   └── StudyProfileManagementService.java    # [升级] 新增权重分布查询、重置，以及保存/删除画像同步
├── infrastructure/
│   └── persistence/
│       ├── QuizScopeWeightRow.java           # [新增] 数据库行映射对象
│       ├── QuizScopeWeightMapper.java        # [新增] MyBatis 持久化 Mapper
│       └── MyBatisQuizScopeWeightRepository.java # [新增] 仓储 MyBatis 实现
└── interfaces/
    ├── rest/
    │   └── StudyProfileController.java       # [扩展] 权重查询与重置 REST 接口
    └── mcp/
        ├── KnowledgeStudyGuidanceTools.java  # [更新] 更新 prepare_quiz_question 工具描述
        └── StudyProfileMcpTools.java         # [扩展] 可选新增权重查询与重置 MCP 工具
```

### 6.2 关键类职责说明

1. **`QuizScopeWeight`（领域模型）**：
   - 封装 `profileCode`、`scopeSource`、`topicName`、`weight`、`drawCount`、`lastDrawnAt`；
   - 强制不变量：`weight >= 1`、`drawCount >= 0`、`topicName` 非空；
   - 提供工厂方法 `initial(profileCode, scopeSource, topicName)` 生成初始权重 `1` 的记录。
2. **`QuizScopeDrawDomainService`（领域服务）**：
   - `evaluateProbabilities(List<QuizScopeWeight> weights)`：计算当前候选集中每一项的实时抽中概率（用于抽选及前端/MCP 展示）；
   - `drawWeighted(List<QuizScopeWeight> weights)`：按反比得分执行轮盘赌抽选，返回 `WeightedDrawResult(selectedTopic, previousWeight, candidateCount, drawProbability)`；
   - 保留 `draw(List<String> candidates)` 作为兼容入口（内部可委托给等权重 `drawWeighted`）。
3. **`StudyGuidanceApplicationService`（应用服务）**：
   - `prepareQuiz(...)` 开启 `@Transactional`：
     1. 解析生效画像 `StudyProfile` 与 `QuizScopeSource`；
     2. 通过 `resolveCandidates(...)` 获取去重保序的当前有效候选列表；
     3. 若为随机抽选：调用 `weightRepository.initializeMissing(...)` 补齐缺失项初始权重 `1` → 读取当前有效候选的权重集合 → 调用 `drawDomainService.drawWeighted(...)` 抽选方向 → 调用 `weightRepository.incrementWeight(...)` 将命中项权重 `+1`；
     4. 若为用户指定方向：检查是否命中当前有效候选集（忽略首尾空格，精确或大小写归一化匹配），命中则执行 `incrementWeight(...)`；
     5. 渲染 `renderQuizGuidance(...)`，在“本次出题锁定参数”中清晰标注：`服务端加权随机抽选（权重越小概率越大），本次方向权重 1 → 2，范围来源 profile，候选总数 58 项`。
4. **`StudyProfileManagementService`（应用服务）**：
   - `getScopeWeights(String profileCode, String scopeSource)`：查询并计算当前有效范围的权重明细（默认按权重升序、抽中概率降序排列，方便用户一眼看到最容易被抽中的薄弱/未覆盖项）与统计摘要（总数、总抽中次数、最小/最大权重）；
   - `resetScopeWeights(String profileCode, String scopeSource)`：将指定画像和范围来源下的全部权重重置为 `1`、`drawCount = 0`、`lastDrawnAt = null`；
   - `save(...)` / `patch(...)`：保存 `PROFILE` 画像后，同步初始化新增大纲项并清理已移除项的权重；
   - `delete(...)`：删除画像时同步清空该画像的全部权重记录。

---

## 7. 接口与 MCP 协议设计

### 7.1 REST 接口（`StudyProfileController`）

1. **查询当前范围权重分布与实时概率**
   - `GET /api/study-profiles/{profileCode}/weights?scopeSource=profile`
   - `scopeSource` 缺省时使用该画像当前生效的 `scopeSource`。
   - 响应示例：
     ```json
     {
       "profileCode": "java-fullstack-interview",
       "scopeSource": "profile",
       "totalCount": 58,
       "totalDraws": 12,
       "minWeight": 1,
       "maxWeight": 3,
       "items": [
         {
           "topicName": "JVM",
           "weight": 1,
           "drawCount": 0,
           "drawProbability": 0.0204,
           "lastDrawnAt": null
         },
         {
           "topicName": "Redis",
           "weight": 3,
           "drawCount": 2,
           "drawProbability": 0.0023,
           "lastDrawnAt": "2026-12-17T04:20:00Z"
         }
       ]
     }
     ```
2. **重置当前范围权重**
   - `POST /api/study-profiles/{profileCode}/weights/reset`
   - 请求体（可选）：`{ "scopeSource": "profile" }`（省略时默认重置该画像当前生效的范围来源）。
   - 响应：返回重置后的最新权重分布对象，前端无需二次请求即可刷新界面。
3. **（二期可选）手动调整单项权重**
   - `PUT /api/study-profiles/{profileCode}/weights/item`
   - 请求体：`{ "scopeSource": "profile", "topicName": "Redis", "weight": 1 }`，允许用户针对薄弱项手动调低权重或针对已掌握项调高权重。

### 7.2 MCP 工具更新

1. **更新 `prepare_quiz_question` 描述**：去掉“只读”字样，明确说明“服务端按出题范围权重加权随机抽选（初始权重相同，每抽中一次权重递增，权重越小抽中概率越大）并记录本次抽中状态”。
2. **新增 `get_quiz_scope_weights`（只读）**：查询指定画像出题范围的权重统计、最低权重（最高概率）方向与最高权重（已高频考察）方向摘要。
3. **新增 `reset_quiz_scope_weights`**：在用户明确要求“重新开始一轮均匀抽题”时，重置指定画像的出题范围权重。

---

## 8. 前端 UI 与交互设计（`StudyProfilesView.vue`）

严格遵循 `project-notes.md` 规范：**所有解释性语句均不直接展开，统一采用问号按钮点击弹窗展示**。

### 8.1 页面布局规划

在 `frontend/src/views/StudyProfilesView.vue` 右侧画像编辑表单下方（非新建状态下显示），新增紧凑卡片区块「出题权重分布」：

1. **头部栏**：
   - 标题：`出题权重分布` + `<button class="help-icon-btn" @click="openHelp('weights')"><CircleHelp :size="15" /></button>`
   - 操作按钮：`刷新`、`重置权重`（点击后二次确认）。
2. **统计摘要胶囊（仅数据，不写解释文案）**：
   - `共 58 项` / `累计抽题 12 次` / `权重区间 1 ~ 3`
3. **紧凑筛选与列表**：
   - 轻量搜索框（按方向名称过滤）+ 排序切换（`低权重优先` / `高权重优先`）；
   - 表格列：`方向`、`权重`、`抽中次数`、`抽中概率`（如 `1.72%`，配细进度条直观可视化）、`最近抽中`；
   - 当用户在上方切换 `scopeSource`（`profile` / `kb_category` / `kb_topic`）或切换左侧画像时，自动重新请求对应范围的权重列表；
   - 移动端（`< 860px`）自动折叠为紧凑行卡片，延续现有响应式样式。

### 8.2 问号帮助内容更新（`HELP_CONTENT`）

- 更新 `topics` 帮助项：将“等概率抽选”更新为“初始权重相同，每抽中一次权重加 1，权重越小抽中概率越大”。
- 新增 `weights` 帮助项（点击标题旁 `?` 图标弹出）：
  - 出题范围内的每一项都会初始化为相同的起始权重（默认 `1`）。
  - 每被抽中一次，该项权重自动加 `1`，累计抽中次数同步增加。
  - 系统按相对权重反比计算抽中概率：权重越小的方向抽中概率越高，权重越大的方向概率越低，但仍保留小概率复查机会。
  - 点击「重置权重」可将当前范围内全部条目恢复为初始权重 `1`，开启新一轮均匀抽题。

### 8.3 前端 API 封装（`frontend/src/api/studyProfiles.ts`）

新增类型与函数：
- `StudyScopeWeightItem`、`StudyScopeWeightSummary`
- `getStudyScopeWeights(profileCode: string, scopeSource?: QuizScopeSource)`
- `resetStudyScopeWeights(profileCode: string, scopeSource?: QuizScopeSource)`

---

## 9. 分期实施路线与验收清单

### 阶段一（核心落地，推荐本次完整实现）

1. **数据库层**：新增 `V15__create_random_weight_tables.sql`，创建 `knowledge_study_scope_weight` 表。
2. **后端领域与持久化层**：实现 `QuizScopeWeight`、`WeightedTopicCandidate`、`QuizScopeWeightRepository`、`QuizScopeWeightMapper`、`MyBatisQuizScopeWeightRepository`，升级 `QuizScopeDrawDomainService`。
3. **后端应用与接口层**：升级 `StudyGuidanceApplicationService` 与 `StudyProfileManagementService`，扩展 `StudyProfileController`（查询与重置权重）与 MCP 工具（更新 `prepare_quiz_question`，新增 `get_quiz_scope_weights`、`reset_quiz_scope_weights`）。
4. **前端页面**：扩展 `studyProfiles.ts` 与 `StudyProfilesView.vue` 的权重分布面板、重置操作及问号弹窗说明。
5. **自动化测试与构建验收**：
   - `QuizScopeDrawDomainServiceTests`：等权均匀性、低权高概率统计验证、轮次平移不变性（相对 $\Delta$）、差值封顶保护、边界异常；
   - `StudyGuidanceApplicationServiceTests`：首次自动初始化、连续抽题权重递增、多 `scopeSource` 隔离、指定方向命中联动；
   - `StudyProfileManagementServiceTests` & `MyBatisQuizScopeWeightRepositoryTests`：增删改大纲同步权重、重置权重、删除画像级联清理、抽题不破坏编辑 `revision`；
   - 前端 `npm run build` 与后端 `./mvnw test` 全量通过。

### 阶段二（按需扩展）

1. **单项权重手动调节**：支持在前端对个别已掌握方向调高权重、对薄弱方向一键置 `1`。
2. **策略可配置化**：支持按画像选择衰减强度（温和反比 / 标准平方反比 / 强指数衰减）。
3. **网页端“随手回顾”同步演进**：如需将相同权重理念扩展到知识库详情页“随手回顾”（`GET /api/questions/random`），可为 `knowledge_question` 新增独立回顾权重表或 `review_weight` 字段，复用同一套 `QuizScopeDrawDomainService` 概率计算逻辑。

---

## 10. 最终定案与随手回顾同步改造设计

### 10.1 已确认方案定案

1. **概率衰减公式（方案 B：相对平方反比）**：
   - 初始权重统一为 `1`，每次抽中权重 `+1`；
   - 抽样得分 $s_i = \frac{1}{(1 + \min(w_i - w_{\min}, 10))^2}$，概率 $P_i = \frac{s_i}{\sum s_j}$；
   - 共享内核抽取 `com.example.backend.knowledge.shared.domain.service.InverseWeightRandomSelector`，供 `knowledge/study` 与 `knowledge/question` 双场景复用。
2. **用户指定方向出题联动（已开启）**：
   - 调用 `prepare_quiz_question(topic="...")` 显式指定方向时，若该方向命中当前生效范围候选集（忽略首尾空白与大小写），同步执行一次权重 `+1`。
3. **网页端“随手回顾”同步纳入改造（已开启）**：
   - 新增独立权重表 `knowledge_question_random_weight`（主键 `question_id` 外键级联删除，避免污染 `knowledge_question.updated_at`）；
   - 存量及新增知识条目通过 `LEFT JOIN` 与 `COALESCE(w.weight, 1)` 天然享有统一初始权重 `1`；
   - `GET /api/questions/random?excludeId=...` 改为按方案 B 加权抽取并在事务内将命中条目权重 `+1`；
   - 新增 `GET /api/questions/random/stats`（查询总条目数、已回顾数、累计回顾次数、权重区间）与 `POST /api/questions/random/weights/reset`（一键重置随手回顾权重）；
   - 前端 `HomeView.vue` 在「随手回顾」按钮旁增加问号图标按钮（`<CircleHelp />`），点击后弹窗展示规则说明、实时回顾统计与一键重置操作（页面本身不展开解释性文案）。