package com.example.backend.knowledge.search.infrastructure.hybrid;

import java.time.Duration;
import java.nio.charset.StandardCharsets;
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

    static RestClient esClient(HybridSearchProperties.Es es, int readTimeoutSeconds) {
        var builder = client(es.url(), readTimeoutSeconds).mutate();
        if (es.hasCredentials()) {
            builder.defaultHeaders(headers -> headers.setBasicAuth(es.username(), es.password(), StandardCharsets.UTF_8));
        }
        // 丢弃服务端错误正文及原始异常，防止凭据被回显到业务日志。
        builder.defaultStatusHandler(status -> status.isError(),
                (request, response) -> {
                    int status = response.getStatusCode().value();
                    if (status == 404) throw new EsNotFoundException();
                    throw new IllegalStateException("ES 请求失败，HTTP " + status);
                });
        builder.requestInterceptor((request, body, execution) -> {
            try {
                return execution.execute(request, body);
            } catch (java.io.IOException | RuntimeException ex) {
                // 不保留可能包含请求头或凭据的原始异常。
                throw new IllegalStateException("ES 请求传输失败：" + ex.getClass().getSimpleName());
            }
        });
        return builder.build();
    }

    static final class EsNotFoundException extends IllegalStateException {
        EsNotFoundException() { super("ES 请求失败，HTTP 404"); }
    }

    private static RestClient client(String url, int readTimeoutSeconds) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(readTimeoutSeconds));
        return RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }
}
