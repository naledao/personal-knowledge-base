package com.example.backend.shared.application;

import java.util.function.Supplier;

/** 观测端口：业务仅提交固定维度及数值，不提交请求正文或凭据。 */
public interface Observability {
    Observability NOOP = new Observability() {};
    default void count(String metric, double value, String... tags) {}
    default void histogram(String metric, double value, String... tags) {}
    default void gauge(String metric, double value, String... tags) {}
    default <T> T span(String operation, Supplier<T> action) { return action.get(); }
    default Runnable propagate(Runnable action) { return action; }
    /** 统一记录任务执行耗时，结果由业务实际状态决定。 */
    default <T> T task(String task, Supplier<T> action, java.util.function.Function<T, String> status) {
        long started = System.nanoTime();
        String outcome = "failure";
        try { T result = action.get(); outcome = status.apply(result); return result; }
        finally { histogram("task_duration_ms", (System.nanoTime() - started) / 1_000_000d, "task", task, "outcome", outcome); }
    }
    default void enqueue(String task, java.util.function.Consumer<Runnable> executor, Supplier<String> action) {
        executor.accept(propagate(() -> task(task, action, result -> result)));
    }
    /** 统一记录同步调用结果及耗时。 */
    default <T> T measure(String operation, String family, String dimension, String value, Supplier<T> action) {
        long started = System.nanoTime();
        String outcome = "failure";
        try {
            T result = span(operation, action);
            outcome = "success";
            return result;
        } finally {
            count(family + ("es".equals(family) ? "_ops_total" : "_total"), 1, dimension, value, "outcome", outcome);
            histogram(family + "_duration_ms", (System.nanoTime() - started) / 1_000_000d, dimension, value, "outcome", outcome);
        }
    }
}
