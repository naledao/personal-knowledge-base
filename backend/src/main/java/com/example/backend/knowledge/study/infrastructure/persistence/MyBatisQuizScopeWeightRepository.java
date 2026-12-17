package com.example.backend.knowledge.study.infrastructure.persistence;

import com.example.backend.knowledge.shared.domain.service.InverseWeightRandomSelector;
import com.example.backend.knowledge.study.domain.model.QuizScopeSource;
import com.example.backend.knowledge.study.domain.model.QuizScopeWeight;
import com.example.backend.knowledge.study.domain.repository.QuizScopeWeightRepository;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Repository;

/**
 * 基于 MyBatis 的学习画像出题范围权重仓储实现。
 */
@Repository
public class MyBatisQuizScopeWeightRepository implements QuizScopeWeightRepository {
    private final QuizScopeWeightMapper mapper;

    public MyBatisQuizScopeWeightRepository(QuizScopeWeightMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<QuizScopeWeight> findByProfileAndSource(String profileCode, QuizScopeSource scopeSource) {
        if (profileCode == null || profileCode.isBlank()) {
            return List.of();
        }
        QuizScopeSource effectiveSource = scopeSource == null ? QuizScopeSource.PROFILE : scopeSource;
        return mapper.findByProfileAndSource(profileCode.trim(), effectiveSource.name()).stream()
                .map(this::toDomain)
                .toList();
    }

    @Override
    public void initializeMissing(String profileCode, QuizScopeSource scopeSource, Collection<String> topicNames) {
        List<String> normalized = normalizeTopics(topicNames);
        if (profileCode == null || profileCode.isBlank() || normalized.isEmpty()) {
            return;
        }
        QuizScopeSource effectiveSource = scopeSource == null ? QuizScopeSource.PROFILE : scopeSource;
        mapper.insertMissingBatch(profileCode.trim(), effectiveSource.name(), normalized);
    }

    @Override
    public void incrementWeight(String profileCode, QuizScopeSource scopeSource, String topicName, LocalDateTime drawnAt) {
        if (profileCode == null || profileCode.isBlank() || topicName == null || topicName.isBlank()) {
            return;
        }
        QuizScopeSource effectiveSource = scopeSource == null ? QuizScopeSource.PROFILE : scopeSource;
        LocalDateTime effectiveTime = drawnAt == null ? LocalDateTime.now() : drawnAt;
        mapper.incrementWeight(profileCode.trim(), effectiveSource.name(), topicName.trim(), effectiveTime);
    }

    @Override
    public void resetWeights(String profileCode, QuizScopeSource scopeSource) {
        if (profileCode == null || profileCode.isBlank()) {
            return;
        }
        QuizScopeSource effectiveSource = scopeSource == null ? QuizScopeSource.PROFILE : scopeSource;
        mapper.resetWeights(profileCode.trim(), effectiveSource.name());
    }

    @Override
    public void deleteRemovedTopics(String profileCode, QuizScopeSource scopeSource, Collection<String> activeTopics) {
        if (profileCode == null || profileCode.isBlank()) {
            return;
        }
        QuizScopeSource effectiveSource = scopeSource == null ? QuizScopeSource.PROFILE : scopeSource;
        List<String> normalized = normalizeTopics(activeTopics);
        if (normalized.isEmpty()) {
            mapper.deleteByProfileAndSource(profileCode.trim(), effectiveSource.name());
            return;
        }
        mapper.deleteRemovedTopics(profileCode.trim(), effectiveSource.name(), normalized);
    }

    @Override
    public void deleteByProfileCode(String profileCode) {
        if (profileCode == null || profileCode.isBlank()) {
            return;
        }
        mapper.deleteByProfileCode(profileCode.trim());
    }

    private QuizScopeWeight toDomain(QuizScopeWeightRow row) {
        int weight = row.getWeight() == null ? InverseWeightRandomSelector.INITIAL_WEIGHT
                : Math.max(InverseWeightRandomSelector.INITIAL_WEIGHT, row.getWeight());
        int drawCount = row.getDrawCount() == null ? 0 : Math.max(0, row.getDrawCount());
        return new QuizScopeWeight(
                row.getProfileCode(),
                QuizScopeSource.fromValue(row.getScopeSource()),
                row.getTopicName(),
                weight,
                drawCount,
                row.getLastDrawnAt());
    }

    private static List<String> normalizeTopics(Collection<String> topicNames) {
        if (topicNames == null || topicNames.isEmpty()) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String topic : topicNames) {
            if (topic != null && !topic.isBlank()) {
                unique.add(topic.trim());
            }
        }
        return List.copyOf(new ArrayList<>(unique));
    }
}