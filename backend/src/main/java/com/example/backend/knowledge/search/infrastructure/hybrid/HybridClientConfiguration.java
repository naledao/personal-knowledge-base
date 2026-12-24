package com.example.backend.knowledge.search.infrastructure.hybrid;

import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Bean;
import com.example.backend.knowledge.search.application.HybridEmbedding;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
@EnableConfigurationProperties(HybridSearchProperties.class)
public class HybridClientConfiguration {
    @Bean
    HybridEmbedding hybridEmbedding(HybridSearchProperties properties) {
        return switch (properties.embeddingProvider()) {
            case "ollama" -> new OllamaHybridEmbedding(properties);
            case "openai" -> new OpenAiHybridEmbedding(properties);
            default -> throw new IllegalArgumentException("不支持的向量提供方");
        };
    }
    /** 检索快速失败，同步允许较长的模型推理及索引写入时间。 */
    static RestClient searchClient(String url) { return client(url, 5); }
    static RestClient syncClient(String url) { return client(url, 60); }

    private static RestClient client(String url, int readTimeoutSeconds) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(readTimeoutSeconds));
        return RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }
}
