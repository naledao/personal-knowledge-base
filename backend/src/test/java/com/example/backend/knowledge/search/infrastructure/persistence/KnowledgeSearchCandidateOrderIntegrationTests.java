package com.example.backend.knowledge.search.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** 在隔离的 MySQL 库中验证标题命中不会在候选截断时丢失。 */
@EnabledIfEnvironmentVariable(named = "MCP_SETUP_TEST_JDBC_URL",
        matches = "jdbc:mysql://(127\\.0\\.0\\.1|localhost):[0-9]+/mcp_setup_test(\\?.*)?")
@SpringBootTest(properties = {
        "spring.datasource.url=${MCP_SETUP_TEST_JDBC_URL}",
        "spring.datasource.username=root",
        "spring.datasource.password=${MCP_SETUP_TEST_PASSWORD}",
        "spring.flyway.enabled=true",
        "mcp.auth.api-key=search-order-test-only"})
@Transactional
class KnowledgeSearchCandidateOrderIntegrationTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired KnowledgeSearchMapper mapper;

    private final String keyword = "责任链" + UUID.randomUUID();
    private long topicId;

    @BeforeEach
    void seedHeadingsAndDescriptions() {
        jdbc.update("INSERT INTO knowledge_category(name, description, sort_order) VALUES (?, ?, 0)",
                "其他分类 " + keyword.substring(3), keyword);
        jdbc.update("INSERT INTO knowledge_category(name, sort_order) VALUES (?, 1)", keyword);
        long categoryId = jdbc.queryForObject("SELECT id FROM knowledge_category WHERE name = ?", Long.class, keyword);
        jdbc.update("INSERT INTO knowledge_topic(category_id, title, description, sort_order) VALUES (?, ?, ?, 0)",
                categoryId, "其他专题", keyword);
        jdbc.update("INSERT INTO knowledge_topic(category_id, title, sort_order) VALUES (?, ?, 1)", categoryId, keyword);
        topicId = jdbc.queryForObject("SELECT id FROM knowledge_topic WHERE category_id = ? AND title = ?",
                Long.class, categoryId, keyword);
    }

    @Test
    void titleMatchesSurviveCategoryAndTopicCandidateLimits() {
        assertThat(mapper.searchCategories(patterns(), keyword, 1))
                .extracting(KnowledgeSearchRow::getTitle).containsExactly(keyword);
        assertThat(mapper.searchTopics(patterns(), keyword, 1))
                .extracting(KnowledgeSearchRow::getTitle).containsExactly(keyword);
    }

    @Test
    void questionTitleSurvivesFiveHundredBodyHitsWithAndWithoutFilters() {
        var bodyMatches = java.util.stream.IntStream.range(0, 500)
                .mapToObj(i -> new Object[] {topicId, "普通条目 " + i, "普通条目 " + i, keyword, keyword, i})
                .toList();
        jdbc.batchUpdate("""
                INSERT INTO knowledge_question(topic_id, question_text, question_plain_text, answer_text, answer_plain_text, sort_order, entry_type, starred)
                VALUES (?, ?, ?, ?, ?, ?, 'qa', 1)
                """, bodyMatches);
        jdbc.update("""
                INSERT INTO knowledge_question(topic_id, question_text, question_plain_text, sort_order, entry_type, starred)
                VALUES (?, ?, ?, 500, 'qa', 1)
                """, topicId, keyword, keyword);
        jdbc.update("""
                INSERT INTO knowledge_question(topic_id, question_text, question_plain_text, sort_order, entry_type, starred)
                VALUES (?, ?, ?, -1, 'note', 0)
                """, topicId, keyword + " 排除项", keyword + " 排除项");
        assertThat(mapper.searchQuestions(patterns(), keyword, 500))
                .hasSize(500)
                .extracting(KnowledgeSearchRow::getTitle).contains(keyword);
        assertThat(mapper.searchQuestionsFiltered(patterns(), keyword, "qa", null, true, 500))
                .hasSize(500)
                .extracting(KnowledgeSearchRow::getTitle).startsWith(keyword).doesNotContain(keyword + " 排除项");
    }

    @Test
    void filterOnlySearchRetainsTheOriginalQuestionOrder() {
        jdbc.update("""
                INSERT INTO knowledge_question(topic_id, question_text, question_plain_text, sort_order, entry_type, starred)
                VALUES (?, ?, ?, 2, 'qa', 1), (?, ?, ?, 1, 'qa', 1)
                """, topicId, keyword + " 后", keyword + " 后", topicId, keyword + " 先", keyword + " 先");
        assertThat(mapper.searchQuestionsFiltered(List.of(), "", "qa", null, true, 500).stream()
                .map(KnowledgeSearchRow::getTitle).filter(title -> title.startsWith(keyword)).toList())
                .containsExactly(keyword + " 先", keyword + " 后");
    }

    @Test
    void moreTitleMatchesWinBeforeTheLimitForMultiTermSearch() {
        String second = "原理" + keyword;
        jdbc.update("INSERT INTO knowledge_category(name, description, sort_order) VALUES (?, ?, 0)",
                keyword + " 单标题词", second);
        jdbc.update("INSERT INTO knowledge_category(name, sort_order) VALUES (?, 2)", second);
        assertThat(mapper.searchCategories(List.of("%" + keyword + "%", "%" + second + "%"), keyword, 1))
                .extracting(KnowledgeSearchRow::getTitle).containsExactly(second);
    }

    private List<String> patterns() {
        return List.of("%" + keyword + "%");
    }
}
