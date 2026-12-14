package com.example.backend.knowledge.study.domain.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 学习与自测画像聚合根：封装出题范围、默认技术栈偏好与额外讲解风格。
 */
public record StudyProfile(
        String profileCode,
        String name,
        boolean isDefault,
        QuizScopeSource scopeSource,
        List<String> topics,
        String techStackRule,
        String explainStyleRule) {

    /** 校验并规范化画像字段，确保出题范围去重保序。 */
    public StudyProfile {
        if (profileCode == null || profileCode.isBlank()) {
            throw new IllegalArgumentException("学习画像标识 profileCode 不能为空");
        }
        profileCode = profileCode.trim();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("学习画像名称不能为空");
        }
        name = name.trim();
        scopeSource = scopeSource == null ? QuizScopeSource.PROFILE : scopeSource;
        topics = normalizeTopics(topics);
        techStackRule = normalizeText(techStackRule);
        explainStyleRule = normalizeText(explainStyleRule);
    }

    private static List<String> normalizeTopics(List<String> rawTopics) {
        if (rawTopics == null || rawTopics.isEmpty()) {
            return List.of();
        }
        Set<String> deduplicated = new LinkedHashSet<>();
        for (String item : rawTopics) {
            if (item != null && !item.isBlank()) {
                deduplicated.add(item.trim());
            }
        }
        return List.copyOf(new ArrayList<>(deduplicated));
    }

    private static String normalizeText(String value) {
        return (value == null || value.isBlank()) ? "" : value.trim();
    }
}
