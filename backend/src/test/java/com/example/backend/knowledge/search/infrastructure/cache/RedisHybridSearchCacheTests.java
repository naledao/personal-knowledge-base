package com.example.backend.knowledge.search.infrastructure.cache;

import com.example.backend.knowledge.search.application.HybridSearchService.Result;
import com.example.backend.knowledge.search.domain.model.HybridSearchFilter;
import com.example.backend.knowledge.search.infrastructure.hybrid.HybridSearchProperties;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import redis.clients.jedis.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RedisHybridSearchCacheTests {
    private final HybridSearchFilter filter = new HybridSearchFilter(null, null, null, null);
    private final SearchCacheProperties properties = new SearchCacheProperties(true, 120, 500, "pkb:", "127.0.0.1", 6379, 0, "user", "secret-password");
    private final JedisPool pool = mock(JedisPool.class);
    private final Jedis jedis = mock(Jedis.class);

    private HybridSearchProperties hybrid(String index, String model) {
        return new HybridSearchProperties(true, new HybridSearchProperties.Es("http://localhost:9200", index, "", ""),
                new HybridSearchProperties.Ollama("http://localhost:11434", model, 768, "q", "d"), "ollama", "", 900);
    }

    @Test void disabledCreatesNoRedisComponents() {
        new ApplicationContextRunner().withUserConfiguration(SearchCacheConfiguration.class)
                .withPropertyValues("search.hybrid.enabled=true").run(context -> {
                    assertTrue(context.getBeansOfType(JedisPool.class).isEmpty());
                    assertTrue(context.getBeansOfType(RedisHybridSearchCache.class).isEmpty());
                });
    }

    @Test void enabledCreatesPoolWithoutConnectingAtStartup() {
        new ApplicationContextRunner().withUserConfiguration(SearchCacheConfiguration.class)
                .withBean(HybridSearchProperties.class, () -> hybrid("questions", "model"))
                .withPropertyValues("search.hybrid.enabled=true", "search.cache.enabled=true", "search.cache.redis-port=1")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    assertEquals(4, context.getBean(JedisPool.class).getMaxTotal());
                    assertEquals(120, context.getBean(SearchCacheProperties.class).ttlSeconds());
                    assertNotNull(context.getBean(RedisHybridSearchCache.class));
                });
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "search.cache.integration", matches = "true")
    void realRedisRoundTripAndExpiration() throws Exception {
        var p = new SearchCacheProperties(true, 2, 500, "pkb:test:" + UUID.randomUUID() + ":", "127.0.0.1", 16379, 0, "", "");
        try (var realPool = new SearchCacheConfiguration().searchCachePool(p)) {
            var cache = new RedisHybridSearchCache(realPool, p, hybrid("questions", "model"));
            String key = cache.key("query", filter);
            try {
                assertTrue(cache.get("query", filter).isEmpty());
                var result = new Result("hybrid", List.of(1L, 2L));
                cache.put("query", filter, result);
                assertEquals(Optional.of(result), cache.get("query", filter));
                try (var connection = realPool.getResource()) {
                    long ttl = connection.pttl(key);
                    assertTrue(ttl > 0 && ttl <= 2000);
                }
                Thread.sleep(2200);
                assertTrue(cache.get("query", filter).isEmpty());
            } finally {
                try (var connection = realPool.getResource()) { connection.del(key); }
            }
        }
    }

    @Test void keysSeparateFiltersAndModelConfiguration() {
        var cache = new RedisHybridSearchCache(pool, properties, hybrid("questions", "model"));
        String key = cache.key("hello world", filter);
        assertTrue(key.matches("pkb:smart:v1:[0-9a-f]{64}"));
        assertEquals(key, cache.key(" hello  world ", filter));
        for (var changed : List.of(new HybridSearchFilter(1L, null, null, null), new HybridSearchFilter(null, "qa", null, null), new HybridSearchFilter(null, null, "tag", null), new HybridSearchFilter(null, null, null, true))) {
            assertNotEquals(key, cache.key("hello world", changed));
        }
        assertNotEquals(key, new RedisHybridSearchCache(pool, properties, hybrid("other", "model")).key("hello world", filter));
        assertNotEquals(key, new RedisHybridSearchCache(pool, properties, hybrid("questions", "other")).key("hello world", filter));
        assertFalse(properties.toString().contains("secret-password"));
    }

    @Test void payloadUsesExplicitTtlAndReadDoesNotRenew() {
        when(pool.getResource()).thenReturn(jedis);
        var cache = new RedisHybridSearchCache(pool, properties, hybrid("questions", "model"));
        var result = new Result("hybrid", List.of(1L, 2L));
        String key = cache.key("query", filter);
        String value = "{\"mode\":\"hybrid\",\"ids\":[1,2]}";
        cache.put("query", filter, result);
        verify(jedis).setex(key, 120L, value);
        when(jedis.get(key)).thenReturn(value);
        assertEquals(Optional.of(result), cache.get("query", filter));
        verify(jedis).setex(anyString(), anyLong(), anyString());
        when(jedis.get(key)).thenReturn("invalid");
        assertThrows(IllegalStateException.class, () -> cache.get("query", filter));
    }

    @Test void redisErrorsAreSanitized() {
        when(pool.getResource()).thenThrow(new IllegalStateException("secret-password"));
        var cache = new RedisHybridSearchCache(pool, properties, hybrid("questions", "model"));
        var error = assertThrows(IllegalStateException.class, () -> cache.get("query", filter));
        assertFalse(error.toString().contains("secret-password"));
        assertNull(error.getCause());
    }
}
