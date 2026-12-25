package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.question.domain.model.EntryType;
import com.example.backend.knowledge.search.domain.model.SearchMode;
import com.example.backend.knowledge.search.domain.model.SearchQuery;
import com.example.backend.knowledge.shared.domain.service.EntryPlainTextExtractor;
import com.example.backend.knowledge.tag.domain.repository.KnowledgeTagRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 知识搜索应用服务：支持普通关键词模糊搜索与精确搜索，并支持按条目类型、标签与星标组合过滤。
 */
@Service
public class KnowledgeSearchService {
    public static final int MAX_KEYWORD_LENGTH = SearchQuery.MAX_KEYWORD_LENGTH;
    public static final int MAX_TERMS = SearchQuery.MAX_TERMS;
    public static final int MAX_PAGE_SIZE = 50;
    static final int CANDIDATE_LIMIT = 500;
    static final int EXCERPT_LENGTH = 160;
    static final int EXACT_MATCH_SCORE = 10_000;

    private final KnowledgeSearchRepository repository;
    private final KnowledgeTagRepository tagRepository;

    /** 兼容既有单元测试的单参构造器。 */
    public KnowledgeSearchService(KnowledgeSearchRepository repository) {
        this(repository, null);
    }

    @Autowired
    public KnowledgeSearchService(KnowledgeSearchRepository repository, KnowledgeTagRepository tagRepository) {
        this.repository = repository;
        this.tagRepository = tagRepository;
    }

    @Transactional(readOnly = true)
    public KnowledgeSearchResult search(String keyword, String type, int page, int size) {
        return search(keyword, SearchMode.KEYWORD.value(), type, null, null, null, page, size);
    }

    @Transactional(readOnly = true)
    public KnowledgeSearchResult search(String keyword, String mode, String type, int page, int size) {
        return search(keyword, mode, type, null, null, null, page, size);
    }

    /**
     * 按指定搜索模式及可选的条目类型/标签/星标过滤条件检索知识库内容。
     */
    @Transactional(readOnly = true)
    public KnowledgeSearchResult search(String keyword, String mode, String type,
                                        String entryType, String tag, Boolean starred, int page, int size) {
        SearchMode searchMode = SearchMode.fromValue(mode);
        SearchQuery query = SearchQuery.of(keyword, searchMode);
        KnowledgeSearchKind filter = parseType(type);
        String normalizedEntryType = EntryType.normalizeNullable(entryType);
        String normalizedTag = (tag == null || tag.isBlank()) ? null : tag.trim();
        if (page < 1) throw new IllegalArgumentException("页码必须大于 0");
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("每页条数必须在 1 到 " + MAX_PAGE_SIZE + " 之间");
        }

