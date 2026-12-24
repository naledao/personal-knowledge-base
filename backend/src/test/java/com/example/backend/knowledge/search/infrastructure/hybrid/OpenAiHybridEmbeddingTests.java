package com.example.backend.knowledge.search.infrastructure.hybrid;

import com.example.backend.knowledge.search.application.HybridEmbedding;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.junit.jupiter.api.Assertions.*;

class OpenAiHybridEmbeddingTests {
    private HttpServer server;
    private String baseUrl;
    private final List<Request> requests = Collections.synchronizedList(new ArrayList<>());
    private final List<Reply> replies = Collections.synchronizedList(new ArrayList<>());
    private static final String KEY = "test-only-secret";
    private static final String TOO_LONG = "{\"error\":{\"code\":500,\"message\":\"input (1117 tokens) is too large to process. increase the physical batch size (current batch size: 1024)\",\"type\":\"server_error\"}}";
    private record Request(String method, String path, String authorization, String body) {}
    private record Reply(int status, String body) {}

    @BeforeEach void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                        exchange.getRequestHeaders().getFirst("Authorization"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                Reply reply = replies.isEmpty() ? new Reply(500, "unexpected request") : replies.remove(0);
                byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(reply.status(), body.length);
                exchange.getResponseBody().write(body);
            } finally {
                exchange.close();
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach void stopServer() { server.stop(0); }

    private OpenAiHybridEmbedding client(String suffix, String key, int maxChars) {
        return new OpenAiHybridEmbedding(new HybridSearchProperties(true, null,
                new HybridSearchProperties.Ollama(baseUrl + suffix, "bge-m3", 1024, "", ""),
                "openai", key, maxChars));
    }

    private void success(int dimensions) {
        replies.add(new Reply(200, "{\"data\":[{\"embedding\":[" + String.join(",", Collections.nCopies(dimensions, "0.5")) + "]}]}"));
    }

    @Test void protocolAndUrlNormalization() {
        for (String suffix : List.of("", "/", "/v1", "/v1/")) {
            success(1024);
            assertEquals(Collections.nCopies(1024, 0.5), client(suffix, KEY, 900).query("Redis"));
            Request request = requests.get(requests.size() - 1);
            assertEquals("POST", request.method());
            assertEquals("/v1/embeddings", request.path());
            assertEquals("Bearer " + KEY, request.authorization());
            assertTrue(request.body().contains("\"model\":\"bge-m3\""));
            assertTrue(request.body().contains("\"input\":\"Redis\""));
            assertFalse(request.body().contains("truncate"));
        }
    }

    @Test void truncatesUnicodeAndOmitsEmptyAuthorization() {
        success(1024);
        client("", "", 3).document("ab😀尾");
        assertNull(requests.get(0).authorization());
        assertTrue(requests.get(0).body().contains("\"input\":\"ab😀\""));
        success(1024);
        client("", null, 900).query("中文");
        assertNull(requests.get(1).authorization());
        assertTrue(requests.get(1).body().contains("\"input\":\"中文\""));
    }

    @Test void rejectsWrongDimensions() {
        success(768);
        assertTrue(assertThrows(IllegalStateException.class,
                () -> client("", KEY, 900).query("query")).getMessage().contains("维度"));
        assertEquals(1, requests.size());
    }

    @Test void halvesOnExplicitLengthErrorAndSucceeds() {
        replies.add(new Reply(500, TOO_LONG));
        replies.add(new Reply(400, TOO_LONG));
        success(1024);
        assertEquals(1024, client("", KEY, 8).document("abcdefghijk").size());
        assertEquals(3, requests.size());
        assertTrue(requests.get(0).body().contains("\"input\":\"abcdefgh\""));
        assertTrue(requests.get(1).body().contains("\"input\":\"abcd\""));
        assertTrue(requests.get(2).body().contains("\"input\":\"ab\""));
    }

    @Test void stopsAfterTwoRetries() {
        for (int i = 0; i < 3; i++) replies.add(new Reply(500, TOO_LONG));
        assertThrows(IllegalStateException.class, () -> client("", KEY, 900).query("abcdefgh"));
        assertEquals(3, requests.size());
    }

    @Test void ordinaryErrorsDoNotRetryOrExposeSecret() {
        for (int status : List.of(401, 500)) {
            replies.add(new Reply(status, "{\"error\":\"" + KEY + "\"}"));
            int before = requests.size();
            var error = assertThrows(IllegalStateException.class, () -> client("", KEY, 900).query("abcdefgh"));
            assertEquals(before + 1, requests.size());
            assertTrue(error.getMessage().contains(Integer.toString(status)));
            assertFalse(error.toString().contains(KEY));
            assertNull(error.getCause());
        }
    }

    @Test void malformedResponseReportsExceptionTypeWithoutExposingSecret() {
        replies.add(new Reply(200, "invalid JSON " + KEY));
        var error = assertThrows(IllegalStateException.class, () -> client("", KEY, 900).query("query"));
        assertEquals("OpenAI 向量请求或响应解析失败：RestClientException", error.getMessage());
        assertFalse(error.toString().contains(KEY));
        assertNull(error.getCause());
        assertEquals(1, requests.size());
    }

    @Test void selectsProviderAndRejectsInvalidConfiguration() {
        var runner = new ApplicationContextRunner().withUserConfiguration(HybridClientConfiguration.class)
                .withPropertyValues("search.hybrid.enabled=true", "search.hybrid.ollama.base-url=" + baseUrl,
                        "search.hybrid.ollama.model=bge-m3", "search.hybrid.ollama.dimensions=1024");
        runner.run(context -> {
            assertInstanceOf(OllamaHybridEmbedding.class, context.getBean(HybridEmbedding.class));
            assertEquals(900, context.getBean(HybridSearchProperties.class).embeddingMaxInputChars());
        });
        runner.withPropertyValues("search.hybrid.embedding-provider=openai", "search.hybrid.embedding-api-key=" + KEY)
                .run(context -> {
                    assertInstanceOf(OpenAiHybridEmbedding.class, context.getBean(HybridEmbedding.class));
                    assertFalse(context.getBean(HybridSearchProperties.class).toString().contains(KEY));
                });
        runner.withPropertyValues("search.hybrid.embedding-provider=invalid").run(context -> {
            Throwable failure = context.getStartupFailure();
            assertNotNull(failure);
            while (failure.getCause() != null) failure = failure.getCause();
            assertTrue(failure.getMessage().contains("embedding-provider"));
        });
    }
}
