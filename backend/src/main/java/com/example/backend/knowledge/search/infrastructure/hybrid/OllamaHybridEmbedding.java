package com.example.backend.knowledge.search.infrastructure.hybrid;

import com.example.backend.knowledge.search.application.HybridEmbedding;
import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import java.util.List;
import java.util.Map;
import org.springframework.web.client.RestClient;

public class OllamaHybridEmbedding implements HybridEmbedding {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.example.backend.shared.application.Observability observations = com.example.backend.shared.application.Observability.NOOP;
    private final RestClient searchClient;
    private final RestClient syncClient;
    private final HybridSearchProperties.Ollama config;
    public OllamaHybridEmbedding(HybridSearchProperties properties) {
        config = properties.ollama();
        searchClient = HybridClientConfiguration.searchClient(config.baseUrl());
        syncClient = HybridClientConfiguration.syncClient(config.baseUrl());
    }
    public record Response(List<List<Double>> embeddings) {}
    private List<Double> embed(RestClient client, String text, String kind) {
        observations.histogram("embedding_input_chars", text.codePointCount(0, text.length()), "kind", kind);
        Response response = client.post().uri("/api/embed").body(Map.of("model", config.model(), "input", text, "truncate", true)).retrieve().body(Response.class);
        if (response == null || response.embeddings() == null || response.embeddings().size() != 1) {
            throw new IllegalStateException("Ollama 未返回有效向量");
        }
        List<Double> vector = response.embeddings().get(0);
        if (vector == null || vector.size() != config.dimensions() || vector.stream().anyMatch(v -> v == null || !Double.isFinite(v)) || vector.stream().allMatch(v -> v == 0)) {
            throw new IllegalStateException("Ollama 向量维度或数值不合法");
        }
        return vector;
    }
    public List<Double> query(String text) { return observations.measure("pkb/embedding/query", "embedding", "kind", "query", () -> embed(searchClient, config.queryPrefix() + text, "query")); }
    public List<Double> document(String text) { return observations.measure("pkb/embedding/document", "embedding", "kind", "document", () -> embed(syncClient, config.documentPrefix() + text, "document")); }
    public String contentHash(HybridQuestion question) {
        return question.contentHash(config.model(), config.dimensions(), config.queryPrefix(), config.documentPrefix());
    }
}
