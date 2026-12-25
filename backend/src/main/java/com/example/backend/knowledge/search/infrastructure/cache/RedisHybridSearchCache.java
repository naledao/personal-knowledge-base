package com.example.backend.knowledge.search.infrastructure.cache;

import com.example.backend.knowledge.search.application.HybridSearchCache;
import com.example.backend.knowledge.search.application.HybridSearchService.Result;
import com.example.backend.knowledge.search.domain.model.HybridSearchFilter;
import com.example.backend.knowledge.search.infrastructure.hybrid.HybridSearchProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import redis.clients.jedis.JedisPool;

public final class RedisHybridSearchCache implements HybridSearchCache {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.example.backend.shared.application.Observability observations = com.example.backend.shared.application.Observability.NOOP;

    private static String errorType(Exception ex) {
        if (ex instanceof redis.clients.jedis.exceptions.JedisConnectionException) return "connection";
        if (ex instanceof com.fasterxml.jackson.core.JsonProcessingException || ex instanceof IllegalStateException) return "data";
        return "other";
    }
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(RedisHybridSearchCache.class);
    private final JedisPool pool;
    private final SearchCacheProperties properties;
    private final HybridSearchProperties hybrid;
    private final ObjectMapper json = new ObjectMapper();

    public RedisHybridSearchCache(JedisPool pool, SearchCacheProperties properties, HybridSearchProperties hybrid) {
        this.pool = pool;
        this.properties = properties;
        this.hybrid = hybrid;
    }

    public record Payload(String mode, List<Long> ids) {}

    // 使用结构化序列化避免字段拼接歧义；不把凭据或查询词明文放入 Redis Key。
    String key(String query, HybridSearchFilter filter) {
        try {
            var input = Arrays.asList(query.strip().replaceAll("\\s+", " "), filter,
                    hybrid.es().url(), hybrid.es().index(), hybrid.embeddingProvider(), hybrid.ollama(),
                    hybrid.embeddingMaxInputChars());
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(input).getBytes(StandardCharsets.UTF_8));
            return properties.keyPrefix() + "smart:v1:" + HexFormat.of().formatHex(hash);
        } catch (Exception ex) {
            throw new IllegalStateException("搜索缓存 Key 生成失败");
        }
    }

        @Override public Optional<Result> get(String query, HybridSearchFilter filter) {
        long started = System.nanoTime();
        try { return observations.span("pkb/cache/read", () -> read(query, filter)); }
        finally { observations.histogram("cache_duration_ms", (System.nanoTime() - started) / 1_000_000d, "op", "read"); }
    }

    private Optional<Result> read(String query, HybridSearchFilter filter) {
        try (var jedis = pool.getResource()) {
            String value = jedis.get(key(query, filter));
            if (value == null) { observations.count("cache_ops_total", 1, "op", "read", "result", "miss", "error_type", "none"); return Optional.empty(); }
            Payload payload = json.readValue(value, Payload.class);
            if (payload == null || !"hybrid".equals(payload.mode()) || payload.ids() == null
                    || payload.ids().size() > 30 || payload.ids().stream().anyMatch(id -> id == null || id <= 0)
                    || new HashSet<>(payload.ids()).size() != payload.ids().size()) {
                throw new IllegalStateException("缓存内容无效");
            }
            observations.count("cache_ops_total", 1, "op", "read", "result", "hit", "error_type", "none"); return Optional.of(new Result(payload.mode(), List.copyOf(payload.ids())));
        } catch (Exception ex) {
            // 不传播 Redis 原始异常、响应正文或连接凭据。
            observations.count("cache_ops_total", 1, "op", "read", "result", "failure", "error_type", errorType(ex)); log.warn("Redis 搜索缓存读取失败：{}", ex.getClass().getSimpleName());
            throw new IllegalStateException("搜索缓存读取失败：" + ex.getClass().getSimpleName());
        }
    }

    @Override public void put(String query, HybridSearchFilter filter, Result result) {
                if (!"hybrid".equals(result.mode())) return;
        long started = System.nanoTime();
        try { observations.span("pkb/cache/write", () -> { write(query, filter, result); return null; }); }
        finally { observations.histogram("cache_duration_ms", (System.nanoTime() - started) / 1_000_000d, "op", "write"); }
    }

    private void write(String query, HybridSearchFilter filter, Result result) {
        try (var jedis = pool.getResource()) {
            String value = json.writeValueAsString(new Payload(result.mode(), result.questionIds().stream().limit(30).toList()));
            jedis.setex(key(query, filter), properties.ttlSeconds(), value); observations.count("cache_ops_total", 1, "op", "write", "result", "success", "error_type", "none");
        } catch (Exception ex) {
            observations.count("cache_ops_total", 1, "op", "write", "result", "failure", "error_type", errorType(ex)); log.warn("Redis 搜索缓存写入失败：{}", ex.getClass().getSimpleName());
            throw new IllegalStateException("搜索缓存写入失败：" + ex.getClass().getSimpleName());
        }
    }
}
