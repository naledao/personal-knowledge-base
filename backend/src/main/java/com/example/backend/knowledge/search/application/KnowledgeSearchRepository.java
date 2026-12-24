package com.example.backend.knowledge.search.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 搜索读模型仓储：按关键词 AND 匹配初筛候选及按主键精确查询条目，相关度排序由应用服务完成。 */
public interface KnowledgeSearchRepository {
    List<KnowledgeSearchCandidate> search(KnowledgeSearchKind kind, List<String> terms, String lead, int limit);

    /** 支持按条目类型、标签和星标组合过滤的知识条目关键词检索。 */
    default List<KnowledgeSearchCandidate> searchQuestions(List<String> terms, String lead,
                                                           String entryType, String tag, Boolean starred, int limit) {
        return search(KnowledgeSearchKind.QUESTION, terms, lead, limit);
    }

    /** 按当前页条目 ID 批量读取纯文本正文。 */
    Map<Long, String> findQuestionBodies(List<Long> ids);

    /** 批量读取排名候选，按输入 ID 顺序返回。 */
    List<KnowledgeSearchCandidate> findQuestionsByIds(List<Long> ids);

    default Optional<KnowledgeSearchCandidate> findQuestionById(long id) {
        return Optional.empty();
    }
}
