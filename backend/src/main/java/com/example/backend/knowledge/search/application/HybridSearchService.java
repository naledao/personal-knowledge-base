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
    void setCache(HybridSearchCache cache) {
        this.cache = cache;
    }

    public record Result(String mode, List<Long> questionIds) {}

    public Result search(String query, HybridSearchFilter filter, Integer requestedLimit) {
        int limit = requestedLimit == null ? 6 : Math.min(6, requestedLimit);
        return rank(query, filter, limit);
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
            return new Result("hybrid", cached.get().questionIds().stream().filter(eligible::contains).toList());
        }
        Result result = rank(query, filter, 30);
        if (writable && "hybrid".equals(result.mode())) {
            try {
                cache.put(query, filter, result);
            } catch (RuntimeException ex) {
                log.warn("智能搜索缓存写入失败，保留实时检索结果");
            }
        }
        return result;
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
        String mode;
        try {
            List<Long> keyword = index.keyword(query, ids);
            List<Double> vector = null;
            try {
                vector = embedding.query(query);
            } catch (RuntimeException ex) {
                log.warn("Ollama 查询向量生成失败，降级为 ES 关键词搜索", ex);
            }
            if (vector == null) {
                ranked = keyword;
                mode = "keyword_only";
            } else {
                try {
                    ranked = fuse(keyword, index.semantic(vector, ids));
                    mode = "hybrid";
                } catch (RuntimeException ex) {
                    log.warn("ES 语义搜索失败，保留关键词结果", ex);
                    ranked = keyword;
                    mode = "keyword_only";
                }
            }
        } catch (RuntimeException ex) {
            log.warn("ES 搜索失败，降级为 MySQL 全文搜索", ex);
            ranked = repository.searchNaturalLanguage(query, filter, 30);
            mode = "mysql_fallback";
        }
        // 再次确认当前过滤条件，避免返回检索期间已删除或变更归属的条目。
        Set<Long> currentIds = new HashSet<>(repository.findEligibleIds(filter));
        return new Result(mode, ranked.stream().filter(currentIds::contains).distinct().limit(limit).toList());
    }

    /** 使用名次而非异构原始分数进行 RRF 融合。 */
    static List<Long> fuse(List<Long> keyword, List<Long> semantic) {
        Map<Long,Double> scores = new HashMap<>();
        for (List<Long> ranking : List.of(keyword, semantic)) {
            Set<Long> seen = new HashSet<>();
            for (int i=0; i<ranking.size(); i++) {
                if (seen.add(ranking.get(i))) scores.merge(ranking.get(i), 1.0/(61+i), Double::sum);
            }
        }
        return scores.keySet().stream().sorted(Comparator.<Long>comparingDouble(scores::get).reversed().thenComparingLong(Long::longValue)).toList();
    }
}
