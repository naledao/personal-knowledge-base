package com.example.backend.knowledge.question.infrastructure.persistence;

import java.lang.reflect.Method;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 验证知识条目 Mapper 的 SQL 投影策略：仅详情查询读取 answer_text，列表与邻接查询均省略正文。 */
class KnowledgeQuestionMapperSqlTests {
    @Test
    void detailQuerySelectsFullAnswerText() throws Exception {
        String sql = selectSql("findById", long.class);
        assertThat(sql).contains("q.answer_text");
        assertThat(sql).doesNotContain("NULL AS answer_text");
    }

    @Test
    void listAndNeighborQueriesOmitAnswerText() throws Exception {
        String[] listSqls = {
            selectSql("findAll"),
            selectSql("findByTopicId", long.class),
            selectSql("findFiltered", Long.class, String.class, String.class, Boolean.class, String.class),
            selectSql("findPrevious", long.class, boolean.class, int.class, long.class),
            selectSql("findNext", long.class, boolean.class, int.class, long.class)
        };
        for (String sql : listSqls) {
            assertThat(sql).contains("NULL AS answer_text");
            assertThat(sql).doesNotContain("q.answer_text");
        }
    }

    private String selectSql(String methodName, Class<?>... parameterTypes) throws Exception {
        Method method = KnowledgeQuestionMapper.class.getDeclaredMethod(methodName, parameterTypes);
        Select select = method.getAnnotation(Select.class);
        assertThat(select).isNotNull();
        return String.join(" ", select.value());
    }
}