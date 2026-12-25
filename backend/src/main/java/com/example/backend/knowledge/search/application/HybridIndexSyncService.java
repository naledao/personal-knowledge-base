package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import com.example.backend.knowledge.search.domain.repository.EsSyncRecordRepository;
import com.example.backend.knowledge.search.domain.repository.EsSyncRecordRepository.Operation;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
public class HybridIndexSyncService {
    private static final Logger log = LoggerFactory.getLogger(HybridIndexSyncService.class);
    private final HybridQuestionRepository repository;
    private final HybridSearchIndex index;
    private final HybridEmbedding embedding;
    private final EsSyncRecordRepository records;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.example.backend.shared.application.Observability observations = com.example.backend.shared.application.Observability.NOOP;

    private void item(String trigger, String op, String outcome) {
        observations.count("sync_items_total", 1, "trigger", trigger, "op", op, "outcome", outcome);
    }

    public HybridIndexSyncService(HybridQuestionRepository repository, HybridSearchIndex index, HybridEmbedding embedding, EsSyncRecordRepository records) {
        this.repository = repository;
        this.index = index;
        this.embedding = embedding;
        this.records = records;
    }

    /** 独立查询 ES 题数，失败时不影响导入状态。 */
    public Long documentCount() {
        try {
            return index.count();
        } catch (RuntimeException ex) {
            log.warn("ES 题数查询失败：{}", ex.getClass().getSimpleName());
            return null;
        }
    }

    /** 先校验全部原始 ID，再按删除、新增、修改的优先级合并。 */
    public Map<Long, Operation> prepare(List<Long> added, List<Long> updated, List<Long> deleted) {
        Map<Long, Operation> operations = new LinkedHashMap<>();
        merge(operations, updated, Operation.UPDATE);
        merge(operations, added, Operation.ADD);
        merge(operations, deleted, Operation.DELETE);
        if (operations.isEmpty()) return Map.of();
        Set<Long> existing = new HashSet<>();
        repository.findByIds(new ArrayList<>(operations.keySet())).forEach(q -> existing.add(q.id()));
        List<Long> invalid = operations.entrySet().stream()
                .filter(e -> existing.contains(e.getKey()) == (e.getValue() == Operation.DELETE))
                .map(Map.Entry::getKey).toList();
        if (!invalid.isEmpty()) throw new IllegalArgumentException("题目存在状态与操作不符，ID: " + invalid);
        return Collections.unmodifiableMap(operations);
    }

    private void merge(Map<Long, Operation> operations, List<Long> ids, Operation operation) {
        if (ids == null) return;
        List<Long> invalid = ids.stream().filter(id -> id == null || id <= 0).toList();
        if (!invalid.isEmpty()) throw new IllegalArgumentException("题目 ID 必须大于 0: " + invalid);
        ids.forEach(id -> operations.put(id, operation));
    }

    public void record(Map<Long, Operation> operations) {
        if (!operations.isEmpty()) safely(() -> records.insert(operations));
    }

    private Map<Long, Long> pendingSnapshot() {
        Map<Long, Long> pending = new LinkedHashMap<>();
        safely(() -> records.findPending().forEach(r -> pending.merge(r.questionId(), r.id(), Math::max)));
        return pending;
    }

    public void markFailed(Set<Long> ids, String error) {
        if (ids.isEmpty()) return;
        Map<Long, Long> pending = pendingSnapshot();
        ids.forEach(id -> { fail(id, pending.getOrDefault(id, 0L), error); item("backup", "unknown", "failure"); });
    }

    /** 仅处理明确提交的 ID 与历史待同步记录，不扫描全部题目。 */
    public void synchronize(Set<Long> ids) {
        if (ids.isEmpty()) return;
        Map<Long, Long> pending = pendingSnapshot();
        ids.forEach(id -> pending.putIfAbsent(id, 0L));
        synchronizeSnapshot(pending);
    }

