package com.example.backend.knowledge.study.domain.service;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import org.springframework.stereotype.Service;

/**
 * 出题范围随机抽选领域服务：使用高精度纳秒时间戳与安全随机数混合种子，确保等概率无偏抽选。
 */
@Service
public class QuizScopeDrawDomainService {
    private final SecureRandom secureRandom = new SecureRandom();

    /** 抽选结果，包含去重后的候选总数与本次命中方向。 */
    public record DrawResult(String selectedTopic, int candidateCount) { }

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
        // 结合高精度纳秒时间戳与 SecureRandom 构造独立随机源，避免高频连续调用发生时间片碰撞
        long seed = System.nanoTime() ^ secureRandom.nextLong();
        int index = new SplittableRandom(seed).nextInt(normalized.size());
        return new DrawResult(normalized.get(index), normalized.size());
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
}
