package com.example.backend.knowledge.search.domain.repository;

import java.util.List;
import java.util.Map;

public interface EsSyncRecordRepository {
    enum Operation { ADD, UPDATE, DELETE }
    record Pending(long id, long questionId) {}
    void insert(Map<Long, Operation> operations);
    List<Pending> findPending();
    void complete(long questionId, long maxRecordId);
    void fail(long questionId, long maxRecordId, String error);
}