package com.example.backend.jianguoyun.application;

import com.example.backend.jianguoyun.domain.gateway.BackupTaskExecutor;
import com.example.backend.jianguoyun.domain.model.JianguoyunBackupSubmission;
import com.example.backend.jianguoyun.domain.model.JianguoyunDatabaseBackupResult;
import com.example.backend.knowledge.search.application.HybridIndexSyncService;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 数据库备份串行编排应用服务。
 * 将备份任务提交到自定义串行线程池后立即返回，不等待备份结果；
 * 备份在后台按提交顺序串行执行，供 MCP 工具在知识库整理完成后由 AI Agent 主动触发。
 */
@Service
public class JianguoyunSerialBackupApplicationService {
    private static final Logger log = LoggerFactory.getLogger(JianguoyunSerialBackupApplicationService.class);

    private final JianguoyunAuthApplicationService authService;
    private final JianguoyunDatabaseBackupApplicationService backupService;
    private final BackupTaskExecutor taskExecutor;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.example.backend.shared.application.Observability observations = com.example.backend.shared.application.Observability.NOOP;
    private HybridIndexSyncService hybridIndexSyncService;
    private com.example.backend.knowledge.search.application.HistoryImportProgressService historyProgress;

    @Autowired(required = false)
    public void setHistoryProgress(com.example.backend.knowledge.search.application.HistoryImportProgressService service) {
        this.historyProgress = service;
    }

    public com.example.backend.knowledge.search.domain.model.HistoryImportProgress historyImportStatus() {
        var progress = historyProgress.status(hybridIndexSyncService != null);
        // 先释放进度服务的锁，再执行外部 ES 请求。
        return progress.enabled() ? progress.withEsDocumentCount(hybridIndexSyncService.documentCount()) : progress;
    }

    @Autowired(required = false)
    public void setHybridIndexSyncService(HybridIndexSyncService service) {
        this.hybridIndexSyncService = service;
    }

    public JianguoyunSerialBackupApplicationService(
            JianguoyunAuthApplicationService authService,
            JianguoyunDatabaseBackupApplicationService backupService,
            BackupTaskExecutor taskExecutor
    ) {
        this.authService = authService;
        this.backupService = backupService;
        this.taskExecutor = taskExecutor;
    }

    /**
     * 提交数据库备份任务并立即返回。
     * 未配置坚果云凭据时同步快速失败；排队已满时抛出 BACKUP_BUSY；其余备份结果只记录日志。
     *
     * @return 任务受理结果
     */
    public JianguoyunBackupSubmission submitBackup() {
        return submitBackup(null, null, null);
    }

    public JianguoyunBackupSubmission submitBackup(List<Long> addedIds, List<Long> updatedIds, List<Long> deletedIds) {
        var sync = hybridIndexSyncService;
        var operations = sync == null ? Map.<Long, com.example.backend.knowledge.search.domain.repository.EsSyncRecordRepository.Operation>of()
                : sync.prepare(addedIds, updatedIds, deletedIds);
        Set<Long> ids = Set.copyOf(operations.keySet());
        // 先持久化待同步记录，避免未受理或排队期间停机导致题目 ID 丢失。
        if (!ids.isEmpty()) sync.record(operations);
        try {
            authService.requireActiveCredential();
            int pendingAhead = taskExecutor.pendingTaskCount();
            observations.enqueue("backup", taskExecutor::execute, () -> runBackup(ids));
            return new JianguoyunBackupSubmission("ACCEPTED", pendingAhead, Instant.now(),
                    "数据库备份任务已提交，将在后台串行执行，无需等待或重复触发");
        } catch (RuntimeException ex) {
            if (!ids.isEmpty()) sync.markFailed(ids, "备份任务未受理：" + ex.getMessage());
            throw ex;
        }
    }

    /** 手动导入与备份共用串行执行器，避免并发覆盖索引。 */
    public JianguoyunBackupSubmission submitHistoryImport() {
        var sync = hybridIndexSyncService;
        if (sync == null) throw new IllegalStateException("混合搜索未启用");
        return historyProgress.submit(taskExecutor, sync);
    }

    /** 在线程池线程中执行备份；任何异常都只记录日志，避免影响后续排队任务。 */
    private String runBackup(Set<Long> ids) {
        try {
            JianguoyunDatabaseBackupResult result = backupService.backupToJianguoyun();
            log.info("数据库备份完成：文件={}，远端路径={}，表数={}，行数={}",
                    result.fileName(), result.remotePath(), result.tableCount(), result.totalRows());
        } catch (Exception ex) {
            log.error("数据库备份失败：{}", ex.getMessage(), ex);
            if (!ids.isEmpty()) hybridIndexSyncService.markFailed(ids, "备份失败：" + ex.getMessage());
            return "failure";
        }
        // 备份成功后在同一串行任务中同步索引，索引异常不影响备份结果。
        if (hybridIndexSyncService != null && !ids.isEmpty()) {
            try {
                hybridIndexSyncService.synchronize(ids);
            } catch (RuntimeException ex) {
                log.warn("ES 定向同步失败", ex); return "degraded";
            }
        }
        return "success";
    }
}