        if (searchMode == SearchMode.EXACT) {
            return searchExact(query, filter, normalizedEntryType, normalizedTag, starred, page, size);
        }
        return searchByKeywords(query, filter, normalizedEntryType, normalizedTag, starred, page, size);
    }

    /** 按融合排名分页，仅为当前页加载正文与标签，跳过已不存在的题目。 */
    @Transactional(readOnly = true)
    public KnowledgeSearchResult assembleSmart(String keyword, List<Long> ids, String engine, int page, int size) {
        return assembleSmart(keyword, ids, engine, page, size, Map.of());
    }

    @Transactional(readOnly = true)
    public KnowledgeSearchResult assembleSmart(String keyword, List<Long> ids, String engine, int page, int size, Map<Long, Integer> scores) {
        List<KnowledgeSearchCandidate> candidates = repository.findQuestionsByIds(ids);
        int total = candidates.size();
        int totalPages = Math.max(1, (total + size - 1) / size);
        int currentPage = Math.min(page, totalPages);
        int from = (currentPage - 1) * size;
        List<String> terms = SearchQuery.parseTerms(keyword);
        List<KnowledgeSearchResult.Hit> hits = candidates.subList(from, Math.min(total, from + size))
                .stream().map(candidate -> {
                    var hit = toRankedHit(candidate, terms);
                    return scores.containsKey(hit.id()) ? hit.withScore(scores.get(hit.id())) : hit;
                }).toList();
        return new KnowledgeSearchResult(keyword, "smart", terms, "question", currentPage, size, total,
                totalPages, new KnowledgeSearchResult.Counts(total, 0, 0, total), false,
                attachTags(attachQuestionBodies(hits, terms)), engine);
    }

    private KnowledgeSearchResult searchExact(SearchQuery query, KnowledgeSearchKind filter,
                                              String entryType, String tag, Boolean starred, int page, int size) {
        long questionId = query.exactQuestionId().orElseThrow();
        Optional<KnowledgeSearchCandidate> found = repository.findQuestionById(questionId);
        List<KnowledgeSearchResult.Hit> questionHits = found.map(candidate -> {
            KnowledgeSearchResult.Hit hit = toExactHit(candidate);
            List<String> tags = tagRepository == null ? List.of() : tagRepository.findTagNamesByEntryId(candidate.id());
            hit = hit.withTags(tags);
            if (entryType != null && !entryType.equalsIgnoreCase(hit.entryType())) return List.<KnowledgeSearchResult.Hit>of();
            if (starred != null && hit.starred() != starred) return List.<KnowledgeSearchResult.Hit>of();
            if (tag != null && tags.stream().noneMatch(t -> t.equalsIgnoreCase(tag))) return List.<KnowledgeSearchResult.Hit>of();
            return List.of(hit);
        }).orElseGet(List::of);

        List<KnowledgeSearchResult.Hit> matched =
                (filter == null || filter == KnowledgeSearchKind.QUESTION) ? questionHits : List.of();
        int total = matched.size();
        int totalPages = Math.max(1, (total + size - 1) / size);
        int currentPage = Math.min(page, totalPages);
        int from = (currentPage - 1) * size;
        List<KnowledgeSearchResult.Hit> items = List.copyOf(matched.subList(from, Math.min(total, from + size)));

        int questionCount = questionHits.size();
        KnowledgeSearchResult.Counts counts = new KnowledgeSearchResult.Counts(questionCount, 0, 0, questionCount);
        return new KnowledgeSearchResult(query.normalizedKeyword(), SearchMode.EXACT.value(), List.of(),
                filter == null ? "all" : filter.value(), currentPage, size, total, totalPages, counts, false, items);
    }

    private KnowledgeSearchResult searchByKeywords(SearchQuery query, KnowledgeSearchKind filter,
                                                   String entryType, String tag, Boolean starred, int page, int size) {
        List<String> terms = query.terms();
        String lead = query.leadTerm();
        boolean hasEntryFilter = entryType != null || tag != null || starred != null;
        Map<KnowledgeSearchKind, List<KnowledgeSearchResult.Hit>> byKind = new EnumMap<>(KnowledgeSearchKind.class);
        boolean truncated = false;
        for (KnowledgeSearchKind kind : KnowledgeSearchKind.values()) {
            if (hasEntryFilter && kind != KnowledgeSearchKind.QUESTION) {
                byKind.put(kind, List.of());
                continue;
            }
            List<KnowledgeSearchCandidate> candidates = (kind == KnowledgeSearchKind.QUESTION && hasEntryFilter)
                    ? repository.searchQuestions(terms, lead, entryType, tag, starred, CANDIDATE_LIMIT)
                    : repository.search(kind, terms, lead, CANDIDATE_LIMIT);
            truncated |= candidates.size() >= CANDIDATE_LIMIT;
            byKind.put(kind, candidates.stream().map(candidate -> toRankedHit(candidate, terms)).toList());
        }

        List<KnowledgeSearchResult.Hit> matched = new ArrayList<>();
        for (KnowledgeSearchKind kind : KnowledgeSearchKind.values()) {
            if (filter == null || filter == kind) matched.addAll(byKind.get(kind));
        }
        matched.sort(Comparator.comparingInt(KnowledgeSearchResult.Hit::score).reversed());

        int total = matched.size();
        int totalPages = Math.max(1, (total + size - 1) / size);
        int currentPage = Math.min(page, totalPages);
        int from = (currentPage - 1) * size;
        // total 仍为截断后的候选数，每种类型最多 CANDIDATE_LIMIT 条。
        List<KnowledgeSearchResult.Hit> pageItems = attachTags(attachQuestionBodies(
                List.copyOf(matched.subList(from, Math.min(total, from + size))), terms));

        int categories = byKind.get(KnowledgeSearchKind.CATEGORY).size();
        int topics = byKind.get(KnowledgeSearchKind.TOPIC).size();
        int questions = byKind.get(KnowledgeSearchKind.QUESTION).size();
        KnowledgeSearchResult.Counts counts = new KnowledgeSearchResult.Counts(
                categories + topics + questions, categories, topics, questions);
        return new KnowledgeSearchResult(query.normalizedKeyword(), SearchMode.KEYWORD.value(), terms,
                filter == null ? "all" : filter.value(), currentPage, size, total, totalPages, counts, truncated, pageItems);
    }

    /** 仅对当前页条目批量读取正文，并保持原有相关度排序。 */
    private List<KnowledgeSearchResult.Hit> attachQuestionBodies(List<KnowledgeSearchResult.Hit> hits, List<String> terms) {
        List<Long> ids = hits.stream()
                .filter(hit -> KnowledgeSearchKind.QUESTION.value().equals(hit.kind()))
                .map(KnowledgeSearchResult.Hit::id).toList();
        if (ids.isEmpty()) return hits;
        Map<Long, String> bodies = repository.findQuestionBodies(ids);
        return hits.stream().map(hit -> {
            if (!KnowledgeSearchKind.QUESTION.value().equals(hit.kind())) return hit;
            String text = EntryPlainTextExtractor.extract(bodies.getOrDefault(hit.id(), ""));
            // 在原始字符串上定位，避免大小写转换改变 Unicode 字符偏移。
            int first = -1;
            for (String term : terms) {
                if (first == 0) break;
                int last = text.length() - term.length();
                if (first > 0) last = Math.min(last, first - 1);
                for (int i = 0; i <= last; i++) {
                    if (text.regionMatches(true, i, term, 0, term.length())) {
                        if (first < 0 || i < first) first = i;
                        break;
                    }
                }
            }
            boolean answerMatch = first >= 0;
            String preview = hit.summary() == null ? "" : hit.summary();
            if (answerMatch) {
                int length = text.codePointCount(0, text.length());
                int position = text.codePointCount(0, first);
                int start = Math.max(0, Math.min(position - 35, length - EXCERPT_LENGTH));
                int end = Math.min(length, start + EXCERPT_LENGTH);
                preview = (start > 0 ? "…" : "")
                        + text.substring(text.offsetByCodePoints(0, start), text.offsetByCodePoints(0, end))
                        + (end < length ? "…" : "");
            } else if (preview.isBlank() && !text.isEmpty()) {
                // 未填写摘要时保留正文开头预览，但不标记为正文命中。
                int length = text.codePointCount(0, text.length());
                int end = Math.min(length, EXCERPT_LENGTH);
                preview = text.substring(0, text.offsetByCodePoints(0, end))
                        + (end < length ? "…" : "");
            }
            return new KnowledgeSearchResult.Hit(hit.kind(), hit.id(), hit.title(), preview,
                    hit.breadcrumb(), answerMatch, hit.score(), hit.entryType(), hit.summary(),
                    hit.starred(), hit.pinned(), hit.tags());
        }).toList();
    }

    private List<KnowledgeSearchResult.Hit> attachTags(List<KnowledgeSearchResult.Hit> hits) {
        if (tagRepository == null || hits.isEmpty()) return hits;
        List<Long> questionIds = hits.stream()
                .filter(hit -> KnowledgeSearchKind.QUESTION.value().equals(hit.kind()))
                .map(KnowledgeSearchResult.Hit::id)
                .toList();
        if (questionIds.isEmpty()) return hits;
        Map<Long, List<String>> tagMap = tagRepository.findTagNamesByEntryIds(questionIds);
        return hits.stream().map(hit -> KnowledgeSearchKind.QUESTION.value().equals(hit.kind())
                ? hit.withTags(tagMap.getOrDefault(hit.id(), List.of())) : hit).toList();
    }

    static List<String> parseTerms(String keyword) {
        return SearchQuery.parseTerms(keyword);
    }

    private static KnowledgeSearchKind parseType(String type) {
        if (type == null || type.isBlank() || "all".equalsIgnoreCase(type.strip())) return null;
        try {
            return KnowledgeSearchKind.valueOf(type.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("不支持的搜索类型: " + type, ex);
        }
    }

    private static KnowledgeSearchResult.Hit toExactHit(KnowledgeSearchCandidate candidate) {
        String title = EntryPlainTextExtractor.extract(candidate.title());
        String summary = EntryPlainTextExtractor.extractNullable(candidate.summary());
        String breadcrumb = candidate.breadcrumb() == null || candidate.breadcrumb().isBlank()
                ? defaultBreadcrumb(candidate.kind()) : candidate.breadcrumb();
        String preview = (summary != null && !summary.isBlank()) ? summary : excerpt(candidate, List.of());
        return new KnowledgeSearchResult.Hit(candidate.kind().value(), candidate.id(), title,
                preview, breadcrumb, false, EXACT_MATCH_SCORE,
                candidate.entryType(), summary, candidate.starred(), candidate.pinned(), List.of());
    }

    private static KnowledgeSearchResult.Hit toRankedHit(KnowledgeSearchCandidate candidate, List<String> terms) {
        // 相关度分数只依赖标题，延迟读取正文不会改变候选排序。
        if (candidate.kind() == KnowledgeSearchKind.QUESTION) {
            String title = EntryPlainTextExtractor.extract(candidate.title());
            String heading = title.toLowerCase(Locale.ROOT);
            String summary = EntryPlainTextExtractor.extractNullable(candidate.summary());
            int score = 0;
            for (String term : terms) {
                if (heading.equals(term)) score += 120;
                else if (heading.startsWith(term)) score += 90;
                else if (heading.contains(term)) score += 65;
                else score += 20;
            }
            String breadcrumb = candidate.breadcrumb() == null || candidate.breadcrumb().isBlank()
                    ? defaultBreadcrumb(candidate.kind()) : candidate.breadcrumb();
            return new KnowledgeSearchResult.Hit(candidate.kind().value(), candidate.id(), title,
                    "", breadcrumb, false, score, candidate.entryType(), summary,
                    candidate.starred(), candidate.pinned(), List.of());
        }
        return toHit(candidate, terms);
    }

    private static KnowledgeSearchResult.Hit toHit(KnowledgeSearchCandidate candidate, List<String> terms) {
        // 标题、摘要与正文统一基于纯文本计算相关性与展示内容，避免 HTML/CSS/JS 源码干扰评分或泄露到卡片。
        String title = EntryPlainTextExtractor.extract(candidate.title());
        String summary = EntryPlainTextExtractor.extractNullable(candidate.summary());
        String bodyText = EntryPlainTextExtractor.extract(candidate.body());
        String heading = title.toLowerCase(Locale.ROOT);
        String details = bodyText.toLowerCase(Locale.ROOT);
        int score = 0;
        boolean bodyMatch = false;
        for (String term : terms) {
            if (heading.equals(term)) score += 120;
            else if (heading.startsWith(term)) score += 90;
            else if (heading.contains(term)) score += 65;
            else {
                score += 20;
                bodyMatch = true;
            }
            bodyMatch |= details.contains(term);
        }
        String breadcrumb = candidate.breadcrumb() == null || candidate.breadcrumb().isBlank()
                ? defaultBreadcrumb(candidate.kind()) : candidate.breadcrumb();
        String excerptText = excerpt(candidate, terms, bodyText, details);
        if (excerptText.isEmpty() && summary != null) {
            excerptText = summary;
        }
        return new KnowledgeSearchResult.Hit(candidate.kind().value(), candidate.id(), title,
                excerptText, breadcrumb,
                candidate.kind() == KnowledgeSearchKind.QUESTION && bodyMatch, score,
                candidate.entryType(), summary, candidate.starred(), candidate.pinned(), List.of());
    }

    private static String defaultBreadcrumb(KnowledgeSearchKind kind) {
        return switch (kind) {
            case CATEGORY -> "知识分类";
            case TOPIC -> "知识专题";
            case QUESTION -> "知识条目";
        };
    }

    /** 从候选正文窗口中提取纯文本摘要，定位首个命中词并补齐前后省略号。 */
    static String excerpt(KnowledgeSearchCandidate candidate, List<String> terms) {
        String text = EntryPlainTextExtractor.extract(candidate.body());
        if (text == null || text.isEmpty()) return "";
        return excerpt(candidate, terms, text, text.toLowerCase(Locale.ROOT));
    }

    /** 复用评分阶段的纯文本及其小写形式；调用方保证 lower 为对应正文的非空引用。 */
    private static String excerpt(KnowledgeSearchCandidate candidate, List<String> terms, String text, String lower) {
        if (text == null || text.isEmpty()) return "";
        String raw = candidate.body() == null ? "" : candidate.body();
        boolean cutBefore = candidate.bodyOffset() > 1;
        boolean cutAfter = candidate.bodyOffset() - 1 + raw.length() < candidate.bodyLength();
        int first = terms.stream().mapToInt(lower::indexOf).filter(index -> index >= 0).min().orElse(0);
        int start = Math.max(0, Math.min(first - 35, text.length() - EXCERPT_LENGTH));
        int end = Math.min(text.length(), start + EXCERPT_LENGTH);
        return (cutBefore || start > 0 ? "…" : "") + text.substring(start, end)
                + (cutAfter || end < text.length() ? "…" : "");
    }
}
