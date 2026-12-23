package com.example.backend.knowledge.search.infrastructure.persistence;

import com.example.backend.knowledge.search.application.HybridQuestionRepository;
import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import com.example.backend.knowledge.search.domain.model.HybridSearchFilter;
import java.util.List;
import java.util.ArrayList;
import org.springframework.stereotype.Repository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Repository
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
public class MyBatisHybridQuestionRepository implements HybridQuestionRepository {
    private final HybridQuestionMapper mapper;
    public MyBatisHybridQuestionRepository(HybridQuestionMapper mapper) { this.mapper = mapper; }
    public List<HybridQuestion> findAllContent() { return mapper.findAllContent(); }
    private static final int BATCH_SIZE = 500;

    /** 分片查询，避免生成过大的 IN 语句。 */
    public List<HybridQuestion> findByIds(List<Long> ids) {
        List<HybridQuestion> result = new ArrayList<>();
        for (int start = 0; start < ids.size(); start += BATCH_SIZE) {
            result.addAll(mapper.findByIds(ids.subList(start, Math.min(start + BATCH_SIZE, ids.size()))));
        }
        return result;
    }
    public List<Long> findEligibleIds(HybridSearchFilter filter) { return mapper.findEligibleIds(filter); }
    public List<Long> searchNaturalLanguage(String query, HybridSearchFilter filter, int limit) {
        return mapper.searchNaturalLanguage(query, filter, limit);
    }
}
