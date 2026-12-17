package com.example.backend.knowledge.study.domain.model;

import com.example.backend.knowledge.shared.domain.service.InverseWeightRandomSelector;
import java.time.LocalDateTime;

/**
 * 学习画像出题范围条目权重领域模型：记录单个出题方向的权重值、累计抽中次数与最近抽中时间。
 */
public record QuizScopeWeight(
        String profileCode,
        QuizScopeSource scopeSource,
        String topicName,
        int weight,
        int drawCount,
        LocalDateTime lastDrawnAt) {

    /** 校验领域不变量，确保标识有效且权重不少于初始基准值 1。 */
    public QuizScopeWeight {
        if (profileCode == null || profileCode.isBlank()) {
            throw new IllegalArgumentException("学习画像标识 profileCode 不能为空");
        }
        profileCode = profileCode.trim();
        scopeSource = scopeSource == null ? QuizScopeSource.PROFILE : scopeSource;
        if (topicName == null || topicName.isBlank()) {
            throw new IllegalArgumentException("出题范围条目名称 topicName 不能为空");
        }
        topicName = topicName.trim();
        if (weight < InverseWeightRandomSelector.INITIAL_WEIGHT) {
            throw new IllegalArgumentException("出题范围权重不能小于 " + InverseWeightRandomSelector.INITIAL_WEIGHT);
        }
        if (drawCount < 0) {
            throw new IllegalArgumentException("累计抽中次数不能为负数");
        }
    }

    /** 构造指定范围条目的初始权重对象（初始权重统一为 1，抽中次数为 0）。 */
    public static QuizScopeWeight initial(String profileCode, QuizScopeSource scopeSource, String topicName) {
        return new QuizScopeWeight(
                profileCode, scopeSource, topicName, InverseWeightRandomSelector.INITIAL_WEIGHT, 0, null);
    }
}