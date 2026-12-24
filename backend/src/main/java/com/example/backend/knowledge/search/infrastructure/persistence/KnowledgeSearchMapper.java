package com.example.backend.knowledge.search.infrastructure.persistence;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 搜索 MyBatis Mapper：知识条目检索统一面向纯文本列，并结合 ngram 全文索引加速召回。 */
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

    /** 关键词候选仅返回轻量投影，正文在应用层分页后批量读取。 */
    String QUESTION_BODY = "NULL AS body, 0 AS bodyOffset, 0 AS bodyLength";
    String QUESTION_META = ", q.entry_type AS entryType, COALESCE(q.summary_plain_text, q.summary) AS summary, q.starred AS starred, q.pinned AS pinned";
    /** 当存在满足 ngram 边界条件的关键词时，优先使用组合全文索引预过滤候选集。 */
    String QUESTION_FULLTEXT_FILTER =
            "<if test='ftQuery != null and ftQuery != &quot;&quot;'>"
            + " AND MATCH(q.question_plain_text, q.summary_plain_text, q.answer_plain_text) AGAINST(#{ftQuery} IN BOOLEAN MODE)"
            + "</if>";
    /** 在纯文本检索列上执行精确子串校验；当全文索引不可用（如单字符/标点词）时平滑回退为此条件。 */
    String QUESTION_LIKE_FILTER = "<foreach collection='patterns' item='p'>"
            + " AND (q.question_plain_text LIKE #{p} ESCAPE '!' OR q.summary_plain_text LIKE #{p} ESCAPE '!' OR q.answer_plain_text LIKE #{p} ESCAPE '!')</foreach>";
    String QUESTION_MATCH = "<where>" + QUESTION_FULLTEXT_FILTER + QUESTION_LIKE_FILTER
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

    /** 关键词检索知识条目：面向纯文本检索列，按需走 ngram 全文索引预过滤，并按纯文本题干命中优先排序。 */
    @Select("<script>SELECT q.id AS id, COALESCE(q.question_plain_text, q.question_text) AS title, " + QUESTION_BODY
            + ", CONCAT_WS(' / ', c.name, t.title) AS breadcrumb" + QUESTION_META
            + " FROM knowledge_question q"
            + " JOIN knowledge_topic t ON t.id = q.topic_id"
            + " JOIN knowledge_category c ON c.id = t.category_id "
            + "<where>" + QUESTION_FULLTEXT_FILTER + QUESTION_LIKE_FILTER + "</where>"
            + " ORDER BY " + TITLE_PRIORITY_START + "q.question_plain_text" + TITLE_PRIORITY_END
            + "c.sort_order, c.id, t.sort_order, t.id, q.pinned DESC, q.sort_order, q.id LIMIT #{limit}</script>")
    List<KnowledgeSearchRow> searchQuestions(@Param("patterns") List<String> patterns,
                                             @Param("ftQuery") String ftQuery,
                                             @Param("lead") String lead, @Param("limit") int limit);

    /** 兼容旧调用方的三参数条目检索重载（仅走纯文本列 LIKE）。 */
    default List<KnowledgeSearchRow> searchQuestions(List<String> patterns, String lead, int limit) {
        return searchQuestions(patterns, null, lead, limit);
    }

    /** 带条目类型/标签/星标过滤的关键词检索：面向纯文本检索列与 ngram 全文索引。 */
    @Select("<script>SELECT q.id AS id, COALESCE(q.question_plain_text, q.question_text) AS title, " + QUESTION_BODY
            + ", CONCAT_WS(' / ', c.name, t.title) AS breadcrumb" + QUESTION_META
            + " FROM knowledge_question q"
            + " JOIN knowledge_topic t ON t.id = q.topic_id"
            + " JOIN knowledge_category c ON c.id = t.category_id " + QUESTION_MATCH
            + " ORDER BY " + TITLE_PRIORITY_START + "q.question_plain_text" + TITLE_PRIORITY_END
            + "c.sort_order, c.id, t.sort_order, t.id, q.pinned DESC, q.sort_order, q.id LIMIT #{limit}</script>")
    List<KnowledgeSearchRow> searchQuestionsFiltered(@Param("patterns") List<String> patterns,
                                                     @Param("ftQuery") String ftQuery,
                                                     @Param("lead") String lead,
                                                     @Param("entryType") String entryType,
                                                     @Param("tag") String tag,
                                                     @Param("starred") Boolean starred,
                                                     @Param("limit") int limit);

    /** 兼容旧调用方的六参数过滤检索重载（仅走纯文本列 LIKE）。 */
    default List<KnowledgeSearchRow> searchQuestionsFiltered(List<String> patterns, String lead,
                                                             String entryType, String tag,
                                                             Boolean starred, int limit) {
        return searchQuestionsFiltered(patterns, null, lead, entryType, tag, starred, limit);
    }

    /** 批量读取当前页条目的纯文本正文，不读取原始 HTML。 */
    @Select("<script>SELECT q.id AS id, q.answer_plain_text AS body FROM knowledge_question q "
            + "WHERE q.id IN <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach></script>")
    List<KnowledgeSearchRow> findQuestionBodies(@Param("ids") List<Long> ids);

    /** 批量读取题目元数据，正文由当前页摘要逻辑另行加载。 */
    @Select("<script>SELECT q.id AS id, COALESCE(q.question_plain_text, q.question_text) AS title, "
            + "'' AS body, 1 AS bodyOffset, COALESCE(CHAR_LENGTH(q.answer_plain_text), 0) AS bodyLength, "
            + "CONCAT_WS(' / ', c.name, t.title) AS breadcrumb" + QUESTION_META
            + " FROM knowledge_question q JOIN knowledge_topic t ON t.id = q.topic_id "
            + "JOIN knowledge_category c ON c.id = t.category_id "
            + "WHERE q.id IN <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach></script>")
    List<KnowledgeSearchRow> findQuestionsByIds(@Param("ids") List<Long> ids);

    /** 按主键精确查询单条知识条目，返回纯文本题干、摘要与正文预览窗口。 */
    @Select("SELECT q.id AS id, COALESCE(q.question_plain_text, q.question_text) AS title, "
            + "SUBSTRING(q.answer_plain_text, 1, 600) AS body, "
            + "1 AS bodyOffset, "
            + "COALESCE(CHAR_LENGTH(q.answer_plain_text), 0) AS bodyLength, "
            + "CONCAT_WS(' / ', c.name, t.title) AS breadcrumb" + QUESTION_META
            + " FROM knowledge_question q "
            + "JOIN knowledge_topic t ON t.id = q.topic_id "
            + "JOIN knowledge_category c ON c.id = t.category_id "
            + "WHERE q.id = #{id}")
    KnowledgeSearchRow findQuestionById(@Param("id") long id);
}
