package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import com.example.backend.knowledge.search.domain.repository.EsSyncRecordRepository;
import com.example.backend.knowledge.search.domain.repository.EsSyncRecordRepository.Operation;
import com.example.backend.knowledge.search.domain.repository.EsSyncRecordRepository.Pending;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HybridIndexSyncServiceTests {
    private final HybridQuestionRepository repository = mock(HybridQuestionRepository.class);
    private final HybridSearchIndex index = mock(HybridSearchIndex.class);
    private final HybridEmbedding embedding = mock(HybridEmbedding.class);
    private final EsSyncRecordRepository records = mock(EsSyncRecordRepository.class);
    private final HybridIndexSyncService service = new HybridIndexSyncService(repository, index, embedding, records);
    private final HybridQuestion question = new HybridQuestion(1, "title", "summary", "answer");

    @Test void validatesAndDeduplicatesOperations() {
        when(repository.findByIds(anyList())).thenReturn(List.of(question));
        assertEquals(Map.of(1L, Operation.ADD, 2L, Operation.DELETE),
                service.prepare(List.of(1L, 2L), List.of(1L, 1L), List.of(2L)));
        assertThrows(IllegalArgumentException.class, () -> service.prepare(List.of(0L), null, null));
        assertThrows(IllegalArgumentException.class, () -> service.prepare(Arrays.asList((Long)null), null, null));
        assertThrows(IllegalArgumentException.class, () -> service.prepare(List.of(2L), null, null));
        assertThrows(IllegalArgumentException.class, () -> service.prepare(null, null, List.of(1L)));
        verifyNoInteractions(records, index);
    }

    @Test void emptyRequestDoesNotReadOrSynchronize() {
        assertTrue(service.prepare(null, List.of(), null).isEmpty());
        service.record(Map.of());
        service.synchronize(Set.of());
        verifyNoInteractions(repository, index, records, embedding);
    }

    @Test void recordsPendingAndSynchronizesOnlyRequestedAndHistoricalIds() {
        service.record(Map.of(1L, Operation.ADD));
        verify(records).insert(Map.of(1L, Operation.ADD));
        when(records.findPending()).thenReturn(List.of(new Pending(3, 1), new Pending(5, 1), new Pending(6, 2)));
        when(repository.findByIds(anyList())).thenReturn(List.of(question));
        when(embedding.contentHash(question.plainText())).thenReturn("hash");
        when(embedding.document(question.plainText().embeddingText())).thenReturn(List.of(1.0));
        service.synchronize(Set.of(1L));
        verify(repository).findByIds(List.of(1L, 2L));
        verify(repository, never()).findAllContent();
        verify(index).upsert(question.plainText(), "hash", List.of(1.0));
        verify(index).delete(2L);
        verify(index).refresh();
        verify(records).complete(1L, 5L);
        verify(records).complete(2L, 6L);
    }

    @Test void singleFailureDoesNotBlockOtherIdsAndErrorIsTruncated() {
        when(records.findPending()).thenReturn(List.of(new Pending(3, 1), new Pending(4, 2)));
        doThrow(new IllegalStateException("x".repeat(1500))).when(index).delete(1L);
        service.synchronize(Set.of(1L, 2L));
        verify(records).fail(eq(1L), eq(3L), argThat(s -> s.length() == 1000));
        verify(records, never()).complete(eq(1L), anyLong());
        verify(records).complete(2L, 4L);
    }

    @Test void unavailableIndexKeepsPending() {
        when(records.findPending()).thenReturn(List.of(new Pending(3, 1)));
        doThrow(new IllegalStateException("offline")).when(index).initialize();
        service.synchronize(Set.of(1L));
        verify(records).fail(eq(1L), eq(3L), contains("offline"));
        verify(records, never()).complete(anyLong(), anyLong());
        verifyNoInteractions(repository);
    }

    @Test void refreshFailureKeepsPending() {
        when(records.findPending()).thenReturn(List.of(new Pending(3, 1)));
        doThrow(new IllegalStateException("refresh")).when(index).refresh();
        service.synchronize(Set.of(1L));
        verify(records).fail(eq(1L), eq(3L), contains("refresh"));
        verify(records, never()).complete(anyLong(), anyLong());
    }

    @Test void recordStorageFailureDoesNotBlockExplicitSync() {
        doThrow(new IllegalStateException()).when(records).insert(anyMap());
        when(records.findPending()).thenThrow(new IllegalStateException());
        doThrow(new IllegalStateException()).when(records).complete(anyLong(), anyLong());
        assertDoesNotThrow(() -> service.record(Map.of(1L, Operation.DELETE)));
        assertDoesNotThrow(() -> service.synchronize(Set.of(1L)));
        verify(index).delete(1L);
        verify(index).refresh();
    }

    @Test void manualImportReadsHistoricalQuestions() {
        when(repository.findAllContent()).thenReturn(List.of(question));
        when(records.findPending()).thenReturn(List.of(new Pending(7, 1), new Pending(8, 2)));
        service.importHistory();
        verify(records).insert(Map.of(1L, Operation.ADD));
        verify(index).upsert(eq(question.plainText()), any(), anyList());
        verify(repository).findAllContent();
        verify(repository, never()).findByIds(anyList());
        verify(index).delete(2L);
        verify(records).complete(1L, 7L);
        verify(records).complete(2L, 8L);
    }

    @Test void manualImportProcessesPendingDeletesInEmptyDatabase() {
        when(repository.findAllContent()).thenReturn(List.of());
        when(records.findPending()).thenReturn(List.of(new Pending(9, 2)));
        service.importHistory();
        verify(records, never()).insert(anyMap());
        verify(repository, never()).findByIds(anyList());
        verify(index).delete(2L);
        verify(index).refresh();
        verify(records).complete(2L, 9L);
    }
}