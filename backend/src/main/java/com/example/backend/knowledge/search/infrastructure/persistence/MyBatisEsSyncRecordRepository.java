package com.example.backend.knowledge.search.infrastructure.persistence;

import com.example.backend.knowledge.search.domain.repository.EsSyncRecordRepository;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Repository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Repository
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
public class MyBatisEsSyncRecordRepository implements EsSyncRecordRepository {
    private final EsSyncRecordMapper mapper;
    public MyBatisEsSyncRecordRepository(EsSyncRecordMapper mapper) { this.mapper = mapper; }
    public void insert(Map<Long, Operation> operations) { if (!operations.isEmpty()) mapper.insert(operations); }
    public List<Pending> findPending() { return mapper.findPending(); }
    public void complete(long questionId, long maxRecordId) { mapper.complete(questionId, maxRecordId); }
    public void fail(long questionId, long maxRecordId, String error) { mapper.fail(questionId, maxRecordId, error); }
}