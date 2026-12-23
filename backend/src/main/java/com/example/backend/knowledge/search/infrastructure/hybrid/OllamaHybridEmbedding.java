package com.example.backend.knowledge.search.infrastructure.hybrid;

import com.example.backend.knowledge.search.application.HybridEmbedding;
import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
public class OllamaHybridEmbedding implements HybridEmbedding {
    private final RestClient searchClient;
    private final RestClient syncClient;
    private final HybridSearchProperties.Ollama config;
    public OllamaHybridEmbedding(HybridSearchProperties properties) {
        config = properties.ollama();
        searchClient = HybridClientConfiguration.searchClient(config.baseUrl());
        syncClient = HybridClientConfiguration.syncClient(config.baseUrl());
    }
    public record Response(List<List<Double>> embeddings) {}
    private List<Double> embed(RestClient client, String text) {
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
    public List<Double> query(String text) { return embed(searchClient, config.queryPrefix() + text); }
    public List<Double> document(String text) { return embed(syncClient, config.documentPrefix() + text); }
    public String contentHash(HybridQuestion question) {
        return question.contentHash(config.model(), config.dimensions(), config.queryPrefix(), config.documentPrefix());
    }
}
