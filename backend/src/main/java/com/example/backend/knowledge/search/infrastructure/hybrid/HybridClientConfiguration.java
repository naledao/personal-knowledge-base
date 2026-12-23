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
    static RestClient client(String url) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(60));
        return RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }
}