    /** 手动历史导入复用全量正文，并处理已不存在的历史待同步题目。 */
    public void importHistory() {
        importHistory(new HistoryImportProgressService.Observer() {});
    }

    public void importHistory(HistoryImportProgressService.Observer observer) {
        Map<Long, HybridQuestion> current = new LinkedHashMap<>();
        repository.findAllContent().forEach(q -> current.put(q.id(), q));
        Map<Long, Operation> operations = new LinkedHashMap<>();
        current.keySet().forEach(id -> operations.put(id, Operation.ADD));
        record(operations);
        Map<Long, Long> pending = pendingSnapshot();
        current.keySet().forEach(id -> pending.putIfAbsent(id, 0L));
        observer.total(pending.size());
        synchronizeSnapshot(pending, current, observer, "history");
    }

    private void synchronizeSnapshot(Map<Long, Long> pending) {
        synchronizeSnapshot(pending, null, new HistoryImportProgressService.Observer() {}, "backup");
    }

    private void synchronizeSnapshot(Map<Long, Long> pending, Map<Long, HybridQuestion> imported, HistoryImportProgressService.Observer observer, String trigger) {
        if (pending.isEmpty()) return;
        Map<Long, HybridQuestion> current = imported == null ? new HashMap<>() : imported;
        try {
            index.initialize();
            // 历史导入只补查首次正文快照缺失的 ID，避免并发新增题目被误删。
            List<Long> missingIds = pending.keySet().stream().filter(id -> !current.containsKey(id)).toList();
            if (!missingIds.isEmpty()) {
                repository.findByIds(missingIds).forEach(q -> current.put(q.id(), q));
            }
        } catch (RuntimeException ex) {
            pending.forEach((id, recordId) -> { fail(id, recordId, ex.toString()); observer.processed(id, false); item(trigger, "unknown", "failure"); });
            log.warn("ES 定向同步初始化失败：{}", ex.getClass().getSimpleName());
            return;
        }
        Map<Long, Long> succeeded = new LinkedHashMap<>();
        for (var entry : pending.entrySet()) {
            // 停机中断时保留未处理记录，不将其计入失败。
            if (Thread.currentThread().isInterrupted()) return;
            long id = entry.getKey();
            long recordId = entry.getValue();
            try {
                HybridQuestion raw = current.get(id);
                if (raw == null) index.delete(id);
                else {
                    HybridQuestion question = raw.plainText();
                    index.upsert(question, embedding.contentHash(question), embedding.document(question.embeddingText()));
                }
                succeeded.put(id, recordId);
                observer.processed(id, true);
            } catch (RuntimeException ex) {
                fail(id, recordId, ex.toString());
                observer.processed(id, false); item(trigger, current.containsKey(id) ? "upsert" : "delete", "failure");
                log.warn("ES 同步题目失败：{}", ex.getClass().getSimpleName());
            }
        }
        if (succeeded.isEmpty()) return;
        try {
            index.refresh();
        } catch (RuntimeException ex) {
            succeeded.forEach((id, recordId) -> { fail(id, recordId, ex.toString()); item(trigger, current.containsKey(id) ? "upsert" : "delete", "failure"); });
            observer.refreshFailed(new ArrayList<>(succeeded.keySet()));
            log.warn("ES 刷新失败", ex);
            return;
        }
        // 仅完成本次读取快照内的记录，避免误完成同步期间新提交的记录。
        succeeded.forEach((id, recordId) -> { safely(() -> records.complete(id, recordId)); item(trigger, current.containsKey(id) ? "upsert" : "delete", "success"); });
    }

    private void fail(long id, long recordId, String error) {
        String message = error == null ? "同步失败" : error.substring(0, Math.min(1000, error.length()));
        safely(() -> records.fail(id, recordId, message));
    }

    private void safely(Runnable action) {
        try { action.run(); }
        catch (RuntimeException ex) { log.warn("ES 同步记录读写失败", ex); }
    }
}