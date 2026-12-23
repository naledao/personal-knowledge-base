package com.example.backend.knowledge.search.domain.model;

/** 过滤条件由 MySQL 负责，避免在 ES 中维护重复元数据。 */
public record HybridSearchFilter(Long topicId, String entryType, String tag, Boolean starred) {
    public HybridSearchFilter {
        if (topicId != null && topicId <= 0) throw new IllegalArgumentException("topicId 必须大于0");
        if (entryType != null && !java.util.Set.of("note", "qa", "guide", "cheatsheet").contains(entryType)) {
            throw new IllegalArgumentException("不支持的 entryType");
        }
    }
}
