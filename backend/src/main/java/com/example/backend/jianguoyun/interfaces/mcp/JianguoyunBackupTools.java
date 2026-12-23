package com.example.backend.jianguoyun.interfaces.mcp;

import com.example.backend.jianguoyun.application.JianguoyunSerialBackupApplicationService;
import com.example.backend.jianguoyun.domain.model.JianguoyunBackupSubmission;
import java.util.List;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/** 面向 AI Agent 的数据库备份工具。 */
@Component
public class JianguoyunBackupTools {
    private final JianguoyunSerialBackupApplicationService serialBackupService;
    public JianguoyunBackupTools(JianguoyunSerialBackupApplicationService serialBackupService) {
        this.serialBackupService = serialBackupService;
    }

    @McpTool(name = "backup_database", description = "知识库整理完成并核对后调用一次：传入本次新增、修改、删除的题目ID，提交坚果云数据库备份；启用混合搜索时，备份成功后仅同步指定题目及历史PENDING题目。三个列表均为空时仅备份。提交立即返回，无需等待或轮询；未受理时如实告知用户，不要循环重试。")
    public JianguoyunBackupSubmission backupDatabase(
            @McpToolParam(description = "本次新增的题目ID列表", required = false) List<Long> addedIds,
            @McpToolParam(description = "本次修改的题目ID列表", required = false) List<Long> updatedIds,
            @McpToolParam(description = "本次已删除的题目ID列表", required = false) List<Long> deletedIds) {
        return serialBackupService.submitBackup(addedIds, updatedIds, deletedIds);
    }
}