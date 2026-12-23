package com.example.backend.knowledge.search.infrastructure.persistence;

import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import com.example.backend.knowledge.search.domain.repository.EsSyncRecordRepository.Operation;
import java.util.*;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HybridRepositoryBatchTests {
    @Test void queryIdsInBatchesAndMergeResults() {
        HybridQuestionMapper mapper = mock(HybridQuestionMapper.class);
        MyBatisHybridQuestionRepository repository = new MyBatisHybridQuestionRepository(mapper);
        List<Long> ids = LongStream.rangeClosed(1, 1001).boxed().toList();
        when(mapper.findByIds(anyList())).thenAnswer(invocation -> {
            List<Long> batch = invocation.getArgument(0);
            return batch.stream().map(id -> new HybridQuestion(id, "title", "summary", "answer")).toList();
        });
        assertEquals(ids, repository.findByIds(ids).stream().map(HybridQuestion::id).toList());
        assertTrue(repository.findByIds(List.of()).isEmpty());
        var order = inOrder(mapper);
        order.verify(mapper).findByIds(ids.subList(0, 500));
        order.verify(mapper).findByIds(ids.subList(500, 1000));
        order.verify(mapper).findByIds(ids.subList(1000, 1001));
        verifyNoMoreInteractions(mapper);
    }

    @Test void insertRecordsInBatchesWithoutLosingOperations() {
        EsSyncRecordMapper mapper = mock(EsSyncRecordMapper.class);
        MyBatisEsSyncRecordRepository repository = new MyBatisEsSyncRecordRepository(mapper);
        Map<Long, Operation> operations = new LinkedHashMap<>();
        LongStream.rangeClosed(1, 1001).forEach(id -> operations.put(id, id % 2 == 0 ? Operation.DELETE : Operation.ADD));
        List<Integer> sizes = new ArrayList<>();
        Map<Long, Operation> inserted = new LinkedHashMap<>();
        doAnswer(invocation -> {
            Map<Long, Operation> batch = invocation.getArgument(0);
            sizes.add(batch.size());
            inserted.putAll(batch);
            return null;
        }).when(mapper).insert(anyMap());
        repository.insert(operations);
        repository.insert(Map.of());
        assertEquals(List.of(500, 500, 1), sizes);
        assertEquals(operations, inserted);
        verify(mapper, times(3)).insert(anyMap());
    }
}