package com.example.backend.knowledge.search.infrastructure.persistence;

import com.example.backend.knowledge.search.application.KnowledgeSearchCandidate;
import com.example.backend.knowledge.search.application.KnowledgeSearchKind;
import com.example.backend.knowledge.search.application.KnowledgeSearchRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Repository;

/** 搜索仓储的 MyBatis 实现：负责 LIKE 模式转义、ngram 全文索引查询构建、按类型分派查询以及按主键精确查询条目。 */
@Repository
public class MyBatisKnowledgeSearchRepository implements KnowledgeSearchRepository {
    /** 仅包含 Unicode 字母或数字的词项才适合进入 MySQL ngram 全文索引布尔检索，避免标点与运算符引起语法或分词偏差。 */
    private static final Pattern FULLTEXT_SAFE_TERM = Pattern.compile("^[\\p{L}\\p{N}]+$");
    /** MySQL InnoDB 默认停用词列表：整词命中停用词时跳过全文索引预过滤，平滑回退到纯文本 LIKE 防止漏召回。 */
    private static final Set<String> INNODB_DEFAULT_STOPWORDS = Set.of(
            "a", "about", "an", "are", "as", "at", "be", "by", "com", "de", "en", "for", "from",
            "how", "i", "in", "is", "it", "la", "of", "on", "or", "that", "the", "this", "to",
            "und", "was", "what", "when", "where", "who", "will", "with", "www");

    private final KnowledgeSearchMapper mapper;

    public MyBatisKnowledgeSearchRepository(KnowledgeSearchMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<KnowledgeSearchCandidate> search(KnowledgeSearchKind kind, List<String> terms, String lead, int limit) {
        List<String> patterns = terms.stream().map(term -> "%" + escapeLike(term) + "%").toList();
        List<KnowledgeSearchRow> rows = switch (kind) {
            case CATEGORY -> mapper.searchCategories(patterns, lead, limit);
            case TOPIC -> mapper.searchTopics(patterns, lead, limit);
            case QUESTION -> mapper.searchQuestions(patterns, buildFullTextBooleanQuery(terms), lead, limit);
        };
        return rows.stream().map(row -> row.toCandidate(kind)).toList();
    }

    @Override
    public List<KnowledgeSearchCandidate> searchQuestions(List<String> terms, String lead,
                                                          String entryType, String tag, Boolean starred, int limit) {
        if (entryType == null && tag == null && starred == null) {
            return search(KnowledgeSearchKind.QUESTION, terms, lead, limit);
        }
        List<String> patterns = terms.stream().map(term -> "%" + escapeLike(term) + "%").toList();
        String ftQuery = buildFullTextBooleanQuery(terms);
        return mapper.searchQuestionsFiltered(patterns, ftQuery, lead, entryType, tag, starred, limit)
                .stream().map(row -> row.toCandidate(KnowledgeSearchKind.QUESTION)).toList();
    }

    @Override
    public List<KnowledgeSearchCandidate> findQuestionsByIds(List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        Map<Long, KnowledgeSearchCandidate> byId = new HashMap<>();
        for (KnowledgeSearchRow row : mapper.findQuestionsByIds(ids)) {
            byId.put(row.getId(), row.toCandidate(KnowledgeSearchKind.QUESTION));
        }
        return ids.stream().distinct().filter(byId::containsKey).map(byId::get).toList();
    }

    @Override
    public Optional<KnowledgeSearchCandidate> findQuestionById(long id) {
        KnowledgeSearchRow row = mapper.findQuestionById(id);
        return Optional.ofNullable(row).map(r -> r.toCandidate(KnowledgeSearchKind.QUESTION));
    }

    @Override
    public Map<Long, String> findQuestionBodies(List<Long> ids) {
        // 空页不生成 IN ()；正文为空时统一使用空串。
        if (ids == null || ids.isEmpty()) return Map.of();
        Map<Long, String> bodies = new HashMap<>();
        for (KnowledgeSearchRow row : mapper.findQuestionBodies(ids)) {
            bodies.put(row.getId(), row.getBody() == null ? "" : row.getBody());
        }
        return bodies;
    }

    static String escapeLike(String term) {
        return term.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    /**
     * 为 MySQL ngram 全文索引构造 IN BOOLEAN MODE 检索串（如 +"redis" +"持久化"）。
     * 对单字符词、含特殊符号的词或 InnoDB 默认停用词跳过全文预过滤，由纯文本 LIKE 兜底确保零漏召回。
     */
    static String buildFullTextBooleanQuery(List<String> terms) {
        if (terms == null || terms.isEmpty()) return null;
        List<String> tokens = new ArrayList<>();
        for (String term : terms) {
            if (isFullTextEligible(term)) {
                tokens.add("+\"" + term + "\"");
            }
        }
        return tokens.isEmpty() ? null : String.join(" ", tokens);
    }

    private static boolean isFullTextEligible(String term) {
        if (term == null || term.codePointCount(0, term.length()) < 2) return false;
        if (!FULLTEXT_SAFE_TERM.matcher(term).matches()) return false;
        return !INNODB_DEFAULT_STOPWORDS.contains(term.toLowerCase(Locale.ROOT));
    }
}
