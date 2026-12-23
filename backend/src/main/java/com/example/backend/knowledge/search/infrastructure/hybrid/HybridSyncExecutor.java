package com.example.backend.knowledge.search.infrastructure.hybrid;

import com.example.backend.knowledge.search.application.HybridIndexSyncService;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
public class HybridSyncExecutor {
    private static final Logger log = LoggerFactory.getLogger(HybridSyncExecutor.class);
    private final HybridIndexSyncService service;
    // 独立串行执行，最多保留一次待同步任务，不占用备份线程池。
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1), task -> {
                Thread thread = new Thread(task, "hybrid-index-sync");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.DiscardPolicy());
    public HybridSyncExecutor(HybridIndexSyncService service) { this.service = service; }
    public void submit() {
        try {
            executor.execute(() -> {
                try { service.synchronize(); }
                catch (RuntimeException ex) { log.warn("ES 差异同步失败", ex); }
            });
        } catch (RuntimeException ex) { log.warn("ES 同步任务提交失败", ex); }
    }
    @PreDestroy
    public void close() { executor.shutdownNow(); }
}
