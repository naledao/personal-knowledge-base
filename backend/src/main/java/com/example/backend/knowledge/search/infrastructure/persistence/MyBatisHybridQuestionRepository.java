package com.example.backend.knowledge.search.infrastructure.persistence;

import com.example.backend.knowledge.search.application.HybridQuestionRepository;
import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import com.example.backend.knowledge.search.domain.model.HybridSearchFilter;
import java.util.List;
import org.springframework.stereotype.Repository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

@Repository
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
public class MyBatisHybridQuestionRepository implements HybridQuestionRepository {
    private final HybridQuestionMapper mapper;
    public MyBatisHybridQuestionRepository(HybridQuestionMapper mapper) { this.mapper = mapper; }
    public List<HybridQuestion> findAllContent() { return mapper.findAllContent(); }
    public List<HybridQuestion> findByIds(List<Long> ids) { return ids.isEmpty() ? List.of() : mapper.findByIds(ids); }
    public List<Long> findEligibleIds(HybridSearchFilter filter) { return mapper.findEligibleIds(filter); }
    public List<Long> searchNaturalLanguage(String query, HybridSearchFilter filter, int limit) {
        return mapper.searchNaturalLanguage(query, filter, limit);
    }
}
