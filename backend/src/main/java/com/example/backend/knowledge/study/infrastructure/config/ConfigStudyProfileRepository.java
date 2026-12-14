package com.example.backend.knowledge.study.infrastructure.config;

import com.example.backend.knowledge.study.domain.model.QuizScopeSource;
import com.example.backend.knowledge.study.domain.model.StudyProfile;
import com.example.backend.knowledge.study.domain.repository.StudyProfileRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/**
 * 基于配置文件的学习画像仓储实现（一期默认实现 / 无数据库单测兜底）。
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

    public static final StudyProfile BUILTIN_FALLBACK_PROFILE = new StudyProfile(
            "java-fullstack-interview",
            "Java 全栈与 AI 工程面试",
            true,
            QuizScopeSource.PROFILE,
            BUILTIN_FALLBACK_TOPICS,
            "除非用户另有指定，后端默认仅使用 Java 生态技术栈，前端与工程化默认仅使用 Vue 生态技术栈。",
            "优先结合生产故障排查、高并发与一致性权衡及可落地的工程代码展开，采用「直觉类比→核心机制→结构化图解→工程落地」四步讲解节奏。");

    private final StudyGuidanceProperties properties;
    private final Map<String, StudyProfile> overrides = new LinkedHashMap<>();
    private boolean initialized;

    public ConfigStudyProfileRepository(StudyGuidanceProperties properties) {
        this.properties = properties;
    }

    @Override
    public synchronized List<StudyProfile> findAll() {
        ensureInitialized();
        return List.copyOf(overrides.values());
    }

    @Override
    public synchronized Optional<StudyProfile> findByCode(String profileCode) {
        if (profileCode == null || profileCode.isBlank()) {
            return Optional.empty();
        }
        ensureInitialized();
        return Optional.ofNullable(overrides.get(profileCode.trim().toLowerCase(Locale.ROOT)));
    }

    @Override
    public synchronized StudyProfile findDefault() {
        List<StudyProfile> all = findAll();
        return all.stream()
                .filter(StudyProfile::isDefault)
                .findFirst()
                .orElse(all.get(0));
    }

    @Override
    public synchronized StudyProfile save(StudyProfile profile) {
        ensureInitialized();
        String key = profile.profileCode().toLowerCase(Locale.ROOT);
        if (profile.isDefault()) {
            clearDefaultInMemory();
        } else if (overrides.isEmpty() || (overrides.containsKey(key) && overrides.get(key).isDefault())) {
            boolean hasOtherDefault = overrides.entrySet().stream()
                    .anyMatch(e -> !e.getKey().equals(key) && e.getValue().isDefault());
            if (!hasOtherDefault) {
                profile = profile.withDefault(true);
            }
        }
        overrides.put(key, profile);
        return profile;
    }

    @Override
    public synchronized StudyProfile setDefault(String profileCode) {
        ensureInitialized();
        String key = profileCode == null ? "" : profileCode.trim().toLowerCase(Locale.ROOT);
        StudyProfile existing = overrides.get(key);
        if (existing == null) {
            throw new IllegalArgumentException("未找到学习画像: " + profileCode);
        }
        clearDefaultInMemory();
        StudyProfile updated = existing.withDefault(true);
        overrides.put(key, updated);
        return updated;
    }

    @Override
    public synchronized void deleteByCode(String profileCode) {
        ensureInitialized();
        String key = profileCode == null ? "" : profileCode.trim().toLowerCase(Locale.ROOT);
        StudyProfile removed = overrides.get(key);
        if (removed == null) {
            throw new IllegalArgumentException("未找到学习画像: " + profileCode);
        }
        if (overrides.size() <= 1) {
            throw new IllegalStateException("至少需要保留一个学习画像，无法删除最后一个画像");
        }
        overrides.remove(key);
        if (removed.isDefault()) {
            String firstKey = overrides.keySet().iterator().next();
            overrides.put(firstKey, overrides.get(firstKey).withDefault(true));
        }
    }

    private void ensureInitialized() {
        if (initialized) {
            return;
        }
        initialized = true;
        List<StudyGuidanceProperties.ProfileConfig> configured = properties.getProfiles();
        List<StudyProfile> initial = (configured == null || configured.isEmpty())
                ? List.of(BUILTIN_FALLBACK_PROFILE)
                : configured.stream().map(this::toDomain).toList();
        for (StudyProfile p : initial) {
            overrides.put(p.profileCode().toLowerCase(Locale.ROOT), p);
        }
    }

    private void clearDefaultInMemory() {
        List<String> keys = new ArrayList<>(overrides.keySet());
        for (String k : keys) {
            StudyProfile existing = overrides.get(k);
            if (existing.isDefault()) {
                overrides.put(k, existing.withDefault(false));
            }
        }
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
