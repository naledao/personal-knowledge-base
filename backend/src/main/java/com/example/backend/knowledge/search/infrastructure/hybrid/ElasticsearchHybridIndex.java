package com.example.backend.knowledge.search.infrastructure.hybrid;

import com.example.backend.knowledge.search.application.HybridSearchIndex;
import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import com.example.backend.knowledge.search.infrastructure.hybrid.HybridClientConfiguration.EsNotFoundException;

@Component
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
public class ElasticsearchHybridIndex implements HybridSearchIndex {
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.example.backend.shared.application.Observability observations = com.example.backend.shared.application.Observability.NOOP;
    private final RestClient syncClient;
    private final RestClient searchClient;
    private final String index;
    private final int dimensions;
    public ElasticsearchHybridIndex(HybridSearchProperties properties) {
        syncClient = HybridClientConfiguration.esClient(properties.es(), 60);
        searchClient = HybridClientConfiguration.esClient(properties.es(), 5);
        index = properties.es().index();
        dimensions = properties.ollama().dimensions();
    }

    public void initialize() {
        try {
            syncClient.head().uri("/{index}", index).retrieve().toBodilessEntity();
        } catch (EsNotFoundException ex) {
            var text = Map.of("type", "text", "analyzer", "ik_max_word", "search_analyzer", "ik_smart");
            var fields = Map.of("id", Map.of("type", "long"), "title", text, "summary", text, "answer", text,
                    "contentHash", Map.of("type", "keyword"), "vector", Map.of("type", "dense_vector", "dims", dimensions, "index", true, "similarity", "cosine"));
            syncClient.put().uri("/{index}", index).body(Map.of("settings", Map.of("number_of_shards", 1, "number_of_replicas", 0),
                    "mappings", Map.of("dynamic", "strict", "properties", fields))).retrieve().toBodilessEntity();
        }
    }

    public void upsert(HybridQuestion q, String hash, List<Double> vector) {
        observations.measure("pkb/es/write", "es", "op", "write", () -> { upsertInternal(q, hash, vector); return null; });
    }

    private void upsertInternal(HybridQuestion q, String hash, List<Double> vector) {
        syncClient.put().uri("/{index}/_doc/{id}", index, q.id()).body(Map.of("id", q.id(), "title", q.title(), "summary", q.summary(), "answer", q.answer(), "contentHash", hash, "vector", vector)).retrieve().toBodilessEntity();
    }
    public void delete(long id) {
        observations.measure("pkb/es/delete", "es", "op", "delete", () -> { deleteInternal(id); return null; });
    }

    private void deleteInternal(long id) {
        try {
            syncClient.delete().uri("/{index}/_doc/{id}", index, id).retrieve().toBodilessEntity();
        } catch (EsNotFoundException ignored) { /* 已删除，保持幂等。 */ }
    }

    public void refresh() {
        observations.measure("pkb/es/refresh", "es", "op", "refresh", () -> { refreshInternal(); return null; });
    }

    private void refreshInternal() {
        syncClient.post().uri("/{index}/_refresh", index).retrieve().toBodilessEntity();
    }

    public record CountResponse(Long count) {}

    /** 查询当前可搜索的题目数量，不创建索引。 */
    public long count() {
        return observations.measure("pkb/es/count", "es", "op", "count", () -> countInternal());
    }

    private long countInternal() {
        try {
            var response = searchClient.get().uri("/{index}/_count", index).retrieve().body(CountResponse.class);
            if (response == null || response.count() == null || response.count() < 0) {
                throw new IllegalStateException("ES 未返回有效题目数量");
            }
            return response.count();
        } catch (EsNotFoundException ex) {
            return 0L;
        }
    }

    /** 分批过滤 ID，避免超过 ES 默认 terms 数量限制；各批按原始得分归并。 */
    private Map<String,Object> filter(List<Long> ids) {
        return Map.of("terms", Map.of("id", ids));
    }
    public List<Long> keyword(String query, List<Long> ids) {
        var result = observations.measure("pkb/es/keyword", "es", "op", "keyword", () -> keywordInternal(query, ids)); observations.histogram("es_hits", result.size(), "op", "keyword"); return result;
    }

    private List<Long> keywordInternal(String query, List<Long> ids) {
        return ranked(ids, batch -> Map.of("query", Map.of("bool", Map.of("must", List.of(Map.of("multi_match", Map.of("query", query, "fields", List.of("title^3", "summary^2", "answer")))), "filter", List.of(filter(batch))))));
    }
    public List<Long> semantic(List<Double> vector, List<Long> ids) {
        var result = observations.measure("pkb/es/semantic", "es", "op", "semantic", () -> semanticInternal(vector, ids)); observations.histogram("es_hits", result.size(), "op", "semantic"); return result;
    }

    private List<Long> semanticInternal(List<Double> vector, List<Long> ids) {
        return ranked(ids, batch -> Map.of("knn", Map.of("field", "vector", "query_vector", vector, "k", 30, "num_candidates", 100, "filter", filter(batch))));
    }
    public record RankedHit(@com.fasterxml.jackson.annotation.JsonProperty("_id") String id,
                            @com.fasterxml.jackson.annotation.JsonProperty("_score") double score) {}
    public record RankedHits(List<RankedHit> hits) {}
    public record RankedResponse(RankedHits hits) {}
    private List<Long> ranked(List<Long> ids, java.util.function.Function<List<Long>,Map<String,Object>> query) {
        List<RankedHit> all = new ArrayList<>();
        for (int start=0; start<ids.size(); start+=10000) {
            var body = new HashMap<>(query.apply(ids.subList(start, Math.min(start+10000, ids.size()))));
            body.put("size", 30);
            body.put("_source", false);
            RankedResponse response = searchClient.post().uri("/{index}/_search?allow_partial_search_results=false", index).body(body).retrieve().body(RankedResponse.class);
            if (response == null || response.hits() == null || response.hits().hits() == null) throw new IllegalStateException("ES 未返回有效排名");
            all.addAll(response.hits().hits());
        }
        return all.stream().sorted(Comparator.comparingDouble(RankedHit::score).reversed().thenComparingLong(h -> Long.parseLong(h.id()))).limit(30).map(h -> Long.parseLong(h.id())).toList();
    }
}
