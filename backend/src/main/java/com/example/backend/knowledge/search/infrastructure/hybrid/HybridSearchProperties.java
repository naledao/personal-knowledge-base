package com.example.backend.knowledge.search.infrastructure.hybrid;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix="search.hybrid")
public record HybridSearchProperties(boolean enabled, Es es, Ollama ollama) {
    public record Es(String url, String index) {}
    public record Ollama(String baseUrl, String model, int dimensions, String queryPrefix, String documentPrefix) {
        public Ollama {
            queryPrefix = queryPrefix == null ? "" : queryPrefix;
            documentPrefix = documentPrefix == null ? "" : documentPrefix;
        }
    }
}
