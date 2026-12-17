package com.example.backend.knowledge.question.infrastructure.persistence;

import com.example.backend.knowledge.question.domain.model.KnowledgeQuestion;
import com.example.backend.knowledge.question.domain.model.QuestionRandomWeight;
import java.time.LocalDateTime;
import com.example.backend.knowledge.question.domain.repository.KnowledgeQuestionRepository;
import com.example.backend.knowledge.shared.domain.model.PageRequest;
import com.example.backend.knowledge.shared.domain.model.PagedResult;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/** 知识条目领域仓储的 MyBatis 实现。 */
@Repository
public class MyBatisKnowledgeQuestionRepository implements KnowledgeQuestionRepository {
    private final KnowledgeQuestionMapper mapper;

    public MyBatisKnowledgeQuestionRepository(KnowledgeQuestionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<KnowledgeQuestion> findById(long id) {
        return Optional.ofNullable(mapper.findById(id)).map(KnowledgeQuestionRow::toDomain);
    }

    @Override
    public PagedResult<KnowledgeQuestion> findPage(Long topicId, PageRequest request) {
        PageInfo<KnowledgeQuestionRow> page = PageHelper.startPage(request.pageNum(), request.pageSize())
                .doSelectPageInfo(() -> { if (topicId == null) mapper.findAll(); else mapper.findByTopicId(topicId); });
        return toPagedResult(page);
    }

    @Override
    public PagedResult<KnowledgeQuestion> findPage(Long topicId, String entryType, String tag, Boolean starred, PageRequest request) {
        return findPage(topicId, entryType, tag, starred, null, request);
    }

    @Override
    public PagedResult<KnowledgeQuestion> findPage(Long topicId, String entryType, String tag, Boolean starred, String sort, PageRequest request) {
        String normalizedSort = "recent".equalsIgnoreCase(sort) ? "recent" : null;
        if (entryType == null && tag == null && starred == null && normalizedSort == null) {
            return findPage(topicId, request);
        }
        PageInfo<KnowledgeQuestionRow> page = PageHelper.startPage(request.pageNum(), request.pageSize())
                .doSelectPageInfo(() -> mapper.findFiltered(topicId, entryType, tag, starred, normalizedSort));
        return toPagedResult(page);
    }

    private PagedResult<KnowledgeQuestion> toPagedResult(PageInfo<KnowledgeQuestionRow> page) {
        return new PagedResult<>(page.getPageNum(), page.getPageSize(), page.getTotal(),
                page.getPages(), page.isHasNextPage(),
                page.getList().stream().map(KnowledgeQuestionRow::toDomain).toList());
    }

    @Override
    public List<KnowledgeQuestion> findAll() {
        return mapper.findAll().stream().map(KnowledgeQuestionRow::toDomain).toList();
    }

    @Override
    public List<KnowledgeQuestion> findByTopicId(long topicId) {
        return mapper.findByTopicId(topicId).stream().map(KnowledgeQuestionRow::toDomain).toList();
    }

    @Override
    public Optional<KnowledgeQuestion> findPrevious(long topicId, int sortOrder, long id) {
        return findPrevious(topicId, false, sortOrder, id);
    }

    @Override
    public Optional<KnowledgeQuestion> findNext(long topicId, int sortOrder, long id) {
        return findNext(topicId, false, sortOrder, id);
    }

    @Override
    public Optional<KnowledgeQuestion> findPrevious(long topicId, boolean pinned, int sortOrder, long id) {
        return Optional.ofNullable(mapper.findPrevious(topicId, pinned, sortOrder, id)).map(KnowledgeQuestionRow::toDomain);
    }

    @Override
    public Optional<KnowledgeQuestion> findNext(long topicId, boolean pinned, int sortOrder, long id) {
        return Optional.ofNullable(mapper.findNext(topicId, pinned, sortOrder, id)).map(KnowledgeQuestionRow::toDomain);
    }

    @Override
    public Optional<Long> findRandomId(Long excludeId) {
        return Optional.ofNullable(mapper.findRandomId(excludeId));
    }

    @Override
    public List<QuestionRandomWeight> findRandomWeightCandidates(Long excludeId) {
        return mapper.findRandomWeightCandidates(excludeId).stream()
                .map(QuestionRandomWeightRow::toDomain)
                .toList();
    }

    @Override
    public void incrementRandomWeight(long questionId, LocalDateTime drawnAt) {
        mapper.incrementRandomWeight(questionId, drawnAt == null ? LocalDateTime.now() : drawnAt);
    }

    @Override
    public void resetAllRandomWeights() {
        mapper.resetAllRandomWeights();
    }

    @Override
    public long insert(KnowledgeQuestion question) {
        KnowledgeQuestionRow row = new KnowledgeQuestionRow(question);
        mapper.insert(row);
        if (row.getId() == null) throw new IllegalStateException("创建条目后未获取到主键");
        return row.getId();
    }

    @Override
    public int update(KnowledgeQuestion question) {
        return mapper.update(new KnowledgeQuestionRow(question));
    }

    @Override
    public List<KnowledgeQuestion> findUnindexedPlainTextBatch(long afterId, int limit) {
        return mapper.findUnindexedPlainTextBatch(afterId, limit).stream().map(KnowledgeQuestionRow::toDomain).toList();
    }

    @Override
    public int updatePlainTextIfAbsent(long id, String questionPlainText, String summaryPlainText, String answerPlainText) {
        return mapper.updatePlainTextIfAbsent(id, questionPlainText, summaryPlainText, answerPlainText);
    }

    @Override
    public int updateStarred(long id, boolean starred) {
        return mapper.updateStarred(id, starred);
    }

    @Override
    public int updatePinned(long id, boolean pinned) {
        return mapper.updatePinned(id, pinned);
    }

    @Override
    public int deleteById(long id) {
        return mapper.deleteById(id);
    }
}
