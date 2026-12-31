package com.example.backend.jianguoyun.interfaces.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.example.backend.jianguoyun.application.JianguoyunFileApplicationService;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException.ErrorCode;
import com.example.backend.jianguoyun.domain.model.JianguoyunDirectoryListing;
import com.example.backend.jianguoyun.domain.model.JianguoyunDownloadStream;
import com.example.backend.jianguoyun.domain.model.JianguoyunRemoteFile;
import com.example.backend.jianguoyun.domain.model.JianguoyunUploadResult;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 坚果云通用文件上传 REST 控制器测试。 */
class JianguoyunFileControllerTests {
    private JianguoyunFileApplicationService fileService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        fileService = mock(JianguoyunFileApplicationService.class);
        mvc = MockMvcBuilders.standaloneSetup(new JianguoyunFileController(fileService)).build();
    }

    @Test
    void uploadsMultipartFileAndReturnsMetadata() throws Exception {
        MockMultipartFile multipartFile = new MockMultipartFile(
                "file", "demo.md", "text/markdown", "# hello".getBytes(StandardCharsets.UTF_8));
        JianguoyunUploadResult result = new JianguoyunUploadResult(
                "/我的坚果云/knowledge-interview/attachments/demo.md",
                "attachments/demo.md",
                "https://dav.jianguoyun.com/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/attachments/demo.md",
                "demo.md",
                "text/markdown",
                7L,
                "\"e1\"",
                201,
                true,
                Instant.parse("2026-12-01T15:30:00Z")
        );
        when(fileService.upload(eq("attachments"), any(), eq("custom.md"), eq(false))).thenReturn(result);

        mvc.perform(multipart("/api/jianguoyun/files/upload")
                        .file(multipartFile)
                        .param("directory", "attachments")
                        .param("fileName", "custom.md")
                        .param("overwrite", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.remotePath").value("/我的坚果云/knowledge-interview/attachments/demo.md"))
                .andExpect(jsonPath("$.fileName").value("demo.md"))
                .andExpect(jsonPath("$.created").value(true));
    }

    @Test
    void mapsFileConflictAndNotConnectedToProblemDetail() throws Exception {
        MockMultipartFile multipartFile = new MockMultipartFile(
                "file", "demo.txt", "text/plain", "hi".getBytes(StandardCharsets.UTF_8));

        doThrow(new JianguoyunAuthException(ErrorCode.FILE_ALREADY_EXISTS, "目标文件已存在"))
                .when(fileService).upload(any(), any(), any(), eq(false));
        mvc.perform(multipart("/api/jianguoyun/files/upload")
                        .file(multipartFile)
                        .param("overwrite", "false"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("FILE_ALREADY_EXISTS"));

        doThrow(new JianguoyunAuthException(ErrorCode.NOT_CONNECTED, "尚未连接坚果云"))
                .when(fileService).upload(any(), any(), any(), eq(true));
        mvc.perform(multipart("/api/jianguoyun/files/upload")
                        .file(multipartFile))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("NOT_CONNECTED"));
    }

    @Test
    void listsRemoteFilesAndMapsErrors() throws Exception {
        JianguoyunDirectoryListing listing = new JianguoyunDirectoryListing(
                "/我的坚果云/knowledge-interview",
                "backups/database",
                "/我的坚果云/knowledge-interview/backups/database",
                true,
                false,
                List.of(new JianguoyunRemoteFile("knowledge.sql", "backups/database/knowledge.sql", "/我的坚果云/knowledge-interview/backups/database/knowledge.sql", 1024L, "application/sql", Instant.parse("2026-12-01T10:30:00Z"), "\"e1\"")),
                Instant.parse("2026-12-01T11:00:00Z")
        );
        when(fileService.listFiles("backups/database")).thenReturn(listing);
        mvc.perform(get("/api/jianguoyun/files").param("directory", "backups/database"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.exists").value(true))
                .andExpect(jsonPath("$.files[0].fileName").value("knowledge.sql"))
                .andExpect(jsonPath("$.files[0].relativePath").value("backups/database/knowledge.sql"))
                .andExpect(jsonPath("$.files[0].sizeBytes").value(1024));

        when(fileService.listFiles(null)).thenThrow(new JianguoyunAuthException(ErrorCode.NOT_CONNECTED, "尚未连接坚果云"));
        mvc.perform(get("/api/jianguoyun/files"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("NOT_CONNECTED"));

        reset(fileService);
        when(fileService.listFiles(null)).thenThrow(new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR, "读取目录失败"));
        mvc.perform(get("/api/jianguoyun/files"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.errorCode").value("WEBDAV_ERROR"));
    }

    @Test
    void streamsDownloadedFileWithEncodedHeadersAndClosesStream() throws Exception {
        byte[] bytes = "-- backup\nSELECT 1;".getBytes(StandardCharsets.UTF_8);
        AtomicBoolean closed = new AtomicBoolean(false);
        ByteArrayInputStream in = new ByteArrayInputStream(bytes) {
            @Override
            public void close() throws IOException {
                closed.set(true);
                super.close();
            }
        };
        JianguoyunDownloadStream stream = new JianguoyunDownloadStream(
                "备份 2026.sql",
                "backups/database/备份 2026.sql",
                "/我的坚果云/knowledge-interview/backups/database/备份 2026.sql",
                "application/sql; charset=utf-8",
                bytes.length,
                in
        );
        when(fileService.openDownload("backups/database/备份 2026.sql")).thenReturn(stream);

        MvcResult mvcResult = mvc.perform(get("/api/jianguoyun/files/download").param("path", "backups/database/备份 2026.sql"))
                .andExpect(request().asyncStarted())
                .andReturn();

        mvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, bytes.length))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.containsString("attachment")))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.containsString("filename*=UTF-8''%E5%A4%87%E4%BB%BD%202026.sql")))
                .andExpect(content().contentType("application/sql;charset=utf-8"))
                .andExpect(content().bytes(bytes));

        org.junit.jupiter.api.Assertions.assertTrue(closed.get());
    }

    @Test
    void mapsDownloadErrorsToProblemDetail() throws Exception {
        when(fileService.openDownload("../bad.sql")).thenThrow(new JianguoyunAuthException(ErrorCode.INVALID_FILE, "路径非法"));
        mvc.perform(get("/api/jianguoyun/files/download").param("path", "../bad.sql"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_FILE"));

        when(fileService.openDownload("missing.sql")).thenThrow(new JianguoyunAuthException(ErrorCode.FILE_NOT_FOUND, "文件不存在"));
        mvc.perform(get("/api/jianguoyun/files/download").param("path", "missing.sql"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("FILE_NOT_FOUND"));

        // 坚果云 WebDAV 401 必须映射为 400 而非 401，避免触发前端清空 API Key
        when(fileService.openDownload("auth-fail.sql")).thenThrow(new JianguoyunAuthException(ErrorCode.AUTHENTICATION_FAILED, "坚果云应用密码无效"));
        mvc.perform(get("/api/jianguoyun/files/download").param("path", "auth-fail.sql"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("AUTHENTICATION_FAILED"));

        when(fileService.openDownload("denied.sql")).thenThrow(new JianguoyunAuthException(ErrorCode.ACCESS_DENIED, "坚果云限流"));
        mvc.perform(get("/api/jianguoyun/files/download").param("path", "denied.sql"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));
    }}
