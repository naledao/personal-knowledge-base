package com.example.backend.knowledge.search.infrastructure.hybrid;

import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.junit.jupiter.api.Assertions.*;

class ElasticsearchHybridIndexTests {
    private static final String USER = "测试用户";
    private static final String PASSWORD = "test-only-password";
    private static final String AUTH = "Basic " + Base64.getEncoder().encodeToString((USER + ":" + PASSWORD).getBytes(StandardCharsets.UTF_8));
    private record Request(String method, String path, String auth, String body) {}

    private HybridSearchProperties properties(String url, String user, String password) {
        return new HybridSearchProperties(true, new HybridSearchProperties.Es(url, "questions", user, password),
                new HybridSearchProperties.Ollama(url, "model", 1024, "", ""), "ollama", null, 900);
    }

    @Test void authenticatesAllOperations() throws Exception { verifyOperations(USER, PASSWORD, AUTH); }
    @Test void anonymousRequestsHaveNoAuthorization() throws Exception { verifyOperations("", "", null); }

    private void verifyOperations(String user, String password, String expectedAuth) throws Exception {
        var requests = Collections.synchronizedList(new ArrayList<Request>());
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                String method = exchange.getRequestMethod();
                String path = exchange.getRequestURI().getPath();
                requests.add(new Request(method, path, exchange.getRequestHeaders().getFirst("Authorization"),
                        new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
                if (method.equals("HEAD")) { exchange.sendResponseHeaders(404, -1); return; }
                int status = method.equals("DELETE") ? 404 : 200;
                String json = path.endsWith("_count") ? "{\"count\":3000000000}" : path.endsWith("_search") ? "{\"hits\":{\"hits\":[{\"_id\":\"1\",\"_score\":1.0}]}}" : "{}";
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
            } finally { exchange.close(); }
        });
        server.start();
        try {
            var index = new ElasticsearchHybridIndex(properties("http://127.0.0.1:" + server.getAddress().getPort(), user, password));
            index.initialize();
            index.upsert(new HybridQuestion(1, "title", "summary", "answer"), "hash", List.of(0.5));
            index.delete(1);
            index.refresh();
            assertEquals(List.of(1L), index.keyword("title", List.of(1L)));
            assertEquals(List.of(1L), index.semantic(List.of(0.5), List.of(1L)));
            assertEquals(3000000000L, index.count());
            assertEquals(List.of("HEAD /questions", "PUT /questions", "PUT /questions/_doc/1", "DELETE /questions/_doc/1", "POST /questions/_refresh", "POST /questions/_search", "POST /questions/_search", "GET /questions/_count"), requests.stream().map(r -> r.method() + " " + r.path()).toList());
            for (Request request : requests) assertEquals(expectedAuth, request.auth());
            String mapping = requests.get(1).body();
            assertTrue(mapping.contains("ik_max_word"));
            assertTrue(mapping.contains("ik_smart"));
            assertTrue(mapping.contains("\"dims\":1024"));
        } finally { server.stop(0); }
    }

    @Test void rejectsPartialCredentialsWithoutLeakingPassword() {
        var runner = new ApplicationContextRunner().withUserConfiguration(HybridClientConfiguration.class)
                .withPropertyValues("search.hybrid.enabled=true", "search.hybrid.ollama.base-url=http://localhost:11434", "search.hybrid.ollama.model=model", "search.hybrid.ollama.dimensions=1024", "search.hybrid.es.url=http://localhost:9200");
        for (String property : List.of("search.hybrid.es.username=" + USER, "search.hybrid.es.password=" + PASSWORD)) {
            runner.withPropertyValues(property).run(context -> {
                Throwable failure = context.getStartupFailure();
                assertNotNull(failure);
                while (failure.getCause() != null) failure = failure.getCause();
                assertTrue(failure.getMessage().contains("必须同时配置"));
                assertFalse(failure.getMessage().contains(PASSWORD));
            });
        }
        var config = properties("http://localhost:9200", USER, PASSWORD);
        assertFalse(config.toString().contains(PASSWORD));
        assertFalse(config.es().toString().contains(PASSWORD));
    }

    @Test void missingIndexCountIsZero() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/questions/_count", exchange -> {
            try { exchange.sendResponseHeaders(404, -1); }
            finally { exchange.close(); }
        });
        server.start();
        try {
            var index = new ElasticsearchHybridIndex(properties("http://127.0.0.1:" + server.getAddress().getPort(), USER, PASSWORD));
            assertEquals(0L, index.count());
        } finally { server.stop(0); }
    }

    @Test void serverErrorsDoNotExposeCredentials() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                byte[] body = (PASSWORD + " " + AUTH).getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(401, body.length);
                exchange.getResponseBody().write(body);
            } finally { exchange.close(); }
        });
        server.start();
        try {
            var index = new ElasticsearchHybridIndex(properties("http://127.0.0.1:" + server.getAddress().getPort(), USER, PASSWORD));
            var error = assertThrows(IllegalStateException.class, index::count);
            assertTrue(error.getMessage().contains("401"));
            assertFalse(error.toString().contains(PASSWORD));
            assertFalse(error.toString().contains(AUTH));
            assertNull(error.getCause());
        } finally { server.stop(0); }
    }
}
