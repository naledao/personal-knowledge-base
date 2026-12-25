package com.example.backend.knowledge.search.infrastructure.hybrid;

import com.example.backend.knowledge.search.application.HybridEmbedding;
import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

public class OpenAiHybridEmbedding implements HybridEmbedding {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.example.backend.shared.application.Observability observations = com.example.backend.shared.application.Observability.NOOP;
    private final RestClient searchClient;
    private final RestClient syncClient;
    private final HybridSearchProperties.Ollama config;
    private final String apiKey;
    private final int maxInputChars;

    public OpenAiHybridEmbedding(HybridSearchProperties properties) {
        config = properties.ollama();
        apiKey = properties.embeddingApiKey();
        maxInputChars = properties.embeddingMaxInputChars();
        String baseUrl = config.baseUrl().replaceAll("/+$", "");
        if (!baseUrl.endsWith("/v1")) {
            baseUrl += "/v1";
        }
        searchClient = HybridClientConfiguration.searchClient(baseUrl);
        syncClient = HybridClientConfiguration.syncClient(baseUrl);
    }

    public record Response(List<Item> data) {}
    public record Item(List<Double> embedding) {}

    // 按 Unicode 码点截断，避免拆开 UTF-16 代理对。
    private static String truncate(String text, int limit) {
        int count = text.codePointCount(0, text.length());
        return count <= limit ? text : text.substring(0, text.offsetByCodePoints(0, limit));
    }

    private List<Double> embed(RestClient client, String text, String kind) {
        observations.histogram("embedding_input_chars", text.codePointCount(0, text.length()), "kind", kind);
        String input = truncate(text, maxInputChars); if (!input.equals(text)) observations.count("embedding_truncate_total", 1, "kind", kind);
        for (int attempt = 0; ; attempt++) {
            Response response;
            try {
                response = client.post().uri("/embeddings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .headers(headers -> {
                            if (apiKey != null && !apiKey.isBlank()) {
                                headers.setBearerAuth(apiKey);
                            }
                        })
                        .body(Map.of("model", config.model(), "input", input))
                        .retrieve().body(Response.class);
            } catch (RestClientResponseException e) {
                int status = e.getStatusCode().value();
                int length = input.codePointCount(0, input.length());
                // 仅针对服务端明确报告的输入超长错误减半重试，最多两次。
                if (attempt < 2 && length > 1 && (status == 400 || status == 500)
                        && e.getResponseBodyAsString().contains("too large to process")) {
                    observations.count("embedding_retry_total", 1, "kind", kind); observations.count("embedding_truncate_total", 1, "kind", kind); input = truncate(input, length / 2);
                    continue;
                }
                // 不传播响应体、请求头或原始异常，防止服务端回显密钥。
                throw new IllegalStateException("OpenAI 向量请求失败，HTTP " + status);
            } catch (RuntimeException e) {
                throw new IllegalStateException("OpenAI 向量请求或响应解析失败：" + e.getClass().getSimpleName());
            }
            if (response == null || response.data() == null || response.data().size() != 1
                    || response.data().get(0) == null) {
                throw new IllegalStateException("OpenAI 未返回有效向量");
            }
            List<Double> vector = response.data().get(0).embedding();
            if (vector == null || vector.size() != config.dimensions()
                    || vector.stream().anyMatch(v -> v == null || !Double.isFinite(v))
                    || vector.stream().allMatch(v -> v == 0)) {
                throw new IllegalStateException("OpenAI 向量维度或数值不合法");
            }
            return vector;
        }
    }

    @Override public List<Double> query(String text) {
        return observations.measure("pkb/embedding/query", "embedding", "kind", "query", () -> embed(searchClient, config.queryPrefix() + text, "query"));
    }

    @Override public List<Double> document(String text) {
        return observations.measure("pkb/embedding/document", "embedding", "kind", "document", () -> embed(syncClient, config.documentPrefix() + text, "document"));
    }

    @Override public String contentHash(HybridQuestion question) {
        // 区分提供方及截断配置，避免复用旧模型生成的向量。
        return question.contentHash("openai:" + maxInputChars + ":" + config.model(),
                config.dimensions(), config.queryPrefix(), config.documentPrefix());
    }
}
