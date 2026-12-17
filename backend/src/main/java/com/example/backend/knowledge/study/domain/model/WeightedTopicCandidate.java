package com.example.backend.knowledge.study.domain.model;

import java.time.LocalDateTime;

/**
 * 带权重与实时理论抽中概率的出题范围候选值对象，供抽选与前端/MCP 展示复用。
 */
public record WeightedTopicCandidate(
        String topicName,
        int weight,
        int drawCount,
        double drawProbability,
        LocalDateTime lastDrawnAt) {
}