package com.example.backend.knowledge.search.infrastructure.hybrid;

import com.example.backend.knowledge.search.application.HybridSearchIndex;
import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.HttpClientErrorException;

@Component
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
public class ElasticsearchHybridIndex implements HybridSearchIndex {
    private final RestClient syncClient;
    private final RestClient searchClient;
    private final String index;
    private final int dimensions;
    public ElasticsearchHybridIndex(HybridSearchProperties properties) {
        syncClient = HybridClientConfiguration.syncClient(properties.es().url());
        searchClient = HybridClientConfiguration.searchClient(properties.es().url());
        index = properties.es().index();
        dimensions = properties.ollama().dimensions();
    }

    public void initialize() {
        try {
            syncClient.head().uri("/{index}", index).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound ex) {
            var text = Map.of("type", "text", "analyzer", "ik_max_word", "search_analyzer", "ik_smart");
            var fields = Map.of("id", Map.of("type", "long"), "title", text, "summary", text, "answer", text,
                    "contentHash", Map.of("type", "keyword"), "vector", Map.of("type", "dense_vector", "dims", dimensions, "index", true, "similarity", "cosine"));
            syncClient.put().uri("/{index}", index).body(Map.of("settings", Map.of("number_of_shards", 1, "number_of_replicas", 0),
                    "mappings", Map.of("dynamic", "strict", "properties", fields))).retrieve().toBodilessEntity();
        }
    }

    public record SearchResponse(Hits hits) {}
    public record Hits(List<Hit> hits) {}
    public record Hit(@com.fasterxml.jackson.annotation.JsonProperty("_id") String id,
                      @com.fasterxml.jackson.annotation.JsonProperty("_source") Map<String,Object> source,
                      List<Object> sort) {}

    private List<Hit> search(Map<String,Object> body) {
        SearchResponse response = syncClient.post().uri("/{index}/_search?allow_partial_search_results=false", index)
                .body(body).retrieve().body(SearchResponse.class);
        if (response == null || response.hits() == null || response.hits().hits() == null) {
            throw new IllegalStateException("ES 未返回有效搜索结果");
        }
        return response.hits().hits();
    }

    /** 按唯一 ID 游标遍历哈希，避免默认一万条结果窗口限制。 */
    public Map<Long,String> hashes() {
        Map<Long,String> result = new HashMap<>();
        Map<String,Object> body = new HashMap<>(Map.of("size", 500, "sort", List.of(Map.of("id", "asc")), "_source", List.of("contentHash")));
        while (true) {
            List<Hit> hits = search(body);
            for (Hit hit : hits) result.put(Long.parseLong(hit.id()), (String) hit.source().get("contentHash"));
            if (hits.size() < 500) return result;
            body.put("search_after", hits.get(hits.size()-1).sort());
        }
    }

    public void upsert(HybridQuestion q, String hash, List<Double> vector) {
        syncClient.put().uri("/{index}/_doc/{id}", index, q.id()).body(Map.of("id", q.id(), "title", q.title(), "summary", q.summary(), "answer", q.answer(), "contentHash", hash, "vector", vector)).retrieve().toBodilessEntity();
    }
    public void delete(long id) {
        try {
            syncClient.delete().uri("/{index}/_doc/{id}", index, id).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound ignored) { /* 已删除，保持幂等。 */ }
    }

    public void refresh() {
        syncClient.post().uri("/{index}/_refresh", index).retrieve().toBodilessEntity();
    }

    /** 分批过滤 ID，避免超过 ES 默认 terms 数量限制；各批按原始得分归并。 */
    private Map<String,Object> filter(List<Long> ids) {
        return Map.of("terms", Map.of("id", ids));
    }
    public List<Long> keyword(String query, List<Long> ids) {
        return ranked(ids, batch -> Map.of("query", Map.of("bool", Map.of("must", List.of(Map.of("multi_match", Map.of("query", query, "fields", List.of("title^3", "summary^2", "answer")))), "filter", List.of(filter(batch))))));
    }
    public List<Long> semantic(List<Double> vector, List<Long> ids) {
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
