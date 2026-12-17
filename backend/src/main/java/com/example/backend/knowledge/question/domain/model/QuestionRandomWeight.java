package com.example.backend.knowledge.question.domain.model;

import com.example.backend.knowledge.shared.domain.service.InverseWeightRandomSelector;

/**
 * 知识条目随手回顾权重值对象：用于反比加权随机抽选与回顾分布统计。
 */
public record QuestionRandomWeight(long questionId, int weight, int drawCount) {
    /** 校验领域不变量，确保条目 ID 有效且权重不低于初始值 1。 */
    public QuestionRandomWeight {
        if (questionId <= 0) {
            throw new IllegalArgumentException("知识条目 ID 必须为正整数");
        }
        if (weight < InverseWeightRandomSelector.INITIAL_WEIGHT) {
            throw new IllegalArgumentException("随手回顾权重不能小于 " + InverseWeightRandomSelector.INITIAL_WEIGHT);
        }
        if (drawCount < 0) {
            throw new IllegalArgumentException("累计回顾次数不能为负数");
        }
    }
}