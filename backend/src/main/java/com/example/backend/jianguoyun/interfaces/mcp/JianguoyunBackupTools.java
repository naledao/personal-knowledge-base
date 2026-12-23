package com.example.backend.jianguoyun.interfaces.mcp;

import com.example.backend.jianguoyun.application.JianguoyunSerialBackupApplicationService;
import com.example.backend.jianguoyun.domain.model.JianguoyunBackupSubmission;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;
import com.example.backend.knowledge.search.infrastructure.hybrid.HybridSyncExecutor;

/** 面向 AI Agent 的数据库备份工具，供知识库整理完成后主动触发。 */
@Component
public class JianguoyunBackupTools {
    private final JianguoyunSerialBackupApplicationService serialBackupService;
    private HybridSyncExecutor hybridSyncExecutor;

    @Autowired(required = false)
    public void setHybridSyncExecutor(HybridSyncExecutor executor) {
        this.hybridSyncExecutor = executor;
    }

    public JianguoyunBackupTools(JianguoyunSerialBackupApplicationService serialBackupService) {
        this.serialBackupService = serialBackupService;
    }

    @McpTool(name = "backup_database", description = "知识库整理完成并核对后调用：启用混合搜索时先异步提交 ES 差异同步，再提交一个数据库备份任务（MySQL 导出 SQL 并上传到坚果云 backups/database 目录）。提交后立即返回，备份由服务端在后台串行执行，不需要等待或轮询结果。仅在本次整理确有写入时调用一次；未连接坚果云或排队已满时会返回错误，如实告知用户，不要循环重试")
    public JianguoyunBackupSubmission backupDatabase() {
        // 先提交独立同步任务，避免坚果云异常阻止 ES 同步。
        if (hybridSyncExecutor != null) hybridSyncExecutor.submit();
        return serialBackupService.submitBackup();
    }
}