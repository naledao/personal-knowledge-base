package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.question.domain.model.EntryType;
import com.example.backend.knowledge.search.domain.model.HybridSearchFilter;
import com.example.backend.knowledge.search.domain.model.SearchQuery;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

/** 网页智能搜索编排：外部检索不占用数据库事务，结果组装独立读取。 */
@Service
public class SmartSearchService {
    private final ObjectProvider<HybridSearchService> hybridProvider;
    private final KnowledgeSearchService knowledge;

    public SmartSearchService(ObjectProvider<HybridSearchService> hybridProvider, KnowledgeSearchService knowledge) {
        this.hybridProvider = hybridProvider;
        this.knowledge = knowledge;
    }

    public KnowledgeSearchResult search(String keyword, String entryType, String tag, Boolean starred, int page, int size) {
        String query = SearchQuery.of(keyword).normalizedKeyword();
        if (page < 1) throw new IllegalArgumentException("页码必须大于 0");
        if (size < 1 || size > KnowledgeSearchService.MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("每页条数必须在 1 到 50 之间");
        }
        HybridSearchFilter filter = new HybridSearchFilter(null, EntryType.normalizeNullable(entryType),
                tag == null || tag.isBlank() ? null : tag.trim(), starred);
        HybridSearchService hybrid = hybridProvider.getIfAvailable();
        if (hybrid == null) {
            // 关闭混合搜索时复用关键词排名，仍限制为题目及前 30 条。
            KnowledgeSearchResult fallback = knowledge.search(query, "keyword", "question",
                    filter.entryType(), filter.tag(), filter.starred(), 1, 30);
            return knowledge.assembleSmart(query, fallback.items().stream().map(KnowledgeSearchResult.Hit::id).toList(),
                    "disabled", page, size);
        }
        HybridSearchService.Result ranked = hybrid.searchForWeb(query, filter);
        return knowledge.assembleSmart(query, ranked.questionIds(), ranked.mode(), page, size);
    }
}