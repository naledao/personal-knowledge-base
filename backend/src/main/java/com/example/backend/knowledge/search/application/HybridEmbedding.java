package com.example.backend.knowledge.search.application;

import java.util.List;

public interface HybridEmbedding {
    List<Double> query(String text);
    List<Double> document(String text);
    String contentHash(com.example.backend.knowledge.search.domain.model.HybridQuestion question);
}
