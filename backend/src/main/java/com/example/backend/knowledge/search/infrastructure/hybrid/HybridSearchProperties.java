package com.example.backend.knowledge.search.infrastructure.hybrid;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix="search.hybrid")
public record HybridSearchProperties(boolean enabled, Es es, Ollama ollama,
        @DefaultValue("ollama") String embeddingProvider,
        String embeddingApiKey,
        @DefaultValue("900") int embeddingMaxInputChars) {
    public HybridSearchProperties {
        if (!"ollama".equals(embeddingProvider) && !"openai".equals(embeddingProvider)) {
            throw new IllegalArgumentException("search.hybrid.embedding-provider 必须为 ollama 或 openai");
        }
        if ("openai".equals(embeddingProvider) && embeddingMaxInputChars <= 0) {
            throw new IllegalArgumentException("search.hybrid.embedding-max-input-chars 必须大于 0");
        }
    }

    // 避免配置对象的字符串表示泄露 API Key。
    @Override public String toString() {
        return "HybridSearchProperties[enabled=" + enabled + ", embeddingProvider=" + embeddingProvider + "]";
    }
    public record Es(String url, String index, String username, String password) {
        public Es {
            username = username == null ? "" : username;
            password = password == null ? "" : password;
            if (username.isBlank() != password.isBlank()) {
                throw new IllegalArgumentException("search.hybrid.es.username 与 password 必须同时配置或同时留空");
            }
        }
        public boolean hasCredentials() { return !username.isBlank(); }
        // 独立打印 ES 配置时也不得暴露凭据。
        @Override public String toString() { return "Es[credentialsConfigured=" + hasCredentials() + "]"; }
    }
    public record Ollama(String baseUrl, String model, int dimensions, String queryPrefix, String documentPrefix) {
        public Ollama {
            queryPrefix = queryPrefix == null ? "" : queryPrefix;
            documentPrefix = documentPrefix == null ? "" : documentPrefix;
        }
    }
}
