package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.search.domain.model.HybridSearchFilter;
import java.util.Optional;

/** 网页智能搜索排名缓存；空值表示未命中，异常表示本次不可用。 */
public interface HybridSearchCache {
    Optional<HybridSearchService.Result> get(String query, HybridSearchFilter filter);
    void put(String query, HybridSearchFilter filter, HybridSearchService.Result result);
}
