package com.example.backend.knowledge.search.infrastructure.persistence;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 搜索 MyBatis Mapper。 */
@Mapper
public interface KnowledgeSearchMapper {
    // 在数据库截断候选之前优先保留命中标题的结果；最终相关性仍由应用层评分。
    // 无关键词时 foreach 不输出内容，沿用原有排序。
    String TITLE_PRIORITY_START = "<foreach collection='patterns' item='p' open='(' separator=' + ' close=') DESC, '>"
            + "CASE WHEN ";
    String TITLE_PRIORITY_END = " LIKE #{p} ESCAPE '!' THEN 1 ELSE 0 END</foreach>";

    String CATEGORY_BODY =
            "SUBSTRING(c.description, GREATEST(1, COALESCE(LOCATE(#{lead}, c.description), 0) - 60), 600) AS body, "
            + "GREATEST(1, COALESCE(LOCATE(#{lead}, c.description), 0) - 60) AS bodyOffset, "
            + "COALESCE(CHAR_LENGTH(c.description), 0) AS bodyLength";
    String CATEGORY_MATCH = "<where><foreach collection='patterns' item='p'>"
            + " AND (c.name LIKE #{p} ESCAPE '!' OR c.description LIKE #{p} ESCAPE '!')</foreach></where>";

    String TOPIC_BODY =
            "SUBSTRING(t.description, GREATEST(1, COALESCE(LOCATE(#{lead}, t.description), 0) - 60), 600) AS body, "
            + "GREATEST(1, COALESCE(LOCATE(#{lead}, t.description), 0) - 60) AS bodyOffset, "
            + "COALESCE(CHAR_LENGTH(t.description), 0) AS bodyLength";
    String TOPIC_MATCH = "<where><foreach collection='patterns' item='p'>"
            + " AND (t.title LIKE #{p} ESCAPE '!' OR t.description LIKE #{p} ESCAPE '!')</foreach></where>";

    String QUESTION_BODY =
            "SUBSTRING(q.answer_text, GREATEST(1, COALESCE(LOCATE(#{lead}, q.answer_text), 0) - 60), 600) AS body, "
            + "GREATEST(1, COALESCE(LOCATE(#{lead}, q.answer_text), 0) - 60) AS bodyOffset, "
            + "COALESCE(CHAR_LENGTH(q.answer_text), 0) AS bodyLength";
    String QUESTION_META = ", q.entry_type AS entryType, q.summary AS summary, q.starred AS starred, q.pinned AS pinned";
    String QUESTION_MATCH = "<where><foreach collection='patterns' item='p'>"
            + " AND (q.question_text LIKE #{p} ESCAPE '!' OR q.summary LIKE #{p} ESCAPE '!' OR q.answer_text LIKE #{p} ESCAPE '!')</foreach>"
            + "<if test='entryType != null'> AND q.entry_type = #{entryType}</if>"
            + "<if test='starred != null'> AND q.starred = #{starred}</if>"
            + "<if test='tag != null'> AND EXISTS (SELECT 1 FROM knowledge_entry_tag et JOIN knowledge_tag tg ON tg.id = et.tag_id WHERE et.entry_id = q.id AND tg.name = #{tag})</if>"
            + "</where>";

    @Select("<script>SELECT c.id AS id, c.name AS title, " + CATEGORY_BODY + ", NULL AS breadcrumb"
            + " FROM knowledge_category c " + CATEGORY_MATCH
            + " ORDER BY " + TITLE_PRIORITY_START + "c.name" + TITLE_PRIORITY_END
            + "c.sort_order, c.id LIMIT #{limit}</script>")
    List<KnowledgeSearchRow> searchCategories(@Param("patterns") List<String> patterns,
                                              @Param("lead") String lead, @Param("limit") int limit);

    @Select("<script>SELECT t.id AS id, t.title AS title, " + TOPIC_BODY + ", c.name AS breadcrumb"
            + " FROM knowledge_topic t JOIN knowledge_category c ON c.id = t.category_id " + TOPIC_MATCH
            + " ORDER BY " + TITLE_PRIORITY_START + "t.title" + TITLE_PRIORITY_END
            + "c.sort_order, c.id, t.sort_order, t.id LIMIT #{limit}</script>")
    List<KnowledgeSearchRow> searchTopics(@Param("patterns") List<String> patterns,
                                          @Param("lead") String lead, @Param("limit") int limit);

    @Select("<script>SELECT q.id AS id, q.question_text AS title, " + QUESTION_BODY
            + ", CONCAT_WS(' / ', c.name, t.title) AS breadcrumb" + QUESTION_META
            + " FROM knowledge_question q"
            + " JOIN knowledge_topic t ON t.id = q.topic_id"
            + " JOIN knowledge_category c ON c.id = t.category_id "
            + "<where><foreach collection='patterns' item='p'>"
            + " AND (q.question_text LIKE #{p} ESCAPE '!' OR q.summary LIKE #{p} ESCAPE '!' OR q.answer_text LIKE #{p} ESCAPE '!')</foreach></where>"
            + " ORDER BY " + TITLE_PRIORITY_START + "q.question_text" + TITLE_PRIORITY_END
            + "c.sort_order, c.id, t.sort_order, t.id, q.pinned DESC, q.sort_order, q.id LIMIT #{limit}</script>")
    List<KnowledgeSearchRow> searchQuestions(@Param("patterns") List<String> patterns,
                                             @Param("lead") String lead, @Param("limit") int limit);

    @Select("<script>SELECT q.id AS id, q.question_text AS title, " + QUESTION_BODY
            + ", CONCAT_WS(' / ', c.name, t.title) AS breadcrumb" + QUESTION_META
            + " FROM knowledge_question q"
            + " JOIN knowledge_topic t ON t.id = q.topic_id"
            + " JOIN knowledge_category c ON c.id = t.category_id " + QUESTION_MATCH
            + " ORDER BY " + TITLE_PRIORITY_START + "q.question_text" + TITLE_PRIORITY_END
            + "c.sort_order, c.id, t.sort_order, t.id, q.pinned DESC, q.sort_order, q.id LIMIT #{limit}</script>")
    List<KnowledgeSearchRow> searchQuestionsFiltered(@Param("patterns") List<String> patterns,
                                                     @Param("lead") String lead,
                                                     @Param("entryType") String entryType,
                                                     @Param("tag") String tag,
                                                     @Param("starred") Boolean starred,
                                                     @Param("limit") int limit);

    @Select("SELECT q.id AS id, q.question_text AS title, "
            + "SUBSTRING(q.answer_text, 1, 600) AS body, "
            + "1 AS bodyOffset, "
            + "COALESCE(CHAR_LENGTH(q.answer_text), 0) AS bodyLength, "
            + "CONCAT_WS(' / ', c.name, t.title) AS breadcrumb" + QUESTION_META
            + " FROM knowledge_question q "
            + "JOIN knowledge_topic t ON t.id = q.topic_id "
            + "JOIN knowledge_category c ON c.id = t.category_id "
            + "WHERE q.id = #{id}")
    KnowledgeSearchRow findQuestionById(@Param("id") long id);
}
