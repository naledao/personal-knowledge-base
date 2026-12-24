package com.example.backend.jianguoyun.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException.ErrorCode;
import com.example.backend.jianguoyun.domain.model.JianguoyunBackupSubmission;
import com.example.backend.jianguoyun.domain.model.JianguoyunDatabaseBackupResult;
import com.example.backend.jianguoyun.infrastructure.executor.SerialBackupTaskExecutor;
import com.example.backend.knowledge.search.application.HybridIndexSyncService;
import java.time.Duration;
import java.util.*;
import com.example.backend.knowledge.search.domain.repository.EsSyncRecordRepository.Operation;
import java.util.concurrent.atomic.AtomicReference;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** 数据库备份串行编排应用服务单元测试（提交即返回，不等待执行结果）。 */
class JianguoyunSerialBackupApplicationServiceTests {
    private static final JianguoyunDatabaseBackupResult RESULT = new JianguoyunDatabaseBackupResult(
            "knowledge_interview", "backup.sql", "/remote/backup.sql", "backups/database/backup.sql",
            "https://dav.jianguoyun.com/dav/...", 6, 100L, 2048L, 201, Instant.parse("2026-12-02T00:00:00Z"));

    private final JianguoyunAuthApplicationService authService = mock(JianguoyunAuthApplicationService.class);
    private final JianguoyunDatabaseBackupApplicationService backupService =
            mock(JianguoyunDatabaseBackupApplicationService.class);
    private SerialBackupTaskExecutor executor;

    @AfterEach
    void tearDown() {
        if (executor != null) {
            executor.destroy();
        }
    }

    private JianguoyunSerialBackupApplicationService newService(int queueCapacity) {
        executor = new SerialBackupTaskExecutor(queueCapacity);
        return new JianguoyunSerialBackupApplicationService(authService, backupService, executor);
    }

    @Test
    void returnsAcceptedWithoutWaitingForBackup() {
        CountDownLatch release = new CountDownLatch(1);
        when(backupService.backupToJianguoyun()).thenAnswer(invocation -> {
            release.await(5, TimeUnit.SECONDS);
            return RESULT;
        });
        JianguoyunSerialBackupApplicationService service = newService(5);

        try {
            // 备份任务被阻塞时，提交仍应立即返回
            JianguoyunBackupSubmission submission =
                    assertTimeoutPreemptively(Duration.ofSeconds(2), () -> { return service.submitBackup(); });
            assertEquals("ACCEPTED", submission.status());
            assertEquals(0, submission.pendingTasksAhead());
        } finally {
            release.countDown();
        }
    }

    @Test
    void runsBackupInBackground() {
        when(backupService.backupToJianguoyun()).thenReturn(RESULT);

        newService(5).submitBackup();

        verify(backupService, timeout(2000)).backupToJianguoyun();
    }

    @Test
    void failsFastWhenJianguoyunNotConnected() {
        doThrow(new JianguoyunAuthException(ErrorCode.NOT_CONNECTED, "尚未连接坚果云"))
                .when(authService).requireActiveCredential();
        JianguoyunSerialBackupApplicationService service = newService(5);

        JianguoyunAuthException ex = assertThrows(JianguoyunAuthException.class, service::submitBackup);

        assertEquals(ErrorCode.NOT_CONNECTED, ex.errorCode());
        verify(backupService, never()).backupToJianguoyun();
    }

    @Test
    void backgroundFailureDoesNotPropagateToCaller() {
        when(backupService.backupToJianguoyun()).thenThrow(new IllegalStateException("boom"));

        JianguoyunBackupSubmission submission = newService(5).submitBackup();

        assertEquals("ACCEPTED", submission.status());
        verify(backupService, timeout(2000)).backupToJianguoyun();
    }

