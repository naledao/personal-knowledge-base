package com.example.backend.jianguoyun.infrastructure.webdav;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException.ErrorCode;
import com.example.backend.jianguoyun.domain.model.JianguoyunConnectionCheckResult;
import com.example.backend.jianguoyun.domain.model.JianguoyunCredential;
import com.example.backend.jianguoyun.domain.model.JianguoyunDirectoryListing;
import com.example.backend.jianguoyun.domain.model.JianguoyunDownloadStream;
import com.example.backend.jianguoyun.domain.model.JianguoyunRemoteFile;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 坚果云 WebDAV 网关单元测试：使用本地回环服务验证 PROPFIND、目录自动创建、文件列表遍历与异常映射。 */
class HttpClientJianguoyunWebDavGatewayTests {
    private HttpServer server;
    private HttpClientJianguoyunWebDavGateway gateway;
    private String baseUrl;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/dav/";
        gateway = new HttpClientJianguoyunWebDavGateway(HttpClient.newHttpClient(), Duration.ofSeconds(5));
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void verifiesAuthAndCreatesMissingDirectoryHierarchy() {
        Set<String> createdDirs = new HashSet<>();
        createdDirs.add("/dav/我的坚果云/");
        server.createContext("/dav/", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            if ("PROPFIND".equals(method)) {
                if ("/dav/".equals(path)) {
                    writeXml(exchange, 207, "<?xml version=\"1.0\"?><d:multistatus xmlns:d=\"DAV:\"><d:response><d:propstat><d:prop><d:displayname>dav</d:displayname></d:prop></d:propstat></d:response><d:response><d:propstat><d:prop><d:displayname>我的坚果云</d:displayname></d:prop></d:propstat></d:response></d:multistatus>");
                    return;
                }
                if (createdDirs.contains(path)) {
                    writeXml(exchange, 207, "<?xml version=\"1.0\"?><d:multistatus xmlns:d=\"DAV:\"/>");
                } else {
                    exchange.sendResponseHeaders(404, -1);
                    exchange.close();
                }
                return;
            }
            if ("MKCOL".equals(method)) {
                createdDirs.add(path);
                exchange.sendResponseHeaders(201, -1);
                exchange.close();
                return;
            }
            exchange.sendResponseHeaders(405, -1);
            exchange.close();
        });

        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        JianguoyunConnectionCheckResult result = gateway.verifyAndPrepare(credential, true);

