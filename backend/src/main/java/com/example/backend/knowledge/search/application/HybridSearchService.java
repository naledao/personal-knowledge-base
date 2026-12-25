package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.search.domain.model.HybridSearchFilter;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
public class HybridSearchService {
    private static final Logger log = LoggerFactory.getLogger(HybridSearchService.class);
    private final HybridQuestionRepository repository;
    private final HybridSearchIndex index;
    private final HybridEmbedding embedding;
    public HybridSearchService(HybridQuestionRepository repository, HybridSearchIndex index, HybridEmbedding embedding) {
        this.repository = repository;
        this.index = index;
        this.embedding = embedding;
    }
    private HybridSearchCache cache;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.example.backend.shared.application.Observability observations = com.example.backend.shared.application.Observability.NOOP;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setCache(HybridSearchCache cache) {
        this.cache = cache;
    }

    public record Result(String mode, List<Long> questionIds, String cacheState, Map<Long, Integer> scores) {
        public Result(String mode, List<Long> questionIds) { this(mode, questionIds, "disabled"); }
        public Result(String mode, List<Long> questionIds, String cacheState) { this(mode, questionIds, cacheState, Map.of()); }
        public Result { scores = Map.copyOf(scores); }
    }

    public Result search(String query, HybridSearchFilter filter, Integer requestedLimit) {
        int limit = requestedLimit == null ? 6 : Math.min(6, requestedLimit);
        long started = System.nanoTime();
        String engine = "unknown", outcome = "failure", range = "zero";
        try {
            Result result = rank(query, filter, limit);
            engine = result.mode();
            outcome = "hybrid".equals(engine) ? "success" : "degraded";
            range = result.questionIds().isEmpty() ? "zero" : "1_10";
            return result;
        } finally {
            observations.count("search_total", 1, "engine", engine, "page", "first", "result_range", range, "outcome", outcome);
            observations.histogram("search_duration_ms", (System.nanoTime() - started) / 1_000_000d, "engine", engine, "cache", "disabled");
        }
    }

    /** 网页端使用同一融合排名，最多保留 30 条；MCP 上限保持不变。 */
    public Result searchForWeb(String query, HybridSearchFilter filter) {
        if (cache == null) return rank(query, filter, 30);
        validateQuery(query);
        boolean writable = true;
        Optional<Result> cached = Optional.empty();
        try {
            cached = cache.get(query, filter);
        } catch (RuntimeException ex) {
            writable = false;
            log.warn("智能搜索缓存读取失败，回退实时检索");
        }
        if (cached.isPresent()) {
            // 命中后仍实时检查 MySQL 筛选条件，不返回已删除或变更条件的题目。
            Set<Long> eligible = new HashSet<>(repository.findEligibleIds(filter));
            var filtered = cached.get().questionIds().stream().filter(eligible::contains).toList();
            observations.count("cache_filtered_total", cached.get().questionIds().size() - filtered.size());
            return new Result("hybrid", filtered, "hit", retainScores(filtered, cached.get().scores()));
        }
        Result result = rank(query, filter, 30);
        if (writable && "hybrid".equals(result.mode())) {
            try {
                cache.put(query, filter, result);
            } catch (RuntimeException ex) {
                writable = false; log.warn("智能搜索缓存写入失败，保留实时检索结果");
            }
        }
        return new Result(result.mode(), result.questionIds(), writable ? "miss" : "error", result.scores());
    }

    private static void validateQuery(String query) {
        if (query == null || query.isBlank() || query.codePointCount(0, query.length()) > 500) throw new IllegalArgumentException("query 必须为1至500字符");
    }

    private Result rank(String query, HybridSearchFilter filter, int limit) {
        validateQuery(query);
        if (limit < 1) throw new IllegalArgumentException("limit 必须大于0");
        List<Long> ids = repository.findEligibleIds(filter);
        if (ids.isEmpty()) return new Result("hybrid", List.of());
        List<Long> ranked;
        Map<Long, Double> raw = Map.of();
        String mode;
        try {
            List<Long> keyword = index.keyword(query, ids);
            List<Double> vector = null;
            try {
                vector = embedding.query(query);
            } catch (RuntimeException ex) {
                observations.count("search_degrade_total", 1, "engine", "keyword_only", "reason", "embedding"); log.warn("查询向量生成失败，降级为 ES 关键词搜索");
            }
            if (vector == null) {
                ranked = keyword;
                mode = "keyword_only";
            } else {
                try {
                    raw = fusionScores(keyword, index.semantic(vector, ids));
                    ranked = sortScores(raw);
                    mode = "hybrid";
                } catch (RuntimeException ex) {
                    observations.count("search_degrade_total", 1, "engine", "keyword_only", "reason", "semantic"); log.warn("ES 语义搜索失败，保留关键词结果");
                    ranked = keyword;
                    mode = "keyword_only";
                }
            }
        } catch (RuntimeException ex) {
            observations.count("search_degrade_total", 1, "engine", "mysql_fallback", "reason", "es"); log.warn("ES 搜索失败，降级为 MySQL 全文搜索");
            ranked = repository.searchNaturalLanguage(query, filter, 30);
            mode = "mysql_fallback";
        }
        // 再次确认当前过滤条件，避免返回检索期间已删除或变更归属的条目。
        Set<Long> currentIds = new HashSet<>(repository.findEligibleIds(filter));
        if (!"hybrid".equals(mode)) raw = fusionScores(ranked, List.of());
        double max = ("hybrid".equals(mode) ? 2.0 : 1.0) / 61;
        List<Long> selected = ranked.stream().filter(currentIds::contains).distinct().limit(limit).toList();
        Map<Long, Integer> scores = new HashMap<>();
        // 使用理论满分归一化，不因过滤、截断或分页改变原始排名分数。
        for (Long id : selected) scores.put(id, (int) Math.max(0, Math.min(100, Math.round(raw.get(id) / max * 100))));
        return new Result(mode, selected, "disabled", scores);
    }

    private static Map<Long, Integer> retainScores(List<Long> ids, Map<Long, Integer> scores) {
        Map<Long, Integer> retained = new HashMap<>();
        for (Long id : ids) if (scores.containsKey(id)) retained.put(id, scores.get(id));
        return retained;
    }

    /** 使用名次而非异构原始分数进行 RRF 融合。 */
    static List<Long> fuse(List<Long> keyword, List<Long> semantic) {
        return sortScores(fusionScores(keyword, semantic));
    }

    private static Map<Long, Double> fusionScores(List<Long> keyword, List<Long> semantic) {
        Map<Long,Double> scores = new HashMap<>();
        for (List<Long> ranking : List.of(keyword, semantic)) {
            Set<Long> seen = new HashSet<>();
            for (int i=0; i<ranking.size(); i++) {
                if (seen.add(ranking.get(i))) scores.merge(ranking.get(i), 1.0/(61+i), Double::sum);
            }
        }
        return scores;
    }

    private static List<Long> sortScores(Map<Long, Double> scores) {
        return scores.keySet().stream().sorted(Comparator.<Long>comparingDouble(scores::get).reversed().thenComparingLong(Long::longValue)).toList();
    }
}
