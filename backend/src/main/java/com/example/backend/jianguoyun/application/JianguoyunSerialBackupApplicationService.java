package com.example.backend.jianguoyun.application;

import com.example.backend.jianguoyun.domain.gateway.BackupTaskExecutor;
import com.example.backend.jianguoyun.domain.model.JianguoyunBackupSubmission;
import com.example.backend.jianguoyun.domain.model.JianguoyunDatabaseBackupResult;
import com.example.backend.knowledge.search.application.HybridIndexSyncService;
import java.time.Instant;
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
    private HybridIndexSyncService hybridIndexSyncService;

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
        // 提交前先同步校验凭据，让调用方立即得知未连接坚果云，而不是任务在后台悄悄失败
        authService.requireActiveCredential();
        int pendingAhead = taskExecutor.pendingTaskCount();
        taskExecutor.execute(this::runBackup);
        return new JianguoyunBackupSubmission(
                "ACCEPTED",
                pendingAhead,
                Instant.now(),
                "数据库备份任务已提交，将在后台串行执行，无需等待或重复触发"
        );
    }

    /** 在线程池线程中执行备份；任何异常都只记录日志，避免影响后续排队任务。 */
    private void runBackup() {
        try {
            JianguoyunDatabaseBackupResult result = backupService.backupToJianguoyun();
            log.info("数据库备份完成：文件={}，远端路径={}，表数={}，行数={}",
                    result.fileName(), result.remotePath(), result.tableCount(), result.totalRows());
        } catch (Exception ex) {
            log.error("数据库备份失败：{}", ex.getMessage(), ex);
            return;
        }
        // 备份成功后在同一串行任务中同步索引，索引异常不影响备份结果。
        if (hybridIndexSyncService != null) {
            try {
                hybridIndexSyncService.synchronize();
            } catch (RuntimeException ex) {
                log.warn("ES 差异同步失败", ex);
            }
        }
    }
}
