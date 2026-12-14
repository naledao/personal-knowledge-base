package com.example.backend.knowledge.study.infrastructure.config;

import com.example.backend.knowledge.study.domain.model.QuizScopeSource;
import com.example.backend.knowledge.study.domain.model.StudyProfile;
import com.example.backend.knowledge.study.domain.repository.StudyProfileRepository;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/**
 * 基于配置文件的学习画像仓储实现（一期默认实现）。
 */
@Repository
public class ConfigStudyProfileRepository implements StudyProfileRepository {
    private static final List<String> BUILTIN_FALLBACK_TOPICS = List.of(
            "操作系统", "后端系统设计和场景", "计算机网络", "设计模式", "Docker",
            "Dubbo", "ElasticSearch", "Git", "Hibernate", "Java 并发",
            "Java 基础", "Java 集合", "JVM", "JWT", "Kafka",
            "Kubernetes", "Linux", "LoadBalancer", "MinIO", "MongoDB",
            "MQTT", "MyBatis", "MySQL", "Nacos", "Netty",
            "Nginx", "OAuth2", "OpenFeign", "PostgreSQL", "Quartz",
            "RabbitMQ", "Redis", "Seata", "Sentinel", "SkyWalking",
            "Spring Cloud Gateway", "Spring Cloud Stream", "Spring Security", "Spring 和 Spring Boot", "Spring AI",
            "LangChain4j", "LangGraph4j", "AI Agent 基础", "Prompt 工程和结构化输出", "Function Calling 和工具调用",
            "MCP", "RAG", "向量检索和向量数据库", "Agent 记忆和上下文管理", "Agent 工作流和多 Agent 编排",
            "Agent 可靠性和任务恢复", "Agent 安全和权限控制", "Agent 可观测性和评测", "Agent 性能和成本优化", "全栈开发规范",
            "算法", "SQL 语句", "前端与工程化（Vue 生态）");

    private static final StudyProfile BUILTIN_FALLBACK_PROFILE = new StudyProfile(
            "java-fullstack-interview",
            "Java 全栈与 AI 工程面试",
            true,
            QuizScopeSource.PROFILE,
            BUILTIN_FALLBACK_TOPICS,
            "除非用户另有指定，后端默认仅使用 Java 生态技术栈，前端与工程化默认仅使用 Vue 生态技术栈。",
            "优先结合生产故障排查、高并发/一致性权衡与可落地的工程代码展开，采用直觉类比→分步拆解→结构化图解→避坑边界的讲解节奏。");

    private final StudyGuidanceProperties properties;

    public ConfigStudyProfileRepository(StudyGuidanceProperties properties) {this.properties = properties;}

    @Override
    public List<StudyProfile> findAll() {
        List<StudyGuidanceProperties.ProfileConfig> configured = properties.getProfiles();
        if (configured == null || configured.isEmpty()) {
            return List.of(BUILTIN_FALLBACK_PROFILE);
        }
        return configured.stream().map(this::toDomain).toList();
    }

    @Override
    public Optional<StudyProfile> findByCode(String profileCode) {
        if (profileCode == null || profileCode.isBlank()) {
            return Optional.empty();
        }
        String target = profileCode.trim();
        return findAll().stream()
                .filter(profile -> profile.profileCode().equalsIgnoreCase(target))
                .findFirst();
    }

    @Override
    public StudyProfile findDefault() {
        List<StudyProfile> all = findAll();
        return all.stream()
                .filter(StudyProfile::isDefault)
                .findFirst()
                .orElse(all.get(0));
    }

    private StudyProfile toDomain(StudyGuidanceProperties.ProfileConfig item) {
        return new StudyProfile(
                item.getProfileCode(),
                item.getName(),
                item.isDefaultProfile(),
                QuizScopeSource.fromValue(item.getScopeSource()),
                item.getTopics(),
                item.getTechStackRule(),
                item.getExplainStyleRule());
    }
}
