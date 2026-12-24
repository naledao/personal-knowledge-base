package com.example.backend.knowledge.search.domain.model;

import java.time.LocalDateTime;
import java.util.List;

public record HistoryImportProgress(boolean enabled, String jobId, State state, Integer total,
        int processed, int succeeded, int failed, List<Long> failedIds, int tasksAheadAtSubmit,
        LocalDateTime submittedAt, LocalDateTime startedAt, LocalDateTime finishedAt,
        LocalDateTime updatedAt, String message, Long esDocumentCount) {
    public HistoryImportProgress(boolean enabled, String jobId, State state, Integer total,
            int processed, int succeeded, int failed, List<Long> failedIds, int tasksAheadAtSubmit,
            LocalDateTime submittedAt, LocalDateTime startedAt, LocalDateTime finishedAt,
            LocalDateTime updatedAt, String message) {
        this(enabled, jobId, state, total, processed, succeeded, failed, failedIds, tasksAheadAtSubmit,
                submittedAt, startedAt, finishedAt, updatedAt, message, null);
    }

    public HistoryImportProgress withEsDocumentCount(Long count) {
        return new HistoryImportProgress(enabled, jobId, state, total, processed, succeeded, failed,
                failedIds, tasksAheadAtSubmit, submittedAt, startedAt, finishedAt, updatedAt, message, count);
    }
    public enum State { IDLE, QUEUED, RUNNING, SUCCEEDED, PARTIAL, FAILED, INTERRUPTED }
    public boolean active() { return state == State.QUEUED || state == State.RUNNING; }
    public static HistoryImportProgress idle(boolean enabled) {
        return new HistoryImportProgress(enabled, null, State.IDLE, null, 0, 0, 0, List.of(), 0,
                null, null, null, null, enabled ? "尚未导入" : "混合搜索未启用");
    }
}
