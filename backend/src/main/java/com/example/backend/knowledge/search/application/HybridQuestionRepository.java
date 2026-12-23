package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import com.example.backend.knowledge.search.domain.model.HybridSearchFilter;
import java.util.List;

public interface HybridQuestionRepository {
    List<HybridQuestion> findAllContent();
    List<Long> findEligibleIds(HybridSearchFilter filter);
    List<Long> searchNaturalLanguage(String query, HybridSearchFilter filter, int limit);
}
