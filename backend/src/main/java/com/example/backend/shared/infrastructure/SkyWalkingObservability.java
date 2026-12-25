package com.example.backend.shared.infrastructure;

import com.example.backend.shared.application.Observability;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.apache.skywalking.apm.toolkit.meter.*;
import org.apache.skywalking.apm.toolkit.trace.*;
import org.springframework.stereotype.Component;

/** 统一限制指标维度，未知标签拒绝采集，避免高基数及敏感数据泄漏。 */
@Component
public final class SkyWalkingObservability implements Observability {
    private static final Map<String, Set<String>> VALUES = Map.ofEntries(
            Map.entry("engine", Set.of("hybrid", "keyword_only", "mysql_fallback", "disabled", "unknown")),
            Map.entry("page", Set.of("first", "later")),
            Map.entry("result_range", Set.of("zero", "1_10", "11_30")),
            Map.entry("outcome", Set.of("success", "failure", "degraded", "skipped")),
            Map.entry("cache", Set.of("hit", "miss", "disabled", "error", "unknown")),
            Map.entry("reason", Set.of("embedding", "semantic", "es", "disabled")),
            Map.entry("op", Set.of("read", "write", "keyword", "semantic", "delete", "refresh", "count", "upsert", "unknown")),
            Map.entry("result", Set.of("hit", "miss", "success", "failure")),
            Map.entry("error_type", Set.of("none", "connection", "data", "other")),
            Map.entry("kind", Set.of("query", "document")),
            Map.entry("trigger", Set.of("backup", "history", "manual", "change")),
            Map.entry("task", Set.of("backup", "history", "database_backup", "file_upload", "sync")),
            Map.entry("channel", Set.of("mcp", "api")),
            Map.entry("tool", Set.of("other", "backup_database", "create_knowledge_category", "create_knowledge_question", "create_knowledge_tag", "create_knowledge_topic", "delete_knowledge_category", "delete_knowledge_question", "delete_knowledge_tag", "delete_knowledge_topic", "get_answer_explain_rules", "get_answer_skill", "get_knowledge_category", "get_knowledge_organize_rules", "get_knowledge_question", "get_knowledge_tag", "get_knowledge_topic", "get_quiz_scope_weights", "get_study_profile", "get_study_profile_for_edit", "import_es_history", "list_answer_skills", "list_knowledge_categories", "list_knowledge_questions", "list_knowledge_tags", "list_knowledge_topics", "list_study_profiles", "mcp_setup_cancel_draft", "mcp_setup_finish", "mcp_setup_save_step", "mcp_setup_status", "merge_knowledge_tags", "patch_study_profile", "prepare_quiz_question", "reset_quiz_scope_weights", "save_study_profile", "search_knowledge", "search_similar_questions", "set_default_study_profile", "update_knowledge_category", "update_knowledge_question", "update_knowledge_tag", "update_knowledge_topic")));
    private static final Map<String, List<String>> SCHEMA = Map.ofEntries(
            Map.entry("search_total", List.of("engine", "page", "result_range", "outcome")),
            Map.entry("search_duration_ms", List.of("engine", "cache")),
            Map.entry("search_degrade_total", List.of("engine", "reason")),
            Map.entry("cache_ops_total", List.of("op", "result", "error_type")),
            Map.entry("cache_duration_ms", List.of("op")), Map.entry("cache_filtered_total", List.of()),
            Map.entry("embedding_total", List.of("kind", "outcome")), Map.entry("embedding_duration_ms", List.of("kind", "outcome")),
            Map.entry("embedding_input_chars", List.of("kind")), Map.entry("embedding_truncate_total", List.of("kind")), Map.entry("embedding_retry_total", List.of("kind")),
            Map.entry("es_ops_total", List.of("op", "outcome")), Map.entry("es_duration_ms", List.of("op", "outcome")), Map.entry("es_hits", List.of("op")),
            Map.entry("sync_items_total", List.of("trigger", "op", "outcome")), Map.entry("task_duration_ms", List.of("task", "outcome")),
            Map.entry("task_queue_wait_ms", List.of("task", "outcome")), Map.entry("task_queue_size", List.of("task")),
            Map.entry("mcp_tool_total", List.of("tool", "outcome")), Map.entry("mcp_tool_duration_ms", List.of("tool", "outcome")), Map.entry("auth_failure_total", List.of("channel")));
    private final Map<List<String>, Counter> counters = new ConcurrentHashMap<>();
    private final Map<List<String>, Histogram> histograms = new ConcurrentHashMap<>();
    private final Map<List<String>, AtomicReference<Double>> gauges = new ConcurrentHashMap<>();
    static boolean valid(String metric, String... tags) {
        var schema = SCHEMA.get(metric);
        if (schema == null || tags.length != schema.size() * 2) return false;
        for (int i = 0; i < tags.length; i += 2) {
            if (!schema.get(i / 2).equals(tags[i]) || !VALUES.get(tags[i]).contains(tags[i+1])) return false;
        }
        return true;
    }
    /** 未登记的 MCP 工具统一归入 other，不保留原始名称或修改调用方数组。 */
    private static String[] normalize(String metric, String[] tags) {
        if (("mcp_tool_total".equals(metric) || "mcp_tool_duration_ms".equals(metric))
                && tags.length == 4 && "tool".equals(tags[0])
                && (tags[1] == null || !VALUES.get("tool").contains(tags[1]))) {
            var normalized = tags.clone();
            normalized[1] = "other";
            return normalized;
        }
        return tags;
    }
    private static List<String> key(String metric, String... tags) {
        var key = new ArrayList<String>(); key.add(metric); key.addAll(Arrays.asList(tags)); return List.copyOf(key);
    }
    @Override public void count(String metric, double value, String... tags) {
        try { recordcount(metric, value, normalize(metric, tags)); } catch (RuntimeException | LinkageError ignored) { /* 观测故障不得影响业务。 */ }
    }
    private void recordcount(String metric, double value, String... tags) {
        if (!valid(metric, tags)) return;
        counters.computeIfAbsent(key(metric, tags), k -> {
            var builder = MeterFactory.counter("pkb_" + metric).mode(Counter.Mode.RATE);
            for (int i=0; i<tags.length; i+=2) builder.tag(tags[i], tags[i+1]);
            return builder.build();
        }).increment(value);
    }
    @Override public void histogram(String metric, double value, String... tags) {
        try { recordhistogram(metric, value, normalize(metric, tags)); } catch (RuntimeException | LinkageError ignored) { /* 观测故障不得影响业务。 */ }
    }
    private void recordhistogram(String metric, double value, String... tags) {
        if (!valid(metric, tags)) return;
        histograms.computeIfAbsent(key(metric, tags), k -> {
            var builder = MeterFactory.histogram("pkb_" + metric).steps(List.of(0d, 1d, 5d, 10d, 25d, 50d, 100d, 250d, 500d, 1000d, 5000d, 30000d, 60000d));
            for (int i=0; i<tags.length; i+=2) builder.tag(tags[i], tags[i+1]);
            return builder.build();
        }).addValue(value);
    }
    @Override public void gauge(String metric, double value, String... tags) {
        try { recordgauge(metric, value, tags); } catch (RuntimeException | LinkageError ignored) { /* 观测故障不得影响业务。 */ }
    }
    private void recordgauge(String metric, double value, String... tags) {
        if (!valid(metric, tags)) return;
        gauges.computeIfAbsent(key(metric, tags), k -> {
            var ref = new AtomicReference<>(0d);
            var builder = MeterFactory.gauge("pkb_" + metric, ref::get);
            for (int i=0; i<tags.length; i+=2) builder.tag(tags[i], tags[i+1]);
            builder.build(); return ref;
        }).set(value);
    }
    @Override public <T> T span(String operation, Supplier<T> action) {
        if (!Set.of("pkb/cache/read", "pkb/cache/write", "pkb/embedding/query", "pkb/embedding/document", "pkb/es/write", "pkb/es/delete", "pkb/es/refresh", "pkb/es/count", "pkb/es/keyword", "pkb/es/semantic").contains(operation)) return action.get();
        try { Tracer.createLocalSpan(operation); } catch (RuntimeException | LinkageError ignored) { return action.get(); }
        try { return action.get(); }
        catch (RuntimeException | Error ex) { try { ActiveSpan.error(); } catch (RuntimeException | LinkageError ignored) {} throw ex; }
        finally { try { Tracer.stopSpan(); } catch (RuntimeException | LinkageError ignored) {} }
    }
    private final Map<String, java.util.concurrent.atomic.AtomicInteger> pending = new ConcurrentHashMap<>();
    private void queueChange(String task, int delta) {
        var size = pending.computeIfAbsent(task, k -> new java.util.concurrent.atomic.AtomicInteger());
        synchronized (size) { gauge("task_queue_size", size.addAndGet(delta), "task", task); }
    }
    @Override public void enqueue(String task, java.util.function.Consumer<Runnable> executor, Supplier<String> action) {
        if (!VALUES.get("task").contains(task)) { Observability.super.enqueue(task, executor, action); return; }
        long submitted = System.nanoTime();
        var started = new java.util.concurrent.atomic.AtomicBoolean();
        queueChange(task, 1);
        try {
            executor.accept(propagate(() -> {
                started.set(true);
                queueChange(task, -1);
                histogram("task_queue_wait_ms", (System.nanoTime() - submitted) / 1_000_000d, "task", task, "outcome", "success");
                task(task, action, result -> result);
            }));
        } catch (RuntimeException ex) {
            if (!started.get()) {
                queueChange(task, -1);
                histogram("task_queue_wait_ms", (System.nanoTime() - submitted) / 1_000_000d, "task", task, "outcome", "failure");
            }
            throw ex;
        }
    }
    @Override public Runnable propagate(Runnable action) { try { return RunnableWrapper.of(action); } catch (RuntimeException | LinkageError ignored) { return action; } }
}
