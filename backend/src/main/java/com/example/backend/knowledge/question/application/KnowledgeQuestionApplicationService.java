package com.example.backend.knowledge.question.application;

import com.example.backend.knowledge.question.application.dto.QuestionNeighbors;
import com.example.backend.knowledge.question.application.dto.RandomQuestion;
import com.example.backend.knowledge.question.application.dto.RandomWeightStats;
import com.example.backend.knowledge.question.domain.model.QuestionRandomWeight;
import com.example.backend.knowledge.shared.domain.service.InverseWeightRandomSelector;
import com.example.backend.knowledge.shared.domain.service.InverseWeightRandomSelector.WeightedEntry;
import java.time.LocalDateTime;
import com.example.backend.knowledge.question.domain.model.EntryType;
import com.example.backend.knowledge.question.domain.model.KnowledgeQuestion;
import com.example.backend.knowledge.question.domain.repository.KnowledgeQuestionRepository;
import com.example.backend.knowledge.shared.domain.model.PageRequest;
import com.example.backend.knowledge.shared.domain.model.PagedResult;
import com.example.backend.knowledge.tag.application.KnowledgeTagApplicationService;
import com.example.backend.knowledge.tag.domain.repository.KnowledgeTagRepository;
import com.example.backend.knowledge.topic.domain.repository.KnowledgeTopicRepository;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 知识条目应用服务：编排增删改查、标签关联、星标置顶与事务。 */
@Service
public class KnowledgeQuestionApplicationService {
    private final KnowledgeQuestionRepository repository;
    private final KnowledgeTopicRepository topicRepository;
    private final KnowledgeTagRepository tagRepository;
    private final InverseWeightRandomSelector randomSelector;

    /** 兼容既有单元测试的二参数构造器。 */
    public KnowledgeQuestionApplicationService(KnowledgeQuestionRepository repository,
                                               KnowledgeTopicRepository topicRepository) {
        this(repository, topicRepository, null, new InverseWeightRandomSelector());
    }

    /** 兼容既有单元测试的三参数构造器。 */
    public KnowledgeQuestionApplicationService(KnowledgeQuestionRepository repository,
                                               KnowledgeTopicRepository topicRepository,
                                               KnowledgeTagRepository tagRepository) {
        this(repository, topicRepository, tagRepository, new InverseWeightRandomSelector());
    }

    @Autowired
    public KnowledgeQuestionApplicationService(KnowledgeQuestionRepository repository,
                                               KnowledgeTopicRepository topicRepository,
                                               KnowledgeTagRepository tagRepository,
                                               InverseWeightRandomSelector randomSelector) {
        this.repository = repository;
        this.topicRepository = topicRepository;
        this.tagRepository = tagRepository;
        this.randomSelector = randomSelector == null ? new InverseWeightRandomSelector() : randomSelector;
    }

    /** 兼容旧调用方的创建方法。 */
    @Transactional
    public KnowledgeQuestion create(long topicId, String questionText, String answerText, Integer sortOrder) {
        return create(topicId, questionText, answerText, null, null, null, null, sortOrder);
    }

    /** 创建知识条目，支持条目类型、摘要、来源链接与标签。 */
    @Transactional
    public KnowledgeQuestion create(long topicId, String questionText, String answerText,
                                    String entryType, String summary, String sourceUrl,
                                    List<String> tags, Integer sortOrder) {
        List<String> normalizedTags = KnowledgeTagApplicationService.normalizeTagNames(tags);
        KnowledgeQuestion question = new KnowledgeQuestion(null, topicId, questionText, answerText,
                entryType, summary, sourceUrl, false, false,
                normalizedTags == null ? List.of() : normalizedTags,
                sortOrder == null ? 0 : sortOrder, null, null);
        ensureTopicExists(question.topicId());
        try {
            long id = repository.insert(question);
            if (tagRepository != null && normalizedTags != null && !normalizedTags.isEmpty()) {
                tagRepository.replaceEntryTags(id, normalizedTags);
            }
            return get(id);
        } catch (DataIntegrityViolationException ex) {
            throw new IllegalArgumentException("条目保存失败，请检查所属专题和数据库约束", ex);
        }
    }

    /** 根据 ID 查询知识条目，不存在时抛出异常。 */
    @Transactional(readOnly = true)
    public KnowledgeQuestion get(long id) {
        checkId(id);
        KnowledgeQuestion found = repository.findById(id)
                .orElseThrow(() -> new NoSuchElementException("条目不存在: " + id));
        return attachTags(found);
    }

