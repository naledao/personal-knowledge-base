package com.example.backend.knowledge.study.domain.model;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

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
        String explainStyleRule,
        String quizPhrasingPreference,
        String postQuizAction) {

    public StudyProfile(String profileCode, String name, boolean isDefault, QuizScopeSource scopeSource,
            List<String> topics, String techStackRule, String explainStyleRule) {
        this(profileCode, name, isDefault, scopeSource, topics, techStackRule, explainStyleRule, null, null);
    }

    private static final int MAX_CODE_LENGTH = 64;
    private static final int MAX_NAME_LENGTH = 128;
    private static final Pattern CODE_PATTERN = Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9_-]*$");

    /** 校验并规范化画像字段，确保出题范围去重保序。 */
    public StudyProfile {
        if (profileCode == null || profileCode.isBlank()) {
            throw new IllegalArgumentException("学习画像标识 profileCode 不能为空");
        }
        profileCode = profileCode.trim();
        if (profileCode.length() > MAX_CODE_LENGTH) {
            throw new IllegalArgumentException("学习画像标识 profileCode 不能超过 " + MAX_CODE_LENGTH + " 个字符");
        }
        if (!CODE_PATTERN.matcher(profileCode).matches()) {
            throw new IllegalArgumentException("学习画像标识 profileCode 仅允许字母、数字、连字符和下划线，且需以字母或数字开头");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("学习画像名称不能为空");
        }
        name = name.trim();
        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("学习画像名称不能超过 " + MAX_NAME_LENGTH + " 个字符");
        }
        scopeSource = scopeSource == null ? QuizScopeSource.PROFILE : scopeSource;
        topics = normalizeTopics(topics);
        techStackRule = normalizeText(techStackRule);
        explainStyleRule = normalizeText(explainStyleRule);
        quizPhrasingPreference = normalizeQuizSetting(quizPhrasingPreference);
        postQuizAction = normalizeQuizSetting(postQuizAction);
    }

    /** 返回切换默认标记后的新画像副本。 */
    public StudyProfile withDefault(boolean defaultFlag) {
        return new StudyProfile(profileCode, name, defaultFlag, scopeSource, topics, techStackRule, explainStyleRule, quizPhrasingPreference, postQuizAction);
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

    /** 校验画像级出题设置的长度并规范化空值。 */
    private static String normalizeQuizSetting(String value) {
        if (value != null && value.length() > 4000) {
            throw new IllegalArgumentException("出题设置不能超过 4000 字符");
        }
        return normalizeText(value);
    }

    private static String normalizeText(String value) {
        return (value == null || value.isBlank()) ? "" : value.trim();
    }
}
