package com.example.backend.knowledge.search.infrastructure.hybrid;

import com.example.backend.knowledge.search.application.HybridIndexSyncService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HybridSyncExecutorTests {
    @Test void fullQueueDiscardsExtraTasksWithoutThrowing() throws Exception {
        var service = mock(HybridIndexSyncService.class);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var completed = new CountDownLatch(2);
        var daemon = new AtomicBoolean();
        doAnswer(invocation -> {
            daemon.set(Thread.currentThread().isDaemon());
            started.countDown();
            try { release.await(5, TimeUnit.SECONDS); }
            finally { completed.countDown(); }
            return null;
        }).when(service).synchronize();
        var executor = new HybridSyncExecutor(service);
        try {
            executor.submit();
            assertTrue(started.await(5, TimeUnit.SECONDS));
            executor.submit();
            assertDoesNotThrow(() -> { for (int i = 0; i < 10; i++) executor.submit(); });
            release.countDown();
            assertTrue(completed.await(5, TimeUnit.SECONDS));
            assertTrue(daemon.get());
            verify(service, times(2)).synchronize();
        } finally {
            release.countDown();
            executor.close();
        }
    }

    @Test void nullPrefixesDefaultToEmptyStrings() {
        var config = new HybridSearchProperties.Ollama("http://localhost", "model", 768, null, null);
        assertEquals("", config.queryPrefix());
        assertEquals("", config.documentPrefix());
    }
}
