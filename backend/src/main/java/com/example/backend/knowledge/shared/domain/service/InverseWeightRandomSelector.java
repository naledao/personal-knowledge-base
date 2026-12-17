package com.example.backend.knowledge.shared.domain.service;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import org.springframework.stereotype.Service;

/**
 * 通用反比加权随机抽选领域服务（方案 B：相对平方反比）。
 * 所有候选项初始权重统一为 1，每抽中一次权重加 1；
 * 抽样得分 score = 1 / (1 + min(weight - minWeight, MAX_DELTA))^2，权重越小抽中概率越大。
 */
@Service
public class InverseWeightRandomSelector {
    /** 所有候选项的统一初始权重值。 */
    public static final int INITIAL_WEIGHT = 1;
    /** 相对权重差值封顶上限，防止极端倾斜或数值下溢。 */
    public static final int MAX_DELTA = 10;

    private final SecureRandom secureRandom = new SecureRandom();

    /** 带权重的候选项值对象。 */
    public record WeightedEntry<T>(T value, int weight) {
        public WeightedEntry {
            if (value == null) {
                throw new IllegalArgumentException("候选项值不能为空");
            }
            if (weight < INITIAL_WEIGHT) {
                throw new IllegalArgumentException("候选项权重必须大于等于 " + INITIAL_WEIGHT);
            }
        }
    }

    /** 加权抽选结果值对象。 */
    public record WeightedSelection<T>(T value, int weight, double probability, int candidateCount) { }

    /** 计算单个候选项的相对平方反比抽样得分（方案 B）。 */
    public static double scoreOf(int weight, int minWeight) {
        int effectiveWeight = Math.max(INITIAL_WEIGHT, weight);
        int effectiveMin = Math.max(INITIAL_WEIGHT, Math.min(minWeight, effectiveWeight));
        int delta = Math.min(effectiveWeight - effectiveMin, MAX_DELTA);
        double base = 1.0d + delta;
        return 1.0d / (base * base);
    }

    /** 计算全部候选项的理论抽中概率列表（与输入顺序一一对应）。 */
    public <T> List<Double> evaluateProbabilities(List<WeightedEntry<T>> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        int minWeight = findMinWeight(candidates);
        double[] scores = new double[candidates.size()];
        double totalScore = 0.0d;
        for (int i = 0; i < candidates.size(); i++) {
            double score = scoreOf(candidates.get(i).weight(), minWeight);
            scores[i] = score;
            totalScore += score;
        }
        List<Double> probabilities = new ArrayList<>(candidates.size());
        for (double score : scores) {
            probabilities.add(score / totalScore);
        }
        return List.copyOf(probabilities);
    }

    /** 按方案 B 执行加权轮盘赌随机抽选。 */
    public <T> WeightedSelection<T> draw(List<WeightedEntry<T>> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            throw new IllegalStateException("候选项列表为空，无法执行加权随机抽选");
        }
        int minWeight = findMinWeight(candidates);
        double[] scores = new double[candidates.size()];
        double totalScore = 0.0d;
        for (int i = 0; i < candidates.size(); i++) {
            double score = scoreOf(candidates.get(i).weight(), minWeight);
            scores[i] = score;
            totalScore += score;
        }
        // 混合高精度纳秒时间戳与安全随机数，避免高频连续调用发生种子碰撞
        long seed = System.nanoTime() ^ secureRandom.nextLong();
        double target = new SplittableRandom(seed).nextDouble() * totalScore;
        double cumulative = 0.0d;
        for (int i = 0; i < candidates.size(); i++) {
            cumulative += scores[i];
            if (cumulative > target) {
                WeightedEntry<T> picked = candidates.get(i);
                return new WeightedSelection<>(picked.value(), picked.weight(), scores[i] / totalScore, candidates.size());
            }
        }
        int lastIndex = candidates.size() - 1;
        WeightedEntry<T> last = candidates.get(lastIndex);
        return new WeightedSelection<>(last.value(), last.weight(), scores[lastIndex] / totalScore, candidates.size());
    }

    private static <T> int findMinWeight(List<WeightedEntry<T>> candidates) {
        int minWeight = Integer.MAX_VALUE;
        for (WeightedEntry<T> entry : candidates) {
            if (entry.weight() < minWeight) {
                minWeight = entry.weight();
            }
        }
        return minWeight;
    }
}