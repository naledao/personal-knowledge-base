package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.search.domain.model.HybridSearchFilter;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SmartSearchServiceTests {
    private final HybridQuestionRepository eligible = mock(HybridQuestionRepository.class);
    private final HybridSearchIndex index = mock(HybridSearchIndex.class);
    private final HybridEmbedding embedding = mock(HybridEmbedding.class);
    private final KnowledgeSearchService knowledge = mock(KnowledgeSearchService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<HybridSearchService> provider = mock(ObjectProvider.class);
    private final SmartSearchService service = new SmartSearchService(provider, knowledge);

    @ParameterizedTest
    @ValueSource(strings = {"hybrid", "keyword_only", "mysql_fallback"})
    void routesEngineAndFilters(String engine) {
        var filter = new HybridSearchFilter(null, "qa", "Redis", true);
        var ids = LongStream.rangeClosed(1, 40).boxed().toList();
        var vector = List.of(1.0);
        when(provider.getIfAvailable()).thenReturn(new HybridSearchService(eligible, index, embedding));
        when(eligible.findEligibleIds(filter)).thenReturn(ids);
        when(index.keyword("Redis", ids)).thenReturn(ids);
        when(embedding.query("Redis")).thenReturn(vector);
        when(index.semantic(vector, ids)).thenReturn(ids);
        if (engine.equals("keyword_only")) when(embedding.query("Redis")).thenThrow(new IllegalStateException());
        if (engine.equals("mysql_fallback")) {
            when(index.keyword("Redis", ids)).thenThrow(new IllegalStateException());
            when(eligible.searchNaturalLanguage("Redis", filter, 30)).thenReturn(ids);
        }
        var expected = ids.subList(0, 30);
        var scores = new java.util.HashMap<Long, Integer>();
        for (int i = 0; i < expected.size(); i++) scores.put(expected.get(i), (int) Math.round(6100.0 / (61 + i)));
        var result = new KnowledgeSearchResult("Redis", "smart", List.of("redis"), "question", 2, 8, 30, 4,
                new KnowledgeSearchResult.Counts(30, 0, 0, 30), false, List.of(), engine);
        when(knowledge.assembleSmart("Redis", expected, engine, 2, 8, scores)).thenReturn(result);
        assertEquals(engine, service.search("Redis", "qa", " Redis ", true, 2, 8).engine());
        verify(knowledge).assembleSmart("Redis", expected, engine, 2, 8, scores);
    }

    @Test void disabledFallsBackToQuestionsOnly() {
        var hit = new KnowledgeSearchResult.Hit("question", 42, "Redis", "", "", false, 1);
        var counts = new KnowledgeSearchResult.Counts(1, 0, 0, 1);
        when(knowledge.search("Redis", "keyword", "question", null, null, null, 1, 30))
                .thenReturn(new KnowledgeSearchResult("Redis", "keyword", List.of("redis"), "question", 1, 30, 1, 1, counts, false, List.of(hit)));
        var result = new KnowledgeSearchResult("Redis", "smart", List.of("redis"), "question", 1, 8, 1, 1, counts, false, List.of(hit), "disabled");
        when(knowledge.assembleSmart("Redis", List.of(42L), "disabled", 1, 8, java.util.Map.of(42L, 1))).thenReturn(result);
        assertEquals(result, service.search("Redis", null, null, null, 1, 8));
    }
}