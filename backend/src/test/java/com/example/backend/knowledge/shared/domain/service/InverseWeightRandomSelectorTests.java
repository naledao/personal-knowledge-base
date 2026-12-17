package com.example.backend.knowledge.shared.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.example.backend.knowledge.shared.domain.service.InverseWeightRandomSelector.WeightedEntry;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 验证方案 B（相对平方反比）反比加权随机抽选领域服务的数学性质、平移不变性与统计分布。 */
class InverseWeightRandomSelectorTests {
    private final InverseWeightRandomSelector selector = new InverseWeightRandomSelector();

    @Test
    void computesSchemeBScoreWithRelativeDeltaAndCap() {
        assertThat(InverseWeightRandomSelector.scoreOf(1, 1)).isCloseTo(1.0d, within(1e-9));
        assertThat(InverseWeightRandomSelector.scoreOf(2, 1)).isCloseTo(0.25d, within(1e-9));
        assertThat(InverseWeightRandomSelector.scoreOf(3, 1)).isCloseTo(1.0d / 9.0d, within(1e-9));
        // 超过 MAX_DELTA=10 后封顶保护，避免极端倾斜与数值下溢
        assertThat(InverseWeightRandomSelector.scoreOf(60, 1))
                .isCloseTo(InverseWeightRandomSelector.scoreOf(11, 1), within(1e-9));
    }

    @Test
    void keepsProbabilitiesInvariantAcrossRounds() {
        List<Double> round1 = selector.evaluateProbabilities(List.of(
                new WeightedEntry<>("A", 1),
                new WeightedEntry<>("B", 2),
                new WeightedEntry<>("C", 3)));
        List<Double> round20 = selector.evaluateProbabilities(List.of(
                new WeightedEntry<>("A", 21),
                new WeightedEntry<>("B", 22),
                new WeightedEntry<>("C", 23)));
        for (int i = 0; i < round1.size(); i++) {
            assertThat(round20.get(i)).isCloseTo(round1.get(i), within(1e-9));
        }
        assertThat(round1.stream().mapToDouble(Double::doubleValue).sum()).isCloseTo(1.0d, within(1e-9));
        assertThat(round1.get(0)).isGreaterThan(round1.get(1));
        assertThat(round1.get(1)).isGreaterThan(round1.get(2));
    }

    @Test
    void favorsLowerWeightCandidateSignificantly() {
        // 权重 1 得分 1.0，权重 2 得分 0.25，理论抽中概率分别为 80% 与 20%
        List<WeightedEntry<String>> entries = List.of(
                new WeightedEntry<>("LOW", 1),
                new WeightedEntry<>("HIGH", 2));
        int lowHits = 0;
        int total = 4000;
        for (int i = 0; i < total; i++) {
            if ("LOW".equals(selector.draw(entries).value())) {
                lowHits++;
            }
        }
        double ratio = (double) lowHits / total;
        assertThat(ratio).isBetween(0.75d, 0.85d);
    }

    @Test
    void validatesBoundaries() {
        assertThatThrownBy(() -> new WeightedEntry<>("A", 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> selector.draw(List.of())).isInstanceOf(IllegalStateException.class);
    }
}