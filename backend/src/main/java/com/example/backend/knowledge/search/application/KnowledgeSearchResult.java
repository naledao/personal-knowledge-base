package com.example.backend.knowledge.search.application;

import java.util.List;

/** 搜索接口响应：当前页结果、各类型命中数及分页信息。 */
public record KnowledgeSearchResult(String keyword, String mode, List<String> terms, String type,
                                    int page, int size, int total, int totalPages,
                                    Counts counts, boolean truncated, List<Hit> items, String engine) {

    /** 保留旧模式响应构造器。 */
    public KnowledgeSearchResult(String keyword, String mode, List<String> terms, String type,
                                 int page, int size, int total, int totalPages,
                                 Counts counts, boolean truncated, List<Hit> items) {
        this(keyword, mode, terms, type, page, size, total, totalPages, counts, truncated, items, null);
    }

    /** 各类型命中数，前端筛选标签直接展示，无需额外请求。 */
    public record Counts(int all, int category, int topic, int question) { }

    /** 单条搜索结果，正文只返回截断后的摘要。 */
    public record Hit(String kind, long id, String title, String excerpt,
                      String breadcrumb, boolean answerMatch, int score,
                      String entryType, String summary, boolean starred, boolean pinned, List<String> tags) {
        public Hit {
            tags = tags == null ? List.of() : List.copyOf(tags);
        }

        /** 兼容既有测试的七参数构造器。 */
        public Hit(String kind, long id, String title, String excerpt,
                   String breadcrumb, boolean answerMatch, int score) {
            this(kind, id, title, excerpt, breadcrumb, answerMatch, score, null, null, false, false, List.of());
        }

        public Hit withScore(int newScore) {
            return new Hit(kind, id, title, excerpt, breadcrumb, answerMatch, newScore,
                    entryType, summary, starred, pinned, tags);
        }

        public Hit withTags(List<String> newTags) {
            return new Hit(kind, id, title, excerpt, breadcrumb, answerMatch, score,
                    entryType, summary, starred, pinned, newTags == null ? List.of() : List.copyOf(newTags));
        }
    }
}
