package com.example.backend.knowledge.search.infrastructure.persistence;

import com.example.backend.knowledge.search.domain.repository.EsSyncRecordRepository;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import org.springframework.stereotype.Repository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Repository
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
public class MyBatisEsSyncRecordRepository implements EsSyncRecordRepository {
    private final EsSyncRecordMapper mapper;
    public MyBatisEsSyncRecordRepository(EsSyncRecordMapper mapper) { this.mapper = mapper; }
    private static final int BATCH_SIZE = 500;

    /** 分片写入，限制单条 INSERT 的 VALUES 数量。 */
    public void insert(Map<Long, Operation> operations) {
        Map<Long, Operation> batch = new LinkedHashMap<>();
        operations.forEach((id, operation) -> {
            batch.put(id, operation);
            if (batch.size() == BATCH_SIZE) {
                mapper.insert(new LinkedHashMap<>(batch));
                batch.clear();
            }
        });
        if (!batch.isEmpty()) mapper.insert(batch);
    }
    public List<Pending> findPending() { return mapper.findPending(); }
    public void complete(long questionId, long maxRecordId) { mapper.complete(questionId, maxRecordId); }
    public void fail(long questionId, long maxRecordId, String error) { mapper.fail(questionId, maxRecordId, error); }
}