package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.search.domain.model.HistoryImportProgress;
import com.example.backend.knowledge.search.domain.model.HistoryImportProgress.State;
import com.example.backend.knowledge.search.domain.repository.HistoryImportProgressRepository;
import com.example.backend.jianguoyun.domain.gateway.BackupTaskExecutor;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HistoryImportProgressServiceTests {
    private final HistoryImportProgressRepository repository = mock(HistoryImportProgressRepository.class);
    private final BackupTaskExecutor executor = mock(BackupTaskExecutor.class);
    private final HybridIndexSyncService sync = mock(HybridIndexSyncService.class);
    private final HistoryImportProgressService service = new HistoryImportProgressService(repository);
    private HistoryImportProgress row;
    private Runnable task;

    HistoryImportProgressServiceTests() {
        when(repository.find()).thenAnswer(i -> row);
        doAnswer(i -> { row = i.getArgument(0); return null; }).when(repository).save(any());
        doAnswer(i -> { row = i.getArgument(0); return null; }).when(repository).updateActive(any());
        doAnswer(i -> { row = i.getArgument(1); return null; }).when(repository).restore(anyString(), nullable(HistoryImportProgress.class));
        doAnswer(i -> { task = i.getArgument(0); return null; }).when(executor).execute(any());
    }

    @Test void successAndDuplicate() {
        doAnswer(i -> { HistoryImportProgressService.Observer o = i.getArgument(0); o.total(2); o.processed(1,true); o.processed(2,true); return null; }).when(sync).importHistory(any());
        assertEquals("ACCEPTED", service.submit(executor,sync).status());
        assertEquals(State.QUEUED, service.status(true).state());
        assertEquals("ALREADY_RUNNING", service.submit(executor,sync).status());
        verify(executor,times(1)).execute(any());
        task.run();
        assertEquals(State.SUCCEEDED,row.state());
        assertEquals(2,row.processed());
        assertEquals(2,row.succeeded());
    }

    @Test void partialLimitsFailedIds() {
        doAnswer(i -> { HistoryImportProgressService.Observer o = i.getArgument(0); o.total(13); o.processed(1,true); for(long id=2;id<=13;id++) o.processed(id,false); return null; }).when(sync).importHistory(any());
        service.submit(executor,sync); task.run();
        assertEquals(State.PARTIAL,row.state());
        assertEquals(13,row.processed());
        assertEquals(12,row.failed());
        assertEquals(10,row.failedIds().size());
    }

    @Test void refreshFailureCorrectsCounts() {
        doAnswer(i -> { HistoryImportProgressService.Observer o = i.getArgument(0); o.total(1); o.processed(1,true); o.refreshFailed(java.util.List.of(1L)); return null; }).when(sync).importHistory(any());
        service.submit(executor,sync); task.run();
        assertEquals(State.FAILED,row.state());
        assertEquals(1,row.failed());
        assertEquals(0,row.succeeded());
    }

    @Test void restartInterruptsAndAllowsNewJob() {
        service.submit(executor,sync);
        String old = row.jobId();
        var restarted = new HistoryImportProgressService(repository);
        assertEquals(State.INTERRUPTED,restarted.status(true).state());
        assertEquals("ACCEPTED",restarted.submit(executor,sync).status());
        assertNotEquals(old,row.jobId());
    }

    @Test void restartInterruptsRunningJob() {
        service.submit(executor,sync);
        doAnswer(i -> {
            HistoryImportProgressService.Observer o = i.getArgument(0);
            o.total(3); o.processed(1,true);
            var restarted = new HistoryImportProgressService(repository);
            assertEquals(State.INTERRUPTED,restarted.status(true).state());
            assertEquals(1,row.processed());
            return null;
        }).when(sync).importHistory(any());
        task.run();
    }

    @Test void rejectedFirstSubmissionRemovesQueuedRow() {
        doThrow(new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.BACKUP_BUSY,"队列已满")).when(executor).execute(any());
        assertThrows(JianguoyunAuthException.class, () -> service.submit(executor,sync));
        assertNull(row);
        assertEquals(State.IDLE,service.status(true).state());
    }

    @Test void rejectedSubmissionRestoresPrevious() {
        service.submit(executor,sync); task.run();
        var previous = row;
        doThrow(new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.BACKUP_BUSY,"队列已满")).when(executor).execute(any());
        assertThrows(JianguoyunAuthException.class, () -> service.submit(executor,sync));
        assertEquals(previous,row);
    }
}
