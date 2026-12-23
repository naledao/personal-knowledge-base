package com.example.backend.jianguoyun.interfaces.mcp;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.backend.jianguoyun.application.JianguoyunSerialBackupApplicationService;
import com.example.backend.jianguoyun.domain.model.JianguoyunBackupSubmission;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** 数据库备份 MCP 工具单元测试。 */
class JianguoyunBackupToolsTests {

    @Test
    void syncIsSubmittedBeforeBackupEvenWhenBackupFails() {
        var service = mock(JianguoyunSerialBackupApplicationService.class);
        var sync = mock(com.example.backend.knowledge.search.infrastructure.hybrid.HybridSyncExecutor.class);
        var tools = new JianguoyunBackupTools(service);
        tools.setHybridSyncExecutor(sync);
        when(service.submitBackup()).thenThrow(new IllegalStateException("未连接坚果云"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, tools::backupDatabase);
        var order = org.mockito.Mockito.inOrder(sync, service);
        order.verify(sync).submit();
        order.verify(service).submitBackup();
    }

    @Test
    void backupDatabaseDelegatesToSerialBackupService() {
        JianguoyunSerialBackupApplicationService service = mock(JianguoyunSerialBackupApplicationService.class);
        JianguoyunBackupSubmission expected =
                new JianguoyunBackupSubmission("ACCEPTED", 0, Instant.parse("2026-12-02T00:00:00Z"), "已提交");
        when(service.submitBackup()).thenReturn(expected);

        JianguoyunBackupSubmission actual = new JianguoyunBackupTools(service).backupDatabase();

        assertSame(expected, actual);
        verify(service).submitBackup();
    }
}