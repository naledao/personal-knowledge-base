-- 学习与出题画像表：持久化不同学习方向的大纲范围、默认技术栈偏好与讲解风格
CREATE TABLE IF NOT EXISTS knowledge_study_profile (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    profile_code VARCHAR(64) NOT NULL COMMENT '画像唯一标识，如 java-fullstack-interview',
    name VARCHAR(128) NOT NULL COMMENT '画像显示名称',
    is_default TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否默认激活：0 否，1 是',
    scope_source VARCHAR(32) NOT NULL DEFAULT 'PROFILE' COMMENT '出题范围来源：PROFILE / KB_CATEGORY / KB_TOPIC',
    topics_json MEDIUMTEXT NULL COMMENT '自定义出题范围条目 JSON 数组',
    tech_stack_rule TEXT NULL COMMENT '默认技术栈与落地偏好',
    explain_style_rule TEXT NULL COMMENT '额外讲解风格补充',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_study_profile_code (profile_code),
    KEY idx_study_profile_default (is_default, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学习与出题画像表';

-- 初始化默认画像（Java 全栈与 AI 工程面试，包含 58 项标准范围）
INSERT INTO knowledge_study_profile (
    profile_code, name, is_default, scope_source, topics_json, tech_stack_rule, explain_style_rule
) VALUES (
    'java-fullstack-interview',
    'Java 全栈与 AI 工程面试',
    1,
    'PROFILE',
    '["操作系统","后端系统设计和场景","计算机网络","设计模式","Docker","Dubbo","ElasticSearch","Git","Hibernate","Java 并发","Java 基础","Java 集合","JVM","JWT","Kafka","Kubernetes","Linux","LoadBalancer","MinIO","MongoDB","MQTT","MyBatis","MySQL","Nacos","Netty","Nginx","OAuth2","OpenFeign","PostgreSQL","Quartz","RabbitMQ","Redis","Seata","Sentinel","SkyWalking","Spring Cloud Gateway","Spring Cloud Stream","Spring Security","Spring 和 Spring Boot","Spring AI","LangChain4j","LangGraph4j","AI Agent 基础","Prompt 工程和结构化输出","Function Calling 和工具调用","MCP","RAG","向量检索和向量数据库","Agent 记忆和上下文管理","Agent 工作流和多 Agent 编排","Agent 可靠性和任务恢复","Agent 安全和权限控制","Agent 可观测性和评测","Agent 性能和成本优化","全栈开发规范","算法","SQL 语句","前端与工程化（Vue 生态）"]',
    '除非用户另有指定，后端默认仅使用 Java 生态技术栈，前端与工程化默认仅使用 Vue 生态技术栈。',
    '优先结合生产故障排查、高并发与一致性权衡及可落地的工程代码展开，采用「直觉类比→核心机制→结构化图解→工程落地」四步讲解节奏。'
) ON DUPLICATE KEY UPDATE
    name = VALUES(name);
