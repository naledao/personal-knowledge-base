package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.search.domain.model.HistoryImportProgress;
import com.example.backend.knowledge.search.domain.model.HistoryImportProgress.State;
import com.example.backend.knowledge.search.domain.repository.HistoryImportProgressRepository;
import com.example.backend.jianguoyun.domain.gateway.BackupTaskExecutor;
import com.example.backend.jianguoyun.domain.model.JianguoyunBackupSubmission;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class HistoryImportProgressService {
    private static final Logger log = LoggerFactory.getLogger(HistoryImportProgressService.class);
    private final HistoryImportProgressRepository repository;
    private String activeJobId;
    public HistoryImportProgressService(HistoryImportProgressRepository repository) { this.repository = repository; }

    // 单实例下，查询和提交共用锁，避免把刚受理的任务误判为重启遗留任务。
    public synchronized HistoryImportProgress status(boolean enabled) {
        var p = repository.find();
        if (p != null && p.active() && !Objects.equals(p.jobId(), activeJobId)) {
            var now = LocalDateTime.now();
            repository.updateActive(new HistoryImportProgress(true, p.jobId(), State.INTERRUPTED, p.total(),
                    p.processed(), p.succeeded(), p.failed(), p.failedIds(), p.tasksAheadAtSubmit(),
                    p.submittedAt(), p.startedAt(), now, now, "已中断，请重新导入"));
            p = repository.find();
        }
        if (p == null) return HistoryImportProgress.idle(enabled);
        return new HistoryImportProgress(enabled, p.jobId(), p.state(), p.total(), p.processed(), p.succeeded(),
                p.failed(), p.failedIds(), p.tasksAheadAtSubmit(), p.submittedAt(), p.startedAt(), p.finishedAt(), p.updatedAt(), p.message());
    }

    public synchronized JianguoyunBackupSubmission submit(BackupTaskExecutor executor, HybridIndexSyncService sync) {
        var previous = status(true);
        if (activeJobId != null) return new JianguoyunBackupSubmission("ALREADY_RUNNING", previous.tasksAheadAtSubmit(), Instant.now(), "已有历史导入任务进行中");
        var now = LocalDateTime.now();
        var queued = new HistoryImportProgress(true, UUID.randomUUID().toString(), State.QUEUED, null,
                0, 0, 0, List.of(), executor.pendingTaskCount(), now, null, null, now, "排队中");
        repository.save(queued);
        activeJobId = queued.jobId();
        try { observations.enqueue("history", executor::execute, () -> run(queued, sync)); }
        catch (RuntimeException ex) {
            try { repository.restore(queued.jobId(), previous.state() == State.IDLE ? null : previous); }
            finally { activeJobId = null; }
            throw ex;
        }
        return new JianguoyunBackupSubmission("ACCEPTED", queued.tasksAheadAtSubmit(), Instant.now(), "ES 历史导入任务已提交");
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.example.backend.shared.application.Observability observations = com.example.backend.shared.application.Observability.NOOP;

    private String run(HistoryImportProgress queued, HybridIndexSyncService sync) {
        var tracker = new Tracker(queued);
        tracker.write(State.RUNNING, "导入中");
        try {
            sync.importHistory(tracker);
            if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("导入线程已中断");
            var state = tracker.failed == 0 ? State.SUCCEEDED : tracker.succeeded == 0 ? State.FAILED : State.PARTIAL;
            tracker.write(state, state == State.SUCCEEDED ? "导入完成" : state == State.PARTIAL ? "部分题目导入失败" : "导入失败"); return state == State.SUCCEEDED ? "success" : state == State.PARTIAL ? "degraded" : "failure";
        } catch (RuntimeException ex) {
            log.warn("ES 历史导入失败", ex);
            tracker.write(Thread.currentThread().isInterrupted() ? State.INTERRUPTED : State.FAILED,
                    Thread.currentThread().isInterrupted() ? "已中断，请重新导入" : "导入失败：" + ex.getClass().getSimpleName()); return "failure";
        } finally {
            synchronized (this) { activeJobId = null; }
        }
    }

    public interface Observer {
        default void total(int total) {}
        default void processed(long id, boolean success) {}
        default void refreshFailed(List<Long> ids) {}
    }

    private final class Tracker implements Observer {
        private final HistoryImportProgress queued;
        private final LocalDateTime started = LocalDateTime.now();
        private Integer total;
        private int succeeded, failed;
        private final List<Long> failedIds = new ArrayList<>();
        Tracker(HistoryImportProgress queued) { this.queued = queued; }
        @Override public void total(int value) { total = value; write(State.RUNNING, "导入中"); }
        private void addFailed(long id) { if (failedIds.size() < 10) failedIds.add(id); }
        @Override public void processed(long id, boolean success) {
            if (success) succeeded++; else { failed++; addFailed(id); }
            write(State.RUNNING, "导入中");
        }
        @Override public void refreshFailed(List<Long> ids) {
            succeeded -= ids.size(); failed += ids.size(); ids.forEach(this::addFailed);
            write(State.RUNNING, "索引刷新失败");
        }
        // 累计值独立落库；单次写失败不阻断向量或 ES 导入。
        void write(State state, String message) {
            var now = LocalDateTime.now();
            try { repository.updateActive(new HistoryImportProgress(true, queued.jobId(), state, total,
                    succeeded + failed, succeeded, failed, List.copyOf(failedIds), queued.tasksAheadAtSubmit(),
                    queued.submittedAt(), started, state == State.RUNNING ? null : now, now, message)); }
            catch (RuntimeException ex) { log.warn("ES 历史导入进度写入失败", ex); }
        }
    }
}