        assertTrue(result.connected());
        assertTrue(result.basePathReady());
        assertTrue(result.basePathCreated());
        assertTrue(result.rootEntries().contains("我的坚果云"));
        assertTrue(createdDirs.contains("/dav/我的坚果云/knowledge-interview/"));
    }

    @Test
    void translatesUnauthorizedToAuthenticationFailed() {
        server.createContext("/dav/", exchange -> {
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
        });
        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "bad", "/我的坚果云/knowledge-interview");
        JianguoyunAuthException ex = assertThrows(JianguoyunAuthException.class,
                () -> gateway.verifyAndPrepare(credential, false));
        assertEquals(ErrorCode.AUTHENTICATION_FAILED, ex.errorCode());
    }

    @Test
    void listsFilesRecursivelyAndSortsNewestFirst() {
        server.createContext("/dav/", exchange -> {
            if (!"PROPFIND".equals(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(405, -1);
                exchange.close();
                return;
            }
            String depth = exchange.getRequestHeaders().getFirst("Depth");
            assertEquals("1", depth);
            String path = exchange.getRequestURI().getPath();
            if ("/dav/我的坚果云/knowledge-interview/".equals(path)) {
                writeXml(exchange, 207, """
                        <?xml version="1.0" encoding="utf-8"?>
                        <d:multistatus xmlns:d="DAV:">
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/</d:href>
                            <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                          </d:response>
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/backups/</d:href>
                            <d:propstat><d:prop><d:displayname>backups</d:displayname><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                          </d:response>
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/readme+notes.md</d:href>
                            <d:propstat><d:prop><d:displayname>readme+notes.md</d:displayname><d:getcontentlength>128</d:getcontentlength><d:getcontenttype>text/markdown</d:getcontenttype><d:getlastmodified>Tue, 01 Dec 2026 08:00:00 GMT</d:getlastmodified><d:getetag>"e1"</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                          </d:response>
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/ignored-404.sql</d:href>
                            <d:propstat><d:prop><d:displayname>ignored-404.sql</d:displayname></d:prop><d:status>HTTP/1.1 404 Not Found</d:status></d:propstat>
                          </d:response>
                        </d:multistatus>
                        """);
                return;
            }
            if ("/dav/我的坚果云/knowledge-interview/backups/".equals(path)) {
                writeXml(exchange, 207, """
                        <?xml version="1.0" encoding="utf-8"?>
                        <d:multistatus xmlns:d="DAV:">
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/backups/database/</d:href>
                            <d:propstat><d:prop><d:displayname>database</d:displayname><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                          </d:response>
                        </d:multistatus>
                        """);
                return;
            }
            if ("/dav/我的坚果云/knowledge-interview/backups/database/".equals(path)) {
                writeXml(exchange, 207, """
                        <?xml version="1.0" encoding="utf-8"?>
                        <d:multistatus xmlns:d="DAV:">
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/backups/database/knowledge%202026.sql</d:href>
                            <d:propstat><d:prop><d:getcontentlength>4096</d:getcontentlength><d:getcontenttype>application/sql</d:getcontenttype><d:getlastmodified>Tue, 01 Dec 2026 10:30:00 GMT</d:getlastmodified><d:getetag>"e2"</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                          </d:response>
                        </d:multistatus>
                        """);
                return;
            }
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });

        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        JianguoyunDirectoryListing listing = gateway.listFiles(credential, "");

        assertTrue(listing.exists());
        assertFalse(listing.truncated());
        assertEquals("/我的坚果云/knowledge-interview", listing.basePath());
        assertEquals(2, listing.files().size());

        JianguoyunRemoteFile newest = listing.files().get(0);
        assertEquals("knowledge 2026.sql", newest.fileName());
        assertEquals("backups/database/knowledge 2026.sql", newest.relativePath());
        assertEquals(4096L, newest.sizeBytes());
        assertEquals(Instant.parse("2026-12-01T10:30:00Z"), newest.lastModified());

        JianguoyunRemoteFile older = listing.files().get(1);
        assertEquals("readme+notes.md", older.fileName());
        assertEquals("readme+notes.md", older.relativePath());
        assertEquals(128L, older.sizeBytes());
    }

    @Test
    void returnsEmptyNonExistingListingWhenDirectoryReturns404() {
        server.createContext("/dav/", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        JianguoyunDirectoryListing listing = gateway.listFiles(credential, "backups/database");
        assertFalse(listing.exists());
        assertFalse(listing.truncated());
        assertTrue(listing.files().isEmpty());
        assertEquals("backups/database", listing.directory());
    }

    @Test
    void translatesAuthAndRateLimitErrorsWhenListingFiles() {
        server.createContext("/dav/", exchange -> {
            exchange.sendResponseHeaders(429, -1);
            exchange.close();
        });
        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        JianguoyunAuthException ex = assertThrows(JianguoyunAuthException.class, () -> gateway.listFiles(credential, ""));
        assertEquals(ErrorCode.ACCESS_DENIED, ex.errorCode());
    }

    @Test
    void throwsWebDavErrorWhenListingReturnsInvalidXml() {
        server.createContext("/dav/", exchange -> writeXml(exchange, 207, "<not-valid-xml"));
        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        JianguoyunAuthException ex = assertThrows(JianguoyunAuthException.class, () -> gateway.listFiles(credential, ""));
        assertEquals(ErrorCode.WEBDAV_ERROR, ex.errorCode());
    }

    @Test
    void truncatesWhenDepthLimitExceeded() {
        server.createContext("/dav/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String next = path + "sub/";
            String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:multistatus xmlns:d=\"DAV:\">"
                    + "<d:response><d:href>" + next + "</d:href>"
                    + "<d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>"
                    + "</d:response></d:multistatus>";
            writeXml(exchange, 207, xml);
        });
        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        JianguoyunDirectoryListing listing = gateway.listFiles(credential, "");
        assertTrue(listing.exists());
        assertTrue(listing.truncated());
    }

    @Test
    void truncatesWhenListTimeBudgetExceeded() {
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        AtomicBoolean subdirRequested = new AtomicBoolean(false);
        HttpClientJianguoyunWebDavGateway budgetedGateway = new HttpClientJianguoyunWebDavGateway(
                HttpClient.newHttpClient(),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofMillis(100),
                clock::get
        );
        server.createContext("/dav/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if ("/dav/我的坚果云/knowledge-interview/".equals(path)) {
                // 模拟根目录请求耗时超过 100ms 总预算
                clock.addAndGet(Duration.ofMillis(150).toNanos());
                writeXml(exchange, 207, """
                        <?xml version="1.0" encoding="utf-8"?>
                        <d:multistatus xmlns:d="DAV:">
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/root.sql</d:href>
                            <d:propstat><d:prop><d:displayname>root.sql</d:displayname><d:getcontentlength>512</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                          </d:response>
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/backups/</d:href>
                            <d:propstat><d:prop><d:displayname>backups</d:displayname><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                          </d:response>
                        </d:multistatus>
                        """);
                return;
            }
            subdirRequested.set(true);
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });

        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        JianguoyunDirectoryListing listing = budgetedGateway.listFiles(credential, "");

        assertTrue(listing.exists());
        assertTrue(listing.truncated());
        assertFalse(subdirRequested.get());
        assertEquals(1, listing.files().size());
        assertEquals("root.sql", listing.files().get(0).fileName());
    }

    @Test
    void truncatesWhenSubdirectoryTimesOutWithinBudget() {
        HttpClientJianguoyunWebDavGateway budgetedGateway = new HttpClientJianguoyunWebDavGateway(
                HttpClient.newHttpClient(),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofMillis(120),
                System::nanoTime
        );
        server.createContext("/dav/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if ("/dav/我的坚果云/knowledge-interview/".equals(path)) {
                writeXml(exchange, 207, """
                        <?xml version="1.0" encoding="utf-8"?>
                        <d:multistatus xmlns:d="DAV:">
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/root.sql</d:href>
                            <d:propstat><d:prop><d:displayname>root.sql</d:displayname><d:getcontentlength>64</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                          </d:response>
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/slow/</d:href>
                            <d:propstat><d:prop><d:displayname>slow</d:displayname><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                          </d:response>
                        </d:multistatus>
                        """);
                return;
            }
            try {
                Thread.sleep(400);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });

        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        JianguoyunDirectoryListing listing = budgetedGateway.listFiles(credential, "");

        assertTrue(listing.exists());
        assertTrue(listing.truncated());
        assertEquals(1, listing.files().size());
        assertEquals("root.sql", listing.files().get(0).fileName());
    }

    @Test
    void throwsWhenRootDirectoryTimesOut() {
        HttpClientJianguoyunWebDavGateway shortTimeoutGateway = new HttpClientJianguoyunWebDavGateway(
                HttpClient.newHttpClient(),
                Duration.ofMillis(100),
                Duration.ofMillis(100),
                Duration.ofMillis(100),
                System::nanoTime
        );
        server.createContext("/dav/", exchange -> {
            try {
                Thread.sleep(350);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(207, -1);
            exchange.close();
        });

        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        JianguoyunAuthException ex = assertThrows(JianguoyunAuthException.class, () -> shortTimeoutGateway.listFiles(credential, ""));
        assertEquals(ErrorCode.WEBDAV_ERROR, ex.errorCode());
    }

    @Test
    void mergesMultipleOkPropstatBlocksAndIgnoresNonOk() {
        server.createContext("/dav/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if ("/dav/我的坚果云/knowledge-interview/".equals(path)) {
                writeXml(exchange, 207, """
                        <?xml version="1.0" encoding="utf-8"?>
                        <d:multistatus xmlns:d="DAV:">
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/split-backup.sql</d:href>
                            <d:propstat>
                              <d:prop><d:displayname>split-backup.sql</d:displayname><d:getcontentlength>2048</d:getcontentlength></d:prop>
                              <d:status>HTTP/1.1 200 OK</d:status>
                            </d:propstat>
                            <d:propstat>
                              <d:prop><d:getcontenttype>application/sql</d:getcontenttype><d:getlastmodified>Tue, 01 Dec 2026 09:00:00 GMT</d:getlastmodified><d:getetag>"e-split"</d:getetag></d:prop>
                              <d:status>HTTP/1.1 200 OK</d:status>
                            </d:propstat>
                            <d:propstat>
                              <d:prop><d:getcontenttype>wrong/type</d:getcontenttype><d:getcontentlength>99999</d:getcontentlength></d:prop>
                              <d:status>HTTP/1.1 404 Not Found</d:status>
                            </d:propstat>
                          </d:response>
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/split-dir/</d:href>
                            <d:propstat>
                              <d:prop><d:displayname>split-dir</d:displayname></d:prop>
                              <d:status>HTTP/1.1 200 OK</d:status>
                            </d:propstat>
                            <d:propstat>
                              <d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop>
                              <d:status>HTTP/1.1 200 OK</d:status>
                            </d:propstat>
                          </d:response>
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/non-200.sql</d:href>
                            <d:propstat>
                              <d:prop><d:displayname>non-200.sql</d:displayname></d:prop>
                              <d:status>HTTP/1.1 2000 Weird</d:status>
                            </d:propstat>
                          </d:response>
                        </d:multistatus>
                        """);
                return;
            }
            if ("/dav/我的坚果云/knowledge-interview/split-dir/".equals(path)) {
                writeXml(exchange, 207, """
                        <?xml version="1.0" encoding="utf-8"?>
                        <d:multistatus xmlns:d="DAV:">
                          <d:response>
                            <d:href>/dav/%E6%88%91%E7%9A%84%E5%9D%9A%E6%9E%9C%E4%BA%91/knowledge-interview/split-dir/nested.sql</d:href>
                            <d:propstat><d:prop><d:displayname>nested.sql</d:displayname><d:getcontentlength>32</d:getcontentlength></d:prop><d:status>HTTP/2 200</d:status></d:propstat>
                          </d:response>
                        </d:multistatus>
                        """);
                return;
            }
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });

        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        JianguoyunDirectoryListing listing = gateway.listFiles(credential, "");

        assertTrue(listing.exists());
        assertFalse(listing.truncated());
        assertEquals(2, listing.files().size());

        JianguoyunRemoteFile merged = listing.files().get(0);
        assertEquals("split-backup.sql", merged.fileName());
        assertEquals(2048L, merged.sizeBytes());
        assertEquals("application/sql", merged.contentType());
        assertEquals(Instant.parse("2026-12-01T09:00:00Z"), merged.lastModified());
        assertEquals("\"e-split\"", merged.etag());

        assertEquals("split-dir/nested.sql", listing.files().get(1).relativePath());
    }
    @Test
    void downloadsFileAsStreamWithHeadersAndChineseFileName() throws Exception {
        byte[] payload = "-- sql backup content\nSELECT 1;\n".getBytes(StandardCharsets.UTF_8);
        server.createContext("/dav/", exchange -> {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getPath();
            assertEquals("/dav/我的坚果云/knowledge-interview/backups/database/备份 2026.sql", path);
            if ("PROPFIND".equals(method)) {
                assertEquals("0", exchange.getRequestHeaders().getFirst("Depth"));
                writeXml(exchange, 207, "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:multistatus xmlns:d=\"DAV:\"><d:response><d:propstat><d:prop><d:getcontentlength>" + payload.length + "</d:getcontentlength><d:getcontenttype>application/sql</d:getcontenttype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>");
                return;
            }
            if ("GET".equals(method)) {
                exchange.getResponseHeaders().add("Content-Type", "application/sql; charset=utf-8");
                exchange.sendResponseHeaders(200, payload.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(payload);
                }
                return;
            }
            exchange.sendResponseHeaders(405, -1);
            exchange.close();
        });

        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        try (JianguoyunDownloadStream stream = gateway.openDownload(credential, "backups/database/备份 2026.sql")) {
            assertEquals("备份 2026.sql", stream.fileName());
            assertEquals("backups/database/备份 2026.sql", stream.relativePath());
            assertEquals("application/sql; charset=utf-8", stream.contentType());
            assertEquals(payload.length, stream.contentLength());
            assertArrayEquals(payload, stream.inputStream().readAllBytes());
        }
    }

    @Test
    void rejectsDownloadingCollectionDirectory() {
        AtomicBoolean getInvoked = new AtomicBoolean(false);
        server.createContext("/dav/", exchange -> {
            if ("GET".equals(exchange.getRequestMethod())) {
                getInvoked.set(true);
            }
            writeXml(exchange, 207, """
                    <?xml version="1.0" encoding="utf-8"?>
                    <d:multistatus xmlns:d="DAV:">
                      <d:response>
                        <d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>
                      </d:response>
                    </d:multistatus>
                    """);
        });
        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        JianguoyunAuthException ex = assertThrows(JianguoyunAuthException.class,
                () -> gateway.openDownload(credential, "backups/database"));
        assertEquals(ErrorCode.INVALID_FILE, ex.errorCode());
        assertFalse(getInvoked.get());
    }

    @Test
    void translatesNotFoundOnDownload() {
        server.createContext("/dav/", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        JianguoyunAuthException ex = assertThrows(JianguoyunAuthException.class,
                () -> gateway.openDownload(credential, "backups/database/missing.sql"));
        assertEquals(ErrorCode.FILE_NOT_FOUND, ex.errorCode());
    }
    @Test
    void followsCrossOriginRedirectWithoutLeakingAuthorizationHeader() throws Exception {
        byte[] payload = "cross-origin-backup-data".getBytes(StandardCharsets.UTF_8);
        AtomicReference<String> targetAuthHeader = new AtomicReference<>("UNSET");
        HttpServer cdnServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        cdnServer.createContext("/signed/backup.sql", exchange -> {
            targetAuthHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getResponseHeaders().add("Content-Type", "application/sql");
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        cdnServer.start();
        try {
            String cdnUrl = "http://127.0.0.1:" + cdnServer.getAddress().getPort() + "/signed/backup.sql";
            server.createContext("/dav/", exchange -> {
                if ("PROPFIND".equals(exchange.getRequestMethod())) {
                    writeXml(exchange, 207, "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:multistatus xmlns:d=\"DAV:\"><d:response><d:propstat><d:prop><d:getcontentlength>" + payload.length + "</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>");
                    return;
                }
                exchange.getResponseHeaders().add("Location", cdnUrl);
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
            });

            JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "secret-app-pass", "/我的坚果云/knowledge-interview");
            try (JianguoyunDownloadStream stream = gateway.openDownload(credential, "backups/database/backup.sql")) {
                assertArrayEquals(payload, stream.inputStream().readAllBytes());
            }
            assertNull(targetAuthHeader.get(), "跨域重定向不得透传 Basic Authorization 请求头");
        } finally {
            cdnServer.stop(0);
        }
    }

    @Test
    void followsSameOriginRedirectPreservingAuthorizationHeader() throws Exception {
        byte[] payload = "same-origin-backup".getBytes(StandardCharsets.UTF_8);
        AtomicReference<String> redirectedAuth = new AtomicReference<>();
        server.createContext("/dav/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if ("PROPFIND".equals(exchange.getRequestMethod())) {
                writeXml(exchange, 207, "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:multistatus xmlns:d=\"DAV:\"><d:response><d:propstat><d:prop><d:getcontentlength>" + payload.length + "</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>");
                return;
            }
            if ("/dav/relocated/backup.sql".equals(path)) {
                redirectedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                exchange.sendResponseHeaders(200, payload.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(payload);
                }
                return;
            }
            exchange.getResponseHeaders().add("Location", "/dav/relocated/backup.sql");
            exchange.sendResponseHeaders(307, -1);
            exchange.close();
        });

        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        try (JianguoyunDownloadStream stream = gateway.openDownload(credential, "backups/database/backup.sql")) {
            assertArrayEquals(payload, stream.inputStream().readAllBytes());
        }
        assertEquals(credential.basicAuthorizationHeader(), redirectedAuth.get());
    }

    @Test
    void rejectsExcessiveRedirectsOnDownload() {
        server.createContext("/dav/", exchange -> {
            if ("PROPFIND".equals(exchange.getRequestMethod())) {
                writeXml(exchange, 207, "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:multistatus xmlns:d=\"DAV:\"/>");
                return;
            }
            exchange.getResponseHeaders().add("Location", exchange.getRequestURI().getRawPath());
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        JianguoyunCredential credential = new JianguoyunCredential(baseUrl, "u@qq.com", "pass", "/我的坚果云/knowledge-interview");
        JianguoyunAuthException ex = assertThrows(JianguoyunAuthException.class,
                () -> gateway.openDownload(credential, "backups/database/loop.sql"));
        assertEquals(ErrorCode.WEBDAV_ERROR, ex.errorCode());
    }
    private static void writeXml(com.sun.net.httpserver.HttpExchange exchange, int status, String xml) throws IOException {
        byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/xml; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
