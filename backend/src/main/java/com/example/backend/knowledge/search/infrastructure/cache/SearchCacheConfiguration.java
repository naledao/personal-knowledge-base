package com.example.backend.knowledge.search.infrastructure.cache;

import com.example.backend.knowledge.search.infrastructure.hybrid.HybridSearchProperties;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import redis.clients.jedis.*;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = {"search.cache.enabled", "search.hybrid.enabled"}, havingValue = "true")
@EnableConfigurationProperties(SearchCacheProperties.class)
public class SearchCacheConfiguration {
    @Bean(destroyMethod = "close")
    JedisPool searchCachePool(SearchCacheProperties p) {
        var pool = new JedisPoolConfig();
        pool.setMaxTotal(4);
        pool.setMaxIdle(4);
        pool.setMinIdle(0);
        pool.setMaxWait(Duration.ofMillis(p.timeoutMs()));
        var client = DefaultJedisClientConfig.builder().timeoutMillis(p.timeoutMs()).database(p.redisDatabase());
        if (!p.redisUsername().isEmpty()) client.user(p.redisUsername());
        if (!p.redisPassword().isEmpty()) client.password(p.redisPassword());
        return new JedisPool(pool, new HostAndPort(p.redisHost(), p.redisPort()), client.build());
    }

    @Bean
    RedisHybridSearchCache hybridSearchCache(JedisPool searchCachePool, SearchCacheProperties p, HybridSearchProperties hybrid) {
        return new RedisHybridSearchCache(searchCachePool, p, hybrid);
    }
}
