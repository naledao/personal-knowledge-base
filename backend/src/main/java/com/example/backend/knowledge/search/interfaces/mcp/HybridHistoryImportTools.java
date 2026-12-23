package com.example.backend.knowledge.search.interfaces.mcp;

import com.example.backend.jianguoyun.application.JianguoyunSerialBackupApplicationService;
import com.example.backend.jianguoyun.domain.model.JianguoyunBackupSubmission;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
public class HybridHistoryImportTools {
    private final JianguoyunSerialBackupApplicationService service;
    public HybridHistoryImportTools(JianguoyunSerialBackupApplicationService service) { this.service = service; }

    @McpTool(name="import_es_history", description="仅在用户明确要求初始化或重建历史题目索引时手动调用。独立于坚果云备份，后台串行导入全部现存题目；不要在日常整理时自动调用。")
    public JianguoyunBackupSubmission importHistory() { return service.submitHistoryImport(); }
}