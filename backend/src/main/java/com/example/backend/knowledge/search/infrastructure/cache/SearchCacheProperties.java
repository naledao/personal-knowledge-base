package com.example.backend.knowledge.search.infrastructure.cache;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("search.cache")
public record SearchCacheProperties(boolean enabled,
        @DefaultValue("120") int ttlSeconds,
        @DefaultValue("500") int timeoutMs,
        @DefaultValue("pkb:") String keyPrefix,
        @DefaultValue("127.0.0.1") String redisHost,
        @DefaultValue("6379") int redisPort,
        int redisDatabase, String redisUsername, String redisPassword) {
    public SearchCacheProperties {
        if (ttlSeconds <= 0 || timeoutMs <= 0 || keyPrefix.isBlank() || redisDatabase < 0
                || redisPort < 1 || redisPort > 65535) {
            throw new IllegalArgumentException("search.cache 配置无效");
        }
        redisUsername = redisUsername == null ? "" : redisUsername;
        redisPassword = redisPassword == null ? "" : redisPassword;
    }

    @Override public String toString() {
        return "SearchCacheProperties[enabled=" + enabled + ", ttlSeconds=" + ttlSeconds + "]";
    }
}
