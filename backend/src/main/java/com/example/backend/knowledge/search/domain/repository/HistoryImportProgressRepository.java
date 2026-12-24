package com.example.backend.knowledge.search.domain.repository;

import com.example.backend.knowledge.search.domain.model.HistoryImportProgress;

public interface HistoryImportProgressRepository {
    HistoryImportProgress find();
    void save(HistoryImportProgress progress);
    void updateActive(HistoryImportProgress progress);
    void restore(String jobId, HistoryImportProgress previous);
}
