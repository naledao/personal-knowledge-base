package com.example.backend.knowledge.question.application.dto;

/**
 * 随手回顾权重统计视图：用于前端问号弹窗展示回顾进度与权重区间。
 */
public record RandomWeightStats(
        int totalQuestions,
        int reviewedQuestions,
        int totalDraws,
        int minWeight,
        int maxWeight) {
}