package com.example.backend.jianguoyun.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.example.backend.jianguoyun.domain.gateway.JianguoyunWebDavGateway;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException.ErrorCode;
import com.example.backend.jianguoyun.domain.model.JianguoyunCredential;
import com.example.backend.jianguoyun.domain.model.JianguoyunDirectoryListing;
import com.example.backend.jianguoyun.domain.model.JianguoyunDownloadStream;
import com.example.backend.jianguoyun.domain.model.JianguoyunRemoteFile;
import com.example.backend.jianguoyun.domain.model.JianguoyunUploadFile;
import com.example.backend.jianguoyun.domain.model.JianguoyunUploadResult;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

/** 坚果云通用文件上传应用服务单元测试。 */
class JianguoyunFileApplicationServiceTests {
    private JianguoyunAuthApplicationService authService;
    private JianguoyunWebDavGateway gateway;
    private JianguoyunFileApplicationService fileService;
    private JianguoyunCredential credential;

    @BeforeEach
    void setUp() {
        authService = mock(JianguoyunAuthApplicationService.class);
        gateway = mock(JianguoyunWebDavGateway.class);
        fileService = new JianguoyunFileApplicationService(authService, gateway);
        credential = new JianguoyunCredential(
                "https://dav.jianguoyun.com/dav/",
                "u@qq.com",
                "app-pass",
                "/我的坚果云/knowledge-interview"
        );
        when(authService.requireActiveCredential()).thenReturn(credential);
    }

    @Test
    void uploadsBytesInputStreamPathAndMultipartFile(@TempDir Path tempDir) throws Exception {
        JianguoyunUploadResult expected = new JianguoyunUploadResult(
                "/我的坚果云/knowledge-interview/notes/a.txt",
                "notes/a.txt",
                "https://dav.jianguoyun.com/dav/notes/a.txt",
                "a.txt",
                "text/plain",
                5L,
                "\"e1\"",
                201,
                true,
                Instant.now()
        );
        when(gateway.uploadFile(eq(credential), any(JianguoyunUploadFile.class))).thenReturn(expected);

        // 1. 字节数组上传
        assertSame(expected, fileService.upload("notes", "a.txt", "hello".getBytes(StandardCharsets.UTF_8), "text/plain"));

        // 2. 输入流上传
        assertSame(expected, fileService.upload("notes", "a.txt",
                new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)), "text/plain", true));

        // 3. 本地文件上传
        Path local = tempDir.resolve("local-note.txt");
        Files.writeString(local, "hello", StandardCharsets.UTF_8);
        assertSame(expected, fileService.upload("notes", local, true));

        // 4. MultipartFile 上传（含客户端路径前缀清理）
        MockMultipartFile multipart = new MockMultipartFile(
                "file", "C:\\fakepath\\report.pdf", "application/pdf", "pdf-bytes".getBytes(StandardCharsets.UTF_8));
        assertSame(expected, fileService.upload("docs", multipart, false));

        ArgumentCaptor<JianguoyunUploadFile> captor = ArgumentCaptor.forClass(JianguoyunUploadFile.class);
        verify(gateway, times(4)).uploadFile(eq(credential), captor.capture());
        JianguoyunUploadFile lastCaptured = captor.getAllValues().get(3);
        assertEquals("docs", lastCaptured.relativeDirectory());
        assertEquals("report.pdf", lastCaptured.fileName());
        assertEquals("application/pdf", lastCaptured.contentType());
        assertFalse(lastCaptured.overwrite());
    }

    @Test
    void rejectsEmptyMultipartFile() {
        MockMultipartFile empty = new MockMultipartFile("file", "empty.txt", "text/plain", new byte[0]);
        JianguoyunAuthException ex = assertThrows(JianguoyunAuthException.class,
                () -> fileService.upload("docs", empty, true));
        assertEquals(ErrorCode.INVALID_FILE, ex.errorCode());
        verifyNoInteractions(gateway);
    }

    @Test
    void listsFilesUsingNormalizedDirectoryAndActiveCredential() {
        JianguoyunDirectoryListing expected = new JianguoyunDirectoryListing(
                credential.basePath(),
                "backups/database",
                "/我的坚果云/knowledge-interview/backups/database",
                true,
                false,
                List.of(new JianguoyunRemoteFile("db.sql", "backups/database/db.sql", "/我的坚果云/knowledge-interview/backups/database/db.sql", 2048L, "application/sql", Instant.now(), "\"e1\"")),
                Instant.now()
        );
        when(gateway.listFiles(credential, "backups/database")).thenReturn(expected);
        assertSame(expected, fileService.listFiles("/backups\\database/"));
        verify(gateway).listFiles(credential, "backups/database");
    }

    @Test
    void rejectsParentPathWhenListingFiles() {
        JianguoyunAuthException ex = assertThrows(JianguoyunAuthException.class, () -> fileService.listFiles("../secret"));
        assertEquals(ErrorCode.INVALID_FILE, ex.errorCode());
        assertTrue(ex.getMessage().contains("目录路径不能包含上级路径"));
        verifyNoInteractions(gateway);
    }

    @Test
    void opensDownloadUsingNormalizedPathAndActiveCredential() throws Exception {
        JianguoyunDownloadStream expected = new JianguoyunDownloadStream(
                "db.sql", "backups/database/db.sql", "/我的坚果云/knowledge-interview/backups/database/db.sql",
                "application/sql", 5L, new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8))
        );
        when(gateway.openDownload(credential, "backups/database/db.sql")).thenReturn(expected);
        try (JianguoyunDownloadStream actual = fileService.openDownload("backups\\database\\db.sql")) {
            assertSame(expected, actual);
        }
        verify(gateway).openDownload(credential, "backups/database/db.sql");
    }

    @Test
    void rejectsInvalidDownloadPaths() {
        for (String bad : List.of("", "   ", "../secret.sql", "backups/../secret.sql", "/etc/passwd", "\\etc\\passwd", "C:/a.sql", "backups/database/", "backups//a.sql", "backups/./a.sql")) {
            JianguoyunAuthException ex = assertThrows(JianguoyunAuthException.class, () -> fileService.openDownload(bad), "expected reject: " + bad);
            assertEquals(ErrorCode.INVALID_FILE, ex.errorCode());
        }
        verifyNoInteractions(gateway);
    }}
