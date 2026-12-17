package com.example.backend.knowledge.study.domain.service;

import com.example.backend.knowledge.shared.domain.service.InverseWeightRandomSelector;
import com.example.backend.knowledge.shared.domain.service.InverseWeightRandomSelector.WeightedEntry;
import com.example.backend.knowledge.shared.domain.service.InverseWeightRandomSelector.WeightedSelection;
import com.example.backend.knowledge.study.domain.model.QuizScopeWeight;
import com.example.backend.knowledge.study.domain.model.WeightedTopicCandidate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 出题范围随机抽选领域服务：支持等权抽选与基于方案 B（相对平方反比）的加权随机抽选。
 */
@Service
public class QuizScopeDrawDomainService {
    private final InverseWeightRandomSelector selector;

    /** 兼容直接实例化单元测试的无参构造器。 */
    public QuizScopeDrawDomainService() {
        this(new InverseWeightRandomSelector());
    }

    @Autowired
    public QuizScopeDrawDomainService(InverseWeightRandomSelector selector) {
        this.selector = selector == null ? new InverseWeightRandomSelector() : selector;
    }

    /** 基础抽选结果，包含去重后的候选总数与本次命中方向。 */
    public record DrawResult(String selectedTopic, int candidateCount) { }

    /** 加权抽选结果，包含本次命中方向、抽中前权重、当次理论抽中概率与候选总数。 */
    public record WeightedDrawResult(
            String selectedTopic,
            int previousWeight,
            double drawProbability,
            int candidateCount) { }

    /**
     * 从候选方向列表中去重保序并等概率随机抽取一个方向。
     *
     * @param candidates 候选方向列表
     * @return 抽选结果
     */
    public DrawResult draw(List<String> candidates) {
        List<String> normalized = normalizeCandidates(candidates);
        if (normalized.isEmpty()) {
            throw new IllegalStateException("当前出题范围为空，无法抽选考察方向");
        }
        List<WeightedEntry<String>> entries = normalized.stream()
                .map(topic -> new WeightedEntry<>(topic, InverseWeightRandomSelector.INITIAL_WEIGHT))
                .toList();
        WeightedSelection<String> picked = selector.draw(entries);
        return new DrawResult(picked.value(), picked.candidateCount());
    }

    /**
     * 按方案 B（相对平方反比）从带权重的出题范围候选中随机抽选一个方向，权重越小抽中概率越大。
     *
     * @param weightedCandidates 带权重候选项列表
     * @return 加权抽选结果
     */
    public WeightedDrawResult drawWeighted(List<QuizScopeWeight> weightedCandidates) {
        List<QuizScopeWeight> normalized = deduplicateWeights(weightedCandidates);
        if (normalized.isEmpty()) {
            throw new IllegalStateException("当前出题范围为空，无法抽选考察方向");
        }
        List<WeightedEntry<QuizScopeWeight>> entries = normalized.stream()
                .map(item -> new WeightedEntry<>(item, item.weight()))
                .toList();
        WeightedSelection<QuizScopeWeight> picked = selector.draw(entries);
        return new WeightedDrawResult(
                picked.value().topicName(),
                picked.weight(),
                picked.probability(),
                picked.candidateCount());
    }

    /**
     * 计算全部带权重候选项的实时理论抽中概率，供抽选逻辑与前端/MCP 展示共享同一公式。
     *
     * @param weightedCandidates 带权重候选项列表
     * @return 包含实时抽中概率的候选视图列表
     */
    public List<WeightedTopicCandidate> evaluateProbabilities(List<QuizScopeWeight> weightedCandidates) {
        List<QuizScopeWeight> normalized = deduplicateWeights(weightedCandidates);
        if (normalized.isEmpty()) {
            return List.of();
        }
        List<WeightedEntry<QuizScopeWeight>> entries = normalized.stream()
                .map(item -> new WeightedEntry<>(item, item.weight()))
                .toList();
        List<Double> probabilities = selector.evaluateProbabilities(entries);
        List<WeightedTopicCandidate> result = new ArrayList<>(normalized.size());
        for (int i = 0; i < normalized.size(); i++) {
            QuizScopeWeight item = normalized.get(i);
            result.add(new WeightedTopicCandidate(
                    item.topicName(),
                    item.weight(),
                    item.drawCount(),
                    probabilities.get(i),
                    item.lastDrawnAt()));
        }
        return List.copyOf(result);
    }

    /** 对候选列表做去重保序并过滤空白项。 */
    public List<String> normalizeCandidates(List<String> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        Set<String> deduplicated = new LinkedHashSet<>();
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                deduplicated.add(candidate.trim());
            }
        }
        return List.copyOf(new ArrayList<>(deduplicated));
    }

    private List<QuizScopeWeight> deduplicateWeights(List<QuizScopeWeight> weightedCandidates) {
        if (weightedCandidates == null || weightedCandidates.isEmpty()) {
            return List.of();
        }
        Map<String, QuizScopeWeight> unique = new LinkedHashMap<>();
        for (QuizScopeWeight item : weightedCandidates) {
            if (item != null && !item.topicName().isBlank()) {
                unique.putIfAbsent(item.topicName(), item);
            }
        }
        return List.copyOf(unique.values());
    }
}