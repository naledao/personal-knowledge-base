package com.example.backend.jianguoyun.infrastructure.executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException.ErrorCode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** 数据库备份串行线程池单元测试。 */
class SerialBackupTaskExecutorTests {

    @Test
    void tasksRunOneAtATimeInSubmitOrder() throws Exception {
        SerialBackupTaskExecutor executor = new SerialBackupTaskExecutor(5);
        try {
            AtomicInteger running = new AtomicInteger();
            AtomicInteger maxRunning = new AtomicInteger();
            List<Integer> order = Collections.synchronizedList(new ArrayList<>());
            CountDownLatch done = new CountDownLatch(4);
            for (int i = 0; i < 4; i++) {
                final int id = i;
                executor.execute(() -> {
                    maxRunning.accumulateAndGet(running.incrementAndGet(), Math::max);
                    try {
                        Thread.sleep(30);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    }
                    order.add(id);
                    running.decrementAndGet();
                    done.countDown();
                });
            }
            assertTrue(done.await(5, TimeUnit.SECONDS));
            // 同一时刻最多只有一个任务在运行，且按提交顺序完成
            assertEquals(1, maxRunning.get());
            assertEquals(List.of(0, 1, 2, 3), order);
        } finally {
            executor.destroy();
        }
    }

    @Test
    void executeReturnsImmediatelyAndRejectsWhenQueueIsFull() throws Exception {
        SerialBackupTaskExecutor executor = new SerialBackupTaskExecutor(1);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            executor.execute(() -> {
                started.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));
            // 第一个任务仍在执行时 execute 已返回；第二个任务进入队列，第三个任务应被拒绝
            executor.execute(() -> { });
            assertEquals(2, executor.pendingTaskCount());
            JianguoyunAuthException ex = assertThrows(JianguoyunAuthException.class, () -> executor.execute(() -> { }));
            assertEquals(ErrorCode.BACKUP_BUSY, ex.errorCode());
        } finally {
            release.countDown();
            executor.destroy();
        }
    }

    @Test
    void shutdownWaitCoversHybridSyncReadTimeout() {
        assertTrue(SerialBackupTaskExecutor.SHUTDOWN_WAIT_SECONDS >= 75);
    }

    @Test
    void idleExecutorShutsDownImmediately() {
        var executor = new SerialBackupTaskExecutor(5);
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
                java.time.Duration.ofSeconds(2), executor::destroy);
    }

    @Test
    void interruptedShutdownInterruptsRunningTaskAndPreservesInterruptStatus() throws Exception {
        var executor = new SerialBackupTaskExecutor(5);
        var started = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try {
            executor.execute(() -> {
                started.countDown();
                try {
                    release.await();
                } catch (InterruptedException ex) {
                    interrupted.countDown();
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(started.await(2, TimeUnit.SECONDS));
            Thread.currentThread().interrupt();
            executor.destroy();
            assertTrue(Thread.interrupted());
            assertTrue(interrupted.await(2, TimeUnit.SECONDS));
        } finally {
            Thread.interrupted();
            release.countDown();
            executor.destroy();
        }
    }
}