    @Test
    void rejectsWhenQueueIsFull() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(backupService.backupToJianguoyun()).thenAnswer(invocation -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            return RESULT;
        });
        JianguoyunSerialBackupApplicationService service = newService(1);

        try {
            service.submitBackup();
            assertTrue(started.await(5, TimeUnit.SECONDS));
            JianguoyunBackupSubmission queued = service.submitBackup();
            assertEquals(1, queued.pendingTasksAhead());

            JianguoyunAuthException ex = assertThrows(JianguoyunAuthException.class, service::submitBackup);
            assertEquals(ErrorCode.BACKUP_BUSY, ex.errorCode());
        } finally {
            release.countDown();
        }
    }

    @Test
    void synchronizesOnlyAfterSuccessfulBackupOnSameWorker() throws Exception {
        var sync = mock(HybridIndexSyncService.class);
        when(sync.prepare(List.of(1L), null, null)).thenReturn(Map.of(1L, Operation.ADD));
        var worker = new AtomicReference<Thread>();
        var syncWorker = new AtomicReference<Thread>();
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        when(backupService.backupToJianguoyun()).thenAnswer(invocation -> {
            worker.set(Thread.currentThread());
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            return RESULT;
        });
        org.mockito.Mockito.doAnswer(invocation -> {
            syncWorker.set(Thread.currentThread());
            return null;
        }).when(sync).synchronize(Set.of(1L));
        var service = newService(5);
        service.setHybridIndexSyncService(sync);
        try {
            assertEquals("ACCEPTED", service.submitBackup(List.of(1L), null, null).status());
            assertTrue(started.await(2, TimeUnit.SECONDS));
            verify(sync, never()).synchronize(Set.of(1L));
        } finally {
            release.countDown();
        }
        executor.destroy();
        var order = org.mockito.Mockito.inOrder(backupService, sync);
        order.verify(backupService).backupToJianguoyun();
        order.verify(sync).synchronize(Set.of(1L));
        org.junit.jupiter.api.Assertions.assertSame(worker.get(), syncWorker.get());
    }

    @Test
    void failedBackupDoesNotSynchronize() {
        var sync = mock(HybridIndexSyncService.class);
        when(sync.prepare(List.of(1L), null, null)).thenReturn(Map.of(1L, Operation.ADD));
        when(backupService.backupToJianguoyun()).thenThrow(new IllegalStateException("backup failed"));
        var service = newService(5);
        service.setHybridIndexSyncService(sync);
        assertEquals("ACCEPTED", service.submitBackup(List.of(1L), null, null).status());
        executor.destroy();
        verify(backupService).backupToJianguoyun();
        verify(sync, never()).synchronize(Set.of(1L));
    }

    @Test
    void syncFailureDoesNotPreventNextBackup() {
        var sync = mock(HybridIndexSyncService.class);
        when(sync.prepare(List.of(1L), null, null)).thenReturn(Map.of(1L, Operation.ADD));
        when(backupService.backupToJianguoyun()).thenReturn(RESULT);
        doThrow(new IllegalStateException("ES unavailable")).when(sync).synchronize(Set.of(1L));
        var service = newService(5);
        service.setHybridIndexSyncService(sync);
        assertEquals("ACCEPTED", service.submitBackup(List.of(1L), null, null).status());
        assertEquals("ACCEPTED", service.submitBackup(List.of(1L), null, null).status());
        executor.destroy();
        var order = org.mockito.Mockito.inOrder(backupService, sync);
        order.verify(backupService).backupToJianguoyun();
        order.verify(sync).synchronize(Set.of(1L));
        order.verify(backupService).backupToJianguoyun();
        order.verify(sync).synchronize(Set.of(1L));
    }

    @Test
    void hybridDisabledKeepsBackupWorkingWithoutIndexSync() {
        when(backupService.backupToJianguoyun()).thenReturn(RESULT);
        var service = newService(5);
        assertEquals("ACCEPTED", service.submitBackup(List.of(1L), null, null).status());
        executor.destroy();
        verify(backupService).backupToJianguoyun();
        // 未注入可选混合搜索服务时，仍然完整执行备份任务。
    }
    @Test
    void disconnectedBackupDoesNotSynchronize() {
        var sync = mock(HybridIndexSyncService.class);
        when(sync.prepare(List.of(1L), null, null)).thenReturn(Map.of(1L, Operation.ADD));
        doThrow(new JianguoyunAuthException(ErrorCode.NOT_CONNECTED, "尚未连接坚果云"))
                .when(authService).requireActiveCredential();
        var service = newService(5);
        service.setHybridIndexSyncService(sync);
        assertThrows(JianguoyunAuthException.class, () -> service.submitBackup(List.of(1L), null, null));
        executor.destroy();
        verify(backupService, never()).backupToJianguoyun();
        verify(sync, never()).synchronize(Set.of(1L));
    }
    @Test
    void emptyIdsOnlyBackupEvenWhenHybridEnabled() {
        var sync = mock(HybridIndexSyncService.class);
        when(sync.prepare(null, null, null)).thenReturn(Map.of());
        when(backupService.backupToJianguoyun()).thenReturn(RESULT);
        var service = newService(5);
        service.setHybridIndexSyncService(sync);
        service.submitBackup();
        executor.destroy();
        verify(backupService).backupToJianguoyun();
        verify(sync).prepare(null, null, null);
        org.mockito.Mockito.verifyNoMoreInteractions(sync);
    }

    @Test
    void recordsBeforeCredentialCheckAndRetainsFailure() {
        var sync = mock(HybridIndexSyncService.class);
        var operations = Map.of(1L, Operation.ADD);
        when(sync.prepare(List.of(1L), null, null)).thenReturn(operations);
        doThrow(new IllegalStateException("offline")).when(authService).requireActiveCredential();
        var service = newService(5);
        service.setHybridIndexSyncService(sync);
        assertThrows(IllegalStateException.class, () -> service.submitBackup(List.of(1L), null, null));
        var order = org.mockito.Mockito.inOrder(sync, authService);
        order.verify(sync).record(operations);
        order.verify(authService).requireActiveCredential();
        order.verify(sync).markFailed(Set.of(1L), "备份任务未受理：offline");
        verify(backupService, never()).backupToJianguoyun();
    }

    @Test
    void invalidIdsPreventBackupSubmission() {
        var sync = mock(HybridIndexSyncService.class);
        when(sync.prepare(List.of(0L), null, null)).thenThrow(new IllegalArgumentException("invalid"));
        var service = newService(5);
        service.setHybridIndexSyncService(sync);
        assertThrows(IllegalArgumentException.class, () -> service.submitBackup(List.of(0L), null, null));
        org.mockito.Mockito.verifyNoInteractions(authService, backupService);
    }

    @Test
    void historyImportDoesNotRequireBackupCredential() {
        var sync = mock(HybridIndexSyncService.class);
        var service = newService(5);
        service.setHybridIndexSyncService(sync);
        var progress = mock(com.example.backend.knowledge.search.domain.repository.HistoryImportProgressRepository.class);
        service.setHistoryProgress(new com.example.backend.knowledge.search.application.HistoryImportProgressService(progress));
        assertEquals("ACCEPTED", service.submitHistoryImport().status());
        executor.destroy();
        verify(sync).importHistory(org.mockito.ArgumentMatchers.any());
        org.mockito.Mockito.verifyNoInteractions(authService, backupService);
    }
}