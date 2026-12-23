package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import java.util.List;
import java.util.Map;

public interface HybridSearchIndex {
    void initialize();
    Map<Long, String> hashes();
    void upsert(HybridQuestion question, String hash, List<Double> vector);
    void delete(long id);
    void refresh();
    List<Long> keyword(String query, List<Long> ids);
    List<Long> semantic(List<Double> vector, List<Long> ids);
}
