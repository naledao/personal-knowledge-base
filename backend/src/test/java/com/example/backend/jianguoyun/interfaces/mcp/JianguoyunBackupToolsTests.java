package com.example.backend.jianguoyun.interfaces.mcp;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.backend.jianguoyun.application.JianguoyunSerialBackupApplicationService;
import com.example.backend.jianguoyun.domain.model.JianguoyunBackupSubmission;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 数据库备份 MCP 工具单元测试。 */
class JianguoyunBackupToolsTests {

    @Test
    void backupDatabaseDelegatesToSerialBackupService() {
        JianguoyunSerialBackupApplicationService service = mock(JianguoyunSerialBackupApplicationService.class);
        JianguoyunBackupSubmission expected =
                new JianguoyunBackupSubmission("ACCEPTED", 0, Instant.parse("2026-12-02T00:00:00Z"), "已提交");
        when(service.submitBackup(List.of(1L), List.of(2L), List.of(3L))).thenReturn(expected);

        JianguoyunBackupSubmission actual = new JianguoyunBackupTools(service).backupDatabase(List.of(1L), List.of(2L), List.of(3L));

        assertSame(expected, actual);
        verify(service).submitBackup(List.of(1L), List.of(2L), List.of(3L));
    }
}