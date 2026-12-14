package com.example.backend.knowledge.study.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 验证出题范围随机抽选领域服务的边界校验、去重保序与分布均匀性。 */
class QuizScopeDrawDomainServiceTests {
    private final QuizScopeDrawDomainService service = new QuizScopeDrawDomainService();

    @Test
    void rejectsEmptyOrBlankCandidates() {
        assertThatThrownBy(() -> service.draw(null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.draw(List.of())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service.draw(java.util.Arrays.asList(" ", "\t", null)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void deduplicatesPreservingOrderAndDrawsWithinRange() {
        List<String> input = List.of(" Redis ", "MySQL", "Redis", " ", "Kafka");
        List<String> normalized = service.normalizeCandidates(input);
        assertThat(normalized).containsExactly("Redis", "MySQL", "Kafka");

        for (int i = 0; i < 30; i++) {
            QuizScopeDrawDomainService.DrawResult result = service.draw(input);
            assertThat(result.candidateCount()).isEqualTo(3);
            assertThat(result.selectedTopic()).isIn("Redis", "MySQL", "Kafka");
        }
    }

    @Test
    void drawsRoughlyUniformlyAcrossCandidates() {
        List<String> candidates = List.of("A", "B", "C", "D");
        Map<String, Integer> counts = new HashMap<>();
        int totalDraws = 2000;
        for (int i = 0; i < totalDraws; i++) {
            String picked = service.draw(candidates).selectedTopic();
            counts.merge(picked, 1, Integer::sum);
        }
        assertThat(counts.keySet()).containsExactlyInAnyOrder("A", "B", "C", "D");
        // 期望每项约 500 次，校验落在合理区间 [350, 650] 内
        for (String key : candidates) {
            assertThat(counts.get(key)).isBetween(350, 650);
        }
    }
}