    /** 分页查询知识条目（兼容旧签名）。 */
    @Transactional(readOnly = true)
    public PagedResult<KnowledgeQuestion> list(Long topicId, PageRequest request) {
        return list(topicId, null, null, null, request);
    }

    /** 按专题、条目类型、标签与星标组合分页查询知识条目。 */
    @Transactional(readOnly = true)
    public PagedResult<KnowledgeQuestion> list(Long topicId, String entryType, String tag,
                                               Boolean starred, PageRequest request) {
        return list(topicId, entryType, tag, starred, null, request);
    }

    /** 按专题、条目类型、标签、星标与排序方式分页查询知识条目。 */
    @Transactional(readOnly = true)
    public PagedResult<KnowledgeQuestion> list(Long topicId, String entryType, String tag,
                                               Boolean starred, String sort, PageRequest request) {
        if (topicId != null) ensureTopicExists(topicId);
        String normalizedType = EntryType.normalizeNullable(entryType);
        String normalizedTag = (tag == null || tag.isBlank()) ? null : tag.trim();
        String normalizedSort = (sort != null && "recent".equalsIgnoreCase(sort.trim())) ? "recent" : null;
        PagedResult<KnowledgeQuestion> page = repository.findPage(topicId, normalizedType, normalizedTag, starred, normalizedSort, request);
        return attachTags(page);
    }

    @Transactional(readOnly = true)
    public List<KnowledgeQuestion> list(Long topicId) {
        List<KnowledgeQuestion> items;
        if (topicId == null) {
            items = repository.findAll();
        } else {
            ensureTopicExists(topicId);
            items = repository.findByTopicId(topicId);
        }
        return attachTags(items);
    }

    /** 数据库定向查询同一专题内的上一篇和下一篇。 */
    @Transactional(readOnly = true)
    public QuestionNeighbors neighbors(long id) {
        KnowledgeQuestion current = get(id);
        var previous = repository.findPrevious(current.topicId(), current.pinned(), current.sortOrder(), id)
                .map(item -> new QuestionNeighbors.QuestionLink(item.id(), item.questionText())).orElse(null);
        var next = repository.findNext(current.topicId(), current.pinned(), current.sortOrder(), id)
                .map(item -> new QuestionNeighbors.QuestionLink(item.id(), item.questionText())).orElse(null);
        return new QuestionNeighbors(previous, next);
    }

    /**
     * 随手回顾：按方案 B（相对平方反比）加权随机抽取一篇知识条目并递增该条目权重，权重越小抽中概率越大。
     * 若仅存在单篇条目则允许回落到当前条目。
     */
    @Transactional
    public RandomQuestion random(Long excludeId) {
        List<QuestionRandomWeight> candidates = repository.findRandomWeightCandidates(excludeId);
        if ((candidates == null || candidates.isEmpty()) && excludeId != null) {
            candidates = repository.findRandomWeightCandidates(null);
        }
        if (candidates != null && !candidates.isEmpty()) {
            List<WeightedEntry<Long>> entries = candidates.stream()
                    .map(item -> new WeightedEntry<>(item.questionId(), item.weight()))
                    .toList();
            long selectedId = randomSelector.draw(entries).value();
            repository.incrementRandomWeight(selectedId, LocalDateTime.now());
            return new RandomQuestion(selectedId);
        }
        // 兼容未提供权重候选查询的历史 Mock 实现
        return repository.findRandomId(excludeId)
                .or(() -> repository.findRandomId(null))
                .map(RandomQuestion::new)
                .orElseThrow(() -> new NoSuchElementException("暂无条目"));
    }

    /** 查询全库随手回顾权重统计信息（总条目数、已回顾数、累计回顾次数与权重区间）。 */
    @Transactional(readOnly = true)
    public RandomWeightStats randomWeightStats() {
        List<QuestionRandomWeight> candidates = repository.findRandomWeightCandidates(null);
        if (candidates == null || candidates.isEmpty()) {
            return new RandomWeightStats(0, 0, 0, 0, 0);
        }
        int reviewed = 0;
        int totalDraws = 0;
        int minWeight = Integer.MAX_VALUE;
        int maxWeight = Integer.MIN_VALUE;
        for (QuestionRandomWeight item : candidates) {
            if (item.drawCount() > 0) {
                reviewed++;
            }
            totalDraws += item.drawCount();
            minWeight = Math.min(minWeight, item.weight());
            maxWeight = Math.max(maxWeight, item.weight());
        }
        return new RandomWeightStats(candidates.size(), reviewed, totalDraws, minWeight, maxWeight);
    }

