package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.search.domain.model.HybridSearchFilter;
import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HybridSearchServiceTests {
    private final HybridQuestionRepository repository = mock(HybridQuestionRepository.class);
    private final HybridSearchIndex index = mock(HybridSearchIndex.class);
    private final HybridEmbedding embedding = mock(HybridEmbedding.class);
    private final HybridSearchFilter filter = new HybridSearchFilter(null, null, null, null);
    private final HybridSearchService service = new HybridSearchService(repository, index, embedding);

    @Test void hybridToolRegistrationIsOptIn() {
        var runner = new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withBean(HybridSearchService.class, () -> service)
                .withBean(com.example.backend.knowledge.question.domain.repository.KnowledgeQuestionRepository.class,
                        () -> mock(com.example.backend.knowledge.question.domain.repository.KnowledgeQuestionRepository.class))
                .withBean(KnowledgeSearchService.class, () -> mock(KnowledgeSearchService.class))
                .withUserConfiguration(com.example.backend.knowledge.search.interfaces.mcp.HybridSearchTools.class,
                        com.example.backend.knowledge.search.interfaces.mcp.KnowledgeSearchTools.class);
        runner.run(context -> {
            assertTrue(context.getBeansOfType(com.example.backend.knowledge.search.interfaces.mcp.HybridSearchTools.class).isEmpty());
            assertEquals(1, context.getBeansOfType(com.example.backend.knowledge.search.interfaces.mcp.KnowledgeSearchTools.class).size());
        });
        runner.withPropertyValues("search.hybrid.enabled=true").run(context -> {
            assertEquals(1, context.getBeansOfType(com.example.backend.knowledge.search.interfaces.mcp.HybridSearchTools.class).size());
            assertEquals(1, context.getBeansOfType(com.example.backend.knowledge.search.interfaces.mcp.KnowledgeSearchTools.class).size());
        });
    }

    @Test void hybridFusionRespectsLimit() {
        var ids = List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L);
        var vector = List.of(1.0);
        when(repository.findEligibleIds(filter)).thenReturn(ids);
        when(index.keyword("query", ids)).thenReturn(ids);
        when(embedding.query("query")).thenReturn(vector);
        when(index.semantic(vector, ids)).thenReturn(List.of(2L, 1L));
        assertEquals(new HybridSearchService.Result("hybrid", List.of(1L, 2L)), service.search("query", filter, 2));
        assertEquals(6, service.search("query", filter, null).questionIds().size());
        assertEquals(6, service.search("query", filter, 100).questionIds().size());
    }

    @Test void semanticFailureRetainsKeywordResults() {
        var ids = List.of(1L, 2L);
        var vector = List.of(1.0);
        when(repository.findEligibleIds(filter)).thenReturn(ids);
        when(index.keyword("query", ids)).thenReturn(ids);
        when(embedding.query("query")).thenReturn(vector);
        when(index.semantic(vector, ids)).thenThrow(new IllegalStateException());
        assertEquals(new HybridSearchService.Result("keyword_only", ids), service.search("query", filter, null));
        verify(repository, never()).searchNaturalLanguage(anyString(), any(), anyInt());
    }

    @Test void validatesQueryAndLimitBoundaries() {
        assertThrows(IllegalArgumentException.class, () -> service.search("", filter, 1));
        assertThrows(IllegalArgumentException.class, () -> service.search("   ", filter, 1));
        assertThrows(IllegalArgumentException.class, () -> service.search("a".repeat(501), filter, 1));
        assertThrows(IllegalArgumentException.class, () -> service.search("query", filter, 0));
        assertThrows(IllegalArgumentException.class, () -> service.search("query", filter, -1));
        verifyNoInteractions(repository, index, embedding);
        when(repository.findEligibleIds(filter)).thenReturn(List.of());
        assertDoesNotThrow(() -> service.search("a".repeat(500), filter, 1));
    }

    @Test void unchangedSyncDoesNotRefresh() {
        var question = new HybridQuestion(1, "title", "summary", "answer");
        when(repository.findAllContent()).thenReturn(List.of(question));
        when(index.hashes()).thenReturn(Map.of(1L, "same"));
        when(embedding.contentHash(question.plainText())).thenReturn("same");
        new HybridIndexSyncService(repository, index, embedding).synchronize();
        verify(index, never()).refresh();
        verify(index, never()).upsert(any(), anyString(), anyList());
    }

    @Test void rrfPrioritizesSharedHits() {
        assertEquals(List.of(2L, 1L, 3L), HybridSearchService.fuse(List.of(1L, 2L), List.of(3L, 2L)));
    }
    @Test void ollamaFailureUsesKeyword() {
        var ids = List.of(1L, 2L);
        when(repository.findEligibleIds(filter)).thenReturn(ids);
        when(index.keyword("query", ids)).thenReturn(ids);
        when(embedding.query("query")).thenThrow(new IllegalStateException());
        assertEquals(new HybridSearchService.Result("keyword_only", List.of(1L)), service.search("query", filter, 1));
        verify(embedding).query("query");
        verifyNoMoreInteractions(embedding);
        verify(index, never()).semantic(anyList(), anyList());
    }
    @Test void esFailureUsesMysqlAndExcludesDeleted() {
        var ids = List.of(1L, 2L);
        when(repository.findEligibleIds(filter)).thenReturn(ids, List.of(2L));
        when(index.keyword("query", ids)).thenThrow(new IllegalStateException());
        when(repository.searchNaturalLanguage("query", filter, 30)).thenReturn(ids);
        assertEquals(new HybridSearchService.Result("mysql_fallback", List.of(2L)), service.search("query", filter, null));
    }
    @Test void syncOnlyWritesChangedAndDeletesMissing() {
        var first = new HybridQuestion(1, "first", "summary", "answer");
        var second = new HybridQuestion(2, "second", "summary", "answer");
        when(repository.findAllContent()).thenReturn(List.of(first, second));
        when(index.hashes()).thenReturn(Map.of(1L, "same", 3L, "old"));
        when(embedding.contentHash(first.plainText())).thenReturn("same");
        when(embedding.contentHash(second.plainText())).thenReturn("new");
        when(embedding.document(second.plainText().embeddingText())).thenReturn(List.of(1.0));
        new HybridIndexSyncService(repository, index, embedding).synchronize();
        verify(index).initialize();
        verify(index).upsert(second.plainText(), "new", List.of(1.0));
        verify(index).delete(3L);
        verify(index, times(1)).refresh();
        verify(embedding, never()).document(first.plainText().embeddingText());
    }
    @Test void hashIncludesAnswerAndEmbeddingConfiguration() {
        var q = new HybridQuestion(1, "title", "summary", "answer");
        var changed = new HybridQuestion(1, "title", "summary", "changed");
        assertEquals(q.embeddingText(), changed.embeddingText());
        assertNotEquals(q.contentHash("m", 768, "q", "d"), changed.contentHash("m", 768, "q", "d"));
        assertNotEquals(q.contentHash("m", 768, "q", "d"), q.contentHash("m", 768, "q", "other"));
    }
    @Test void extractsHtmlBeforeEmbedding() {
        var q = new HybridQuestion(1, "<p>title</p>", "<p>summary</p>", null).plainText();
        assertEquals("title\nsummary", q.embeddingText());
        assertEquals("", q.answer());
    }
}
