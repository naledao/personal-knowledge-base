package com.example.backend.knowledge.question.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.backend.knowledge.question.application.dto.RandomWeightStats;
import com.example.backend.knowledge.question.domain.model.QuestionRandomWeight;
import com.example.backend.knowledge.question.domain.repository.KnowledgeQuestionRepository;
import com.example.backend.knowledge.topic.domain.repository.KnowledgeTopicRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 随机抽题应用服务测试：验证方案 B 加权随机抽取、权重递增、统计重置以及兼容回退处理。 */
class KnowledgeQuestionRandomTests {
    private KnowledgeQuestionRepository repository;
    private KnowledgeQuestionApplicationService service;

    @BeforeEach
    void setUp() {
        repository = mock(KnowledgeQuestionRepository.class);
        service = new KnowledgeQuestionApplicationService(repository, mock(KnowledgeTopicRepository.class));
    }

    @Test
    void returnsRandomQuestionExcludingCurrentOne() {
        when(repository.findRandomWeightCandidates(7L)).thenReturn(List.of());
        when(repository.findRandomWeightCandidates(null)).thenReturn(List.of());
        when(repository.findRandomId(7L)).thenReturn(Optional.of(9L));
        assertEquals(9L, service.random(7L).id());
        verify(repository, never()).findRandomId(isNull());
    }

    @Test
    void fallsBackToSameQuestionWhenItIsTheOnlyOne() {
        when(repository.findRandomWeightCandidates(7L)).thenReturn(List.of());
        when(repository.findRandomWeightCandidates(null)).thenReturn(List.of());
        when(repository.findRandomId(7L)).thenReturn(Optional.empty());
        when(repository.findRandomId(null)).thenReturn(Optional.of(7L));
        assertEquals(7L, service.random(7L).id());
    }

    @Test
    void throwsWhenLibraryIsEmpty() {
        when(repository.findRandomWeightCandidates(null)).thenReturn(List.of());
        when(repository.findRandomId(null)).thenReturn(Optional.empty());
        assertThrows(NoSuchElementException.class, () -> service.random(null));
    }

    @Test
    void prefersLowerWeightEntriesAndIncrementsSelectedWeight() {
        List<QuestionRandomWeight> candidates = List.of(
                new QuestionRandomWeight(10L, 1, 0),
                new QuestionRandomWeight(20L, 3, 2));
        when(repository.findRandomWeightCandidates(null)).thenReturn(candidates);

        int lowHits = 0;
        for (int i = 0; i < 1000; i++) {
            long picked = service.random(null).id();
            if (picked == 10L) {
                lowHits++;
            }
        }
        // 权重 1 vs 权重 3（得分 1.0 vs 1/9），理论概率约 90%
        assertThat(lowHits).isGreaterThan(800);
        verify(repository, org.mockito.Mockito.atLeastOnce()).incrementRandomWeight(eq(10L), any(LocalDateTime.class));
    }

    @Test
    void computesRandomWeightStatsAndResetsAllWeights() {
        when(repository.findRandomWeightCandidates(null)).thenReturn(
                List.of(
                        new QuestionRandomWeight(1L, 1, 0),
                        new QuestionRandomWeight(2L, 3, 2)),
                List.of(
                        new QuestionRandomWeight(1L, 1, 0),
                        new QuestionRandomWeight(2L, 1, 0)));

        RandomWeightStats before = service.randomWeightStats();
        assertThat(before.totalQuestions()).isEqualTo(2);
        assertThat(before.reviewedQuestions()).isEqualTo(1);
        assertThat(before.totalDraws()).isEqualTo(2);
        assertThat(before.minWeight()).isEqualTo(1);
        assertThat(before.maxWeight()).isEqualTo(3);

        RandomWeightStats after = service.resetRandomWeights();
        verify(repository).resetAllRandomWeights();
        assertThat(after.reviewedQuestions()).isEqualTo(0);
        assertThat(after.totalDraws()).isEqualTo(0);
        assertThat(after.maxWeight()).isEqualTo(1);
    }
}