    /** 重置全库随手回顾权重为统一初始值 1，并返回最新统计信息。 */
    @Transactional
    public RandomWeightStats resetRandomWeights() {
        repository.resetAllRandomWeights();
        return randomWeightStats();
    }

    /** 兼容旧调用方的更新方法。 */
    @Transactional
    public KnowledgeQuestion update(long id, Long topicId, String questionText,
                                    String answerText, Integer sortOrder) {
        return update(id, topicId, questionText, answerText, null, null, null, null, null, null, sortOrder);
    }

    /** 更新知识条目；未提供的字段保留原值，正文/摘要/来源传空字符串可清除，tags 传空列表可清空。 */
    @Transactional
    public KnowledgeQuestion update(long id, Long topicId, String questionText, String answerText,
                                    String entryType, String summary, String sourceUrl,
                                    List<String> tags, Boolean starred, Boolean pinned, Integer sortOrder) {
        KnowledgeQuestion old = get(id);
        List<String> normalizedTags = KnowledgeTagApplicationService.normalizeTagNames(tags);
        KnowledgeQuestion question = new KnowledgeQuestion(id,
                topicId == null ? old.topicId() : topicId,
                questionText == null ? old.questionText() : questionText,
                answerText == null ? old.answerText() : answerText,
                entryType == null ? old.entryType() : entryType,
                summary == null ? old.summary() : summary,
                sourceUrl == null ? old.sourceUrl() : sourceUrl,
                starred == null ? old.starred() : starred,
                pinned == null ? old.pinned() : pinned,
                normalizedTags == null ? old.tags() : normalizedTags,
                sortOrder == null ? old.sortOrder() : sortOrder,
                old.createdAt(), old.updatedAt());
        ensureTopicExists(question.topicId());
        try {
            if (repository.update(question) == 0) {
                throw new NoSuchElementException("条目不存在: " + id);
            }
            if (tagRepository != null && normalizedTags != null) {
                tagRepository.replaceEntryTags(id, normalizedTags);
            }
        } catch (DataIntegrityViolationException ex) {
            throw new IllegalArgumentException("条目更新失败，请检查所属专题和数据库约束", ex);
        }
        return get(id);
    }

    /** 切换或设置星标收藏状态。 */
    @Transactional
    public KnowledgeQuestion toggleStar(long id, Boolean starred) {
        KnowledgeQuestion current = get(id);
        boolean nextState = starred == null ? !current.starred() : starred;
        if (repository.updateStarred(id, nextState) == 0) {
            throw new NoSuchElementException("条目不存在: " + id);
        }
        return get(id);
    }

    /** 切换或设置专题置顶状态。 */
    @Transactional
    public KnowledgeQuestion togglePin(long id, Boolean pinned) {
        KnowledgeQuestion current = get(id);
        boolean nextState = pinned == null ? !current.pinned() : pinned;
        if (repository.updatePinned(id, nextState) == 0) {
            throw new NoSuchElementException("条目不存在: " + id);
        }
        return get(id);
    }

    @Transactional
    public boolean delete(long id) {
        get(id);
        return repository.deleteById(id) > 0;
    }

    private KnowledgeQuestion attachTags(KnowledgeQuestion question) {
        if (tagRepository == null || question.id() == null) return question;
        return question.withTags(tagRepository.findTagNamesByEntryId(question.id()));
    }

    private List<KnowledgeQuestion> attachTags(List<KnowledgeQuestion> items) {
        if (tagRepository == null || items.isEmpty()) return items;
        List<Long> ids = items.stream().map(KnowledgeQuestion::id).filter(java.util.Objects::nonNull).toList();
        if (ids.isEmpty()) return items;
        Map<Long, List<String>> tagMap = tagRepository.findTagNamesByEntryIds(ids);
        return items.stream().map(item -> item.withTags(tagMap.getOrDefault(item.id(), List.of()))).toList();
    }

    private PagedResult<KnowledgeQuestion> attachTags(PagedResult<KnowledgeQuestion> page) {
        if (tagRepository == null || page.items().isEmpty()) return page;
        return new PagedResult<>(page.pageNum(), page.pageSize(), page.total(), page.pages(), page.hasNext(),
                attachTags(page.items()));
    }

    private void ensureTopicExists(long topicId) {
        if (topicId <= 0) throw new IllegalArgumentException("专题ID必须大于0");
        if (topicRepository.findById(topicId).isEmpty()) {
            throw new NoSuchElementException("专题不存在: " + topicId);
        }
    }

    private void checkId(long id) {
        if (id <= 0) throw new IllegalArgumentException("条目ID必须大于0");
    }
}
