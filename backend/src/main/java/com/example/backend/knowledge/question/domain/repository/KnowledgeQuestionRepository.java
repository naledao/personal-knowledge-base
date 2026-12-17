package com.example.backend.knowledge.question.domain.repository;

import com.example.backend.knowledge.question.domain.model.KnowledgeQuestion;
import com.example.backend.knowledge.question.domain.model.QuestionRandomWeight;
import java.time.LocalDateTime;
import com.example.backend.knowledge.shared.domain.model.PageRequest;
import com.example.backend.knowledge.shared.domain.model.PagedResult;
import java.util.List;
import java.util.Optional;

/** 知识条目领域仓储接口：定义持久化能力，不依赖具体数据库实现。 */
public interface KnowledgeQuestionRepository {
    /** 按主键加载完整知识条目（包含正文 answerText）。 */
    Optional<KnowledgeQuestion> findById(long id);
    /** 分页查询轻量条目列表（省略正文 answerText）。 */
    PagedResult<KnowledgeQuestion> findPage(Long topicId, PageRequest request);

    /** 支持按专题、条目类型、标签与星标组合过滤的分页查询。 */
    default PagedResult<KnowledgeQuestion> findPage(Long topicId, String entryType, String tag, Boolean starred, PageRequest request) {
        return findPage(topicId, request);
    }

    /** 支持按专题、条目类型、标签、星标与排序方式分页查询。 */
    default PagedResult<KnowledgeQuestion> findPage(Long topicId, String entryType, String tag, Boolean starred, String sort, PageRequest request) {
        return findPage(topicId, entryType, tag, starred, request);
    }

    List<KnowledgeQuestion> findAll();
    List<KnowledgeQuestion> findByTopicId(long topicId);
    Optional<KnowledgeQuestion> findPrevious(long topicId, int sortOrder, long id);
    Optional<KnowledgeQuestion> findNext(long topicId, int sortOrder, long id);

    /** 按置顶优先（pinned DESC, sort_order ASC, id ASC）查询同一专题的上一篇。 */
    default Optional<KnowledgeQuestion> findPrevious(long topicId, boolean pinned, int sortOrder, long id) {
        return findPrevious(topicId, sortOrder, id);
    }

    /** 按置顶优先（pinned DESC, sort_order ASC, id ASC）查询同一专题的下一篇。 */
    default Optional<KnowledgeQuestion> findNext(long topicId, boolean pinned, int sortOrder, long id) {
        return findNext(topicId, sortOrder, id);
    }

    Optional<Long> findRandomId(Long excludeId);

    /** 查询随手回顾候选条目及其当前权重（未记录权重的条目默认权重为 1）。 */
    default List<QuestionRandomWeight> findRandomWeightCandidates(Long excludeId) {
        return List.of();
    }

    /** 将随手回顾命中条目的权重与累计回顾次数原子递增 1。 */
    default void incrementRandomWeight(long questionId, LocalDateTime drawnAt) {
    }

    /** 重置全部知识条目的随手回顾权重为初始值 1。 */
    default void resetAllRandomWeights() {
    }
    long insert(KnowledgeQuestion question);
    int update(KnowledgeQuestion question);

    /** 按主键游标分批查询尚未回填纯文本检索列的历史条目。 */
    default List<KnowledgeQuestion> findUnindexedPlainTextBatch(long afterId, int limit) {
        return List.of();
    }

    /** 幂等回填单条条目的纯文本检索列（仅在原纯文本列为空时生效）。 */
    default int updatePlainTextIfAbsent(long id, String questionPlainText, String summaryPlainText, String answerPlainText) {
        return 0;
    }

    default int updateStarred(long id, boolean starred) {
        return 0;
    }

    default int updatePinned(long id, boolean pinned) {
        return 0;
    }

    int deleteById(long id);
}
