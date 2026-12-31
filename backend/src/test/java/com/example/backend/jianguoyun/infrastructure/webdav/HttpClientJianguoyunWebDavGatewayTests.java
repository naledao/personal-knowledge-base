package com.example.backend.jianguoyun.infrastructure.webdav;

import static org.junit.jupiter.api.Assertions.*;

import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException.ErrorCode;
import com.example.backend.jianguoyun.domain.model.JianguoyunConnectionCheckResult;
import com.example.backend.jianguoyun.domain.model.JianguoyunCredential;
import com.example.backend.jianguoyun.domain.model.JianguoyunDirectoryListing;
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

    private static void writeXml(com.sun.net.httpserver.HttpExchange exchange, int status, String xml) throws IOException {
        byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/xml; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
