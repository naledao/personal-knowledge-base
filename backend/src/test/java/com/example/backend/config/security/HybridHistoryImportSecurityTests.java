package com.example.backend.config.security;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.example.backend.jianguoyun.application.JianguoyunSerialBackupApplicationService;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunBackupSubmission;
import com.example.backend.knowledge.search.interfaces.rest.HybridHistoryImportController;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** 使用真实安全过滤链验证历史导入接口的鉴权及受理反馈。 */
@SpringJUnitConfig(HybridHistoryImportSecurityTests.Config.class)
@WebAppConfiguration
@TestPropertySource(properties = "mcp.auth.api-key=test-secret")
class HybridHistoryImportSecurityTests {
    private static final String PATH = "/api/search/import-history";

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import({McpSecurityConfig.class, HybridHistoryImportController.class})
    static class Config {
        @Bean
        JianguoyunSerialBackupApplicationService service() {
            return mock(JianguoyunSerialBackupApplicationService.class);
        }
    }

    @Autowired private WebApplicationContext context;
    @Autowired private FilterChainProxy securityFilter;
    @Autowired private JianguoyunSerialBackupApplicationService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        reset(service);
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(securityFilter).build();
    }

    @Test
    void statusRequiresValidKey() throws Exception {
        String path = PATH + "/status";
        mvc.perform(get(path).servletPath(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).servletPath(path).header("Authorization", "Bearer wrong-secret")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
        when(service.historyImportStatus()).thenReturn(com.example.backend.knowledge.search.domain.model.HistoryImportProgress.idle(true));
        mvc.perform(get(path).servletPath(path).header("Authorization", "Bearer test-secret"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("IDLE"))
                .andExpect(jsonPath("$.enabled").value(true));
    }

    @Test
    void countFailureAndDisabledSearchKeepStatusAvailable() throws Exception {
        var progress = mock(com.example.backend.knowledge.search.domain.repository.HistoryImportProgressRepository.class);
        var progressService = new com.example.backend.knowledge.search.application.HistoryImportProgressService(progress);
        var index = mock(com.example.backend.knowledge.search.application.HybridSearchIndex.class);
        var sync = new com.example.backend.knowledge.search.application.HybridIndexSyncService(null, index, null, null);
        var actual = new JianguoyunSerialBackupApplicationService(null, null, null);
        actual.setHistoryProgress(progressService);
        when(service.historyImportStatus()).thenAnswer(invocation -> actual.historyImportStatus());
        String path = PATH + "/status";
        mvc.perform(get(path).servletPath(path).header("Authorization", "Bearer test-secret"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.esDocumentCount").value(org.hamcrest.Matchers.nullValue()));
        verifyNoInteractions(index);
        actual.setHybridIndexSyncService(sync);
        when(index.count()).thenAnswer(invocation -> {
            org.junit.jupiter.api.Assertions.assertFalse(Thread.holdsLock(progressService));
            org.junit.jupiter.api.Assertions.assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            return 42L;
        }).thenThrow(new IllegalStateException("模拟 ES 不可达"));
        mvc.perform(get(path).servletPath(path).header("Authorization", "Bearer test-secret"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.esDocumentCount").value(42));
        mvc.perform(get(path).servletPath(path).header("Authorization", "Bearer test-secret"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("IDLE"))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.esDocumentCount").value(org.hamcrest.Matchers.nullValue()));
        verify(index, times(2)).count();
    }

    @Test
    void validKeyReturnsAcceptedSubmission() throws Exception {
        when(service.submitHistoryImport()).thenReturn(new JianguoyunBackupSubmission(
                "ACCEPTED", 2, Instant.parse("2026-12-23T00:00:00Z"), "ES 历史导入任务已提交"));
        mvc.perform(post(PATH).servletPath(PATH).header("Authorization", "Bearer test-secret"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.pendingTasksAhead").value(2))
                .andExpect(jsonPath("$.message").value("ES 历史导入任务已提交"));
        verify(service).submitHistoryImport();
    }

    @Test
    void missingOrInvalidKeyCannotSubmit() throws Exception {
        mvc.perform(post(PATH).servletPath(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(post(PATH).servletPath(PATH).header("Authorization", "Bearer wrong-secret"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void disabledHybridSearchReturnsConflict() throws Exception {
        when(service.submitHistoryImport()).thenThrow(new IllegalStateException("混合搜索未启用"));
        mvc.perform(post(PATH).servletPath(PATH).header("Authorization", "Bearer test-secret"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("混合搜索未启用"));
    }

    @Test
    void fullQueueReturnsTooManyRequests() throws Exception {
        when(service.submitHistoryImport()).thenThrow(new JianguoyunAuthException(
                JianguoyunAuthException.ErrorCode.BACKUP_BUSY, "排队已满，请稍后再试"));
        mvc.perform(post(PATH).servletPath(PATH).header("Authorization", "Bearer test-secret"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value("排队已满，请稍后再试"));
    }
}
