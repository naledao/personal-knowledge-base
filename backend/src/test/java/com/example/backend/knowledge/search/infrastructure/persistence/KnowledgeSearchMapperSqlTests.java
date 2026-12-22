package com.example.backend.knowledge.search.infrastructure.persistence;

import java.lang.reflect.Method;
import java.util.List;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 验证搜索 Mapper 的知识条目 SQL 仅面向纯文本列并结合 ngram 全文索引，不再扫描原始 LONGTEXT answer_text。 */
class KnowledgeSearchMapperSqlTests {
    @Test
    void questionSearchQueriesUsePlainTextColumnsAndFullTextIndex() throws Exception {
        String[] sqls = {
            selectSql("searchQuestions", List.class, String.class, String.class, int.class),
            selectSql("searchQuestionsFiltered", List.class, String.class, String.class, String.class, String.class, Boolean.class, int.class)
        };
        for (String sql : sqls) {
            assertThat(sql).contains("MATCH(q.question_plain_text, q.summary_plain_text, q.answer_plain_text) AGAINST(#{ftQuery} IN BOOLEAN MODE)");
            assertThat(sql).contains("q.question_plain_text LIKE #{p}");
            assertThat(sql).contains("q.summary_plain_text LIKE #{p}");
            assertThat(sql).contains("q.answer_plain_text LIKE #{p}");
            assertThat(sql).contains("NULL AS body, 0 AS bodyOffset, 0 AS bodyLength").doesNotContain("LOCATE(", "SUBSTRING(", "CHAR_LENGTH(");
            assertThat(sql).doesNotContain("q.answer_text");
        }
    }

    @Test
    void exactIdQueryReadsPlainTextBodyWithoutRawAnswerText() throws Exception {
        String sql = selectSql("findQuestionById", long.class);
        assertThat(sql).contains("q.answer_plain_text");
        assertThat(sql).doesNotContain("q.answer_text");
    }

    @Test
    void batchBodyQueryUsesBoundIdsAndPlainText() throws Exception {
        assertThat(selectSql("findQuestionBodies", List.class))
                .contains("q.answer_plain_text AS body", "collection='ids'", "#{id}")
                .doesNotContain("q.answer_text", "LOCATE(", "SUBSTRING(", "${");
    }

    private String selectSql(String methodName, Class<?>... parameterTypes) throws Exception {
        Method method = KnowledgeSearchMapper.class.getDeclaredMethod(methodName, parameterTypes);
        Select select = method.getAnnotation(Select.class);
        assertThat(select).isNotNull();
        return String.join(" ", select.value());
    }
}
