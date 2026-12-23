package com.example.backend.jianguoyun.infrastructure.executor;

import com.example.backend.jianguoyun.domain.gateway.BackupTaskExecutor;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException.ErrorCode;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 数据库备份及后续 ES 同步共用的自定义串行线程池（基础设施层实现）。
 * 核心线程数与最大线程数均固定为 1，配合有界队列保证备份任务按提交顺序严格串行；
 * 队列已满时直接拒绝新任务，避免备份请求无限堆积。
 * 注意：本类不暴露为 Executor 类型的 Bean，以免影响 Spring Boot 自动配置的 applicationTaskExecutor。
 */
@Component
public class SerialBackupTaskExecutor implements BackupTaskExecutor, DisposableBean {
    /** 应用关闭时等待在途任务结束的最长时间（秒），覆盖 ES 同步单次读取超时 60 秒并预留余量。 */
    static final long SHUTDOWN_WAIT_SECONDS = 75;

    private final ThreadPoolExecutor executor;

    /**
     * @param queueCapacity 等待队列容量（不含正在执行的任务），小于 1 时按 1 处理，默认 5
     */
    public SerialBackupTaskExecutor(@Value("${jianguoyun.backup.executor.queue-capacity:5}") int queueCapacity) {
        int capacity = Math.max(1, queueCapacity);
        AtomicInteger threadCounter = new AtomicInteger();
        // 自定义线程工厂：线程命名便于日志排查；使用非守护线程，保证应用关闭时在途备份能够完成
        ThreadFactory threadFactory = runnable -> {
            Thread thread = new Thread(runnable, "jianguoyun-backup-" + threadCounter.incrementAndGet());
            thread.setDaemon(false);
            return thread;
        };
        this.executor = new ThreadPoolExecutor(
                1,
                1,
                0L,
                TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(capacity),
                threadFactory,
                new ThreadPoolExecutor.AbortPolicy()
        );
    }

    @Override
    public void execute(Runnable task) {
        try {
            executor.execute(task);
        } catch (RejectedExecutionException ex) {
            // 队列已满（或线程池已关闭）时转换为领域异常，便于上层统一映射
            throw new JianguoyunAuthException(ErrorCode.BACKUP_BUSY, "已有数据库备份任务在执行且排队已满，请稍后再试，无需重复触发", ex);
        }
    }

    @Override
    public int pendingTaskCount() {
        return executor.getQueue().size() + executor.getActiveCount();
    }

    /** 应用关闭时停止接收新任务，并等待在途任务完成，超时后强制中断。 */
    @Override
    public void destroy() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(SHUTDOWN_WAIT_SECONDS, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException ex) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}