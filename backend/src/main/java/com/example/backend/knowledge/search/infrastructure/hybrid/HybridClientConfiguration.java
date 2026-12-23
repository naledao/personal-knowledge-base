package com.example.backend.knowledge.search.infrastructure.hybrid;

import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
@EnableConfigurationProperties(HybridSearchProperties.class)
public class HybridClientConfiguration {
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
