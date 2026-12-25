package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.search.domain.model.HybridSearchFilter;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HybridSearchCacheTests {
    private final HybridQuestionRepository repository = mock(HybridQuestionRepository.class);
    private final HybridSearchIndex index = mock(HybridSearchIndex.class);
    private final HybridEmbedding embedding = mock(HybridEmbedding.class);
    private final HybridSearchCache cache = mock(HybridSearchCache.class);
    private final HybridSearchFilter filter = new HybridSearchFilter(null, null, null, true);
    private final HybridSearchService service = new HybridSearchService(repository, index, embedding);
    private final List<Long> ids = List.of(1L, 2L);

    private final com.example.backend.shared.application.Observability observations = mock(com.example.backend.shared.application.Observability.class);

    HybridSearchCacheTests() {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "observations", observations);
        service.setCache(cache);
        when(repository.findEligibleIds(filter)).thenReturn(ids);
        when(index.keyword("query", ids)).thenReturn(ids);
        when(embedding.query("query")).thenReturn(List.of(1.0));
        when(index.semantic(List.of(1.0), ids)).thenReturn(ids);
    }

    @Test void subsequentWebPageUsesCachedRankingAndCurrentEligibility() {
        var result = new HybridSearchService.Result("hybrid", ids, "disabled", Map.of(1L, 100, 2L, 98));
        when(cache.get("query", filter)).thenReturn(Optional.empty(), Optional.of(result));
        assertEquals(result.questionIds(), service.searchForWeb("query", filter).questionIds());
        when(repository.findEligibleIds(filter)).thenReturn(List.of(2L));
        var filtered = service.searchForWeb("query", filter); assertEquals(List.of(2L), filtered.questionIds()); assertEquals(Map.of(2L, 98), filtered.scores());
        verify(cache).put("query", filter, result); verify(observations).count("cache_filtered_total", 1, new String[0]);
        verify(embedding).query("query");
        verify(index).keyword("query", ids);
        verify(index).semantic(List.of(1.0), ids);
        verifyNoMoreInteractions(index, embedding);
    }

    @Test void readFailureDoesNotAttemptWrite() {
        when(cache.get("query", filter)).thenThrow(new IllegalStateException("secret"));
        assertEquals(ids, service.searchForWeb("query", filter).questionIds());
        verify(cache, never()).put(anyString(), any(), any());
    }

    @Test void writeFailurePreservesResult() {
        doThrow(new IllegalStateException("secret")).when(cache).put(anyString(), any(), any());
        assertEquals(ids, service.searchForWeb("query", filter).questionIds());
    }

    @Test void degradedResultsAreNotCached() {
        when(embedding.query("query")).thenThrow(new IllegalStateException());
        assertEquals("keyword_only", service.searchForWeb("query", filter).mode());
        when(index.keyword("query", ids)).thenThrow(new IllegalStateException());
        when(repository.searchNaturalLanguage("query", filter, 30)).thenReturn(ids);
        assertEquals("mysql_fallback", service.searchForWeb("query", filter).mode());
        verify(observations).count("search_degrade_total", 1, "engine", "keyword_only", "reason", "embedding");
        verify(observations).count("search_degrade_total", 1, "engine", "mysql_fallback", "reason", "es");
        verify(cache, never()).put(anyString(), any(), any());
    }

    @Test void mcpNeverUsesCache() {
        assertEquals(ids, service.search("query", filter, 6).questionIds());
        verifyNoInteractions(cache);
    }
}
