package com.example.backend.knowledge.question.infrastructure.persistence;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.*;

/** 知识条目 MyBatis Mapper：执行增删改查 SQL，并完成数据库字段映射。 */
@Mapper
public interface KnowledgeQuestionMapper {
    /** 完整字段投影：仅在按主键加载单条详情时读取 LONGTEXT 正文 answer_text。 */
    String COLUMNS = "q.id, q.topic_id, q.question_text, q.answer_text, q.entry_type, q.summary, q.source_url, q.starred, q.pinned, q.sort_order, q.created_at, q.updated_at";
    /** 列表与邻接查询使用的轻量字段投影：省略 LONGTEXT 正文 answer_text，降低数据库 I/O、堆内存与传输开销。 */
    String SUMMARY_COLUMNS = "q.id, q.topic_id, q.question_text, NULL AS answer_text, q.entry_type, q.summary, q.source_url, q.starred, q.pinned, q.sort_order, q.created_at, q.updated_at";

    @Select("SELECT " + COLUMNS + " FROM knowledge_question q WHERE q.id = #{id}")
    @Results(id = "questionResult", value = {
        @Result(id = true, column = "id", property = "id"),
        @Result(column = "topic_id", property = "topicId"),
        @Result(column = "question_text", property = "questionText"),
        @Result(column = "answer_text", property = "answerText"),
        @Result(column = "entry_type", property = "entryType"),
        @Result(column = "summary", property = "summary"),
        @Result(column = "source_url", property = "sourceUrl"),
        @Result(column = "starred", property = "starred"),
        @Result(column = "pinned", property = "pinned"),
        @Result(column = "sort_order", property = "sortOrder"),
        @Result(column = "created_at", property = "createdAt"),
        @Result(column = "updated_at", property = "updatedAt")
    })
    KnowledgeQuestionRow findById(@Param("id") long id);

    /** 查询全部条目的轻量列表投影（不含正文 answer_text）。 */
    @Select("SELECT " + SUMMARY_COLUMNS + " FROM knowledge_question q ORDER BY q.topic_id, q.pinned DESC, q.sort_order, q.id")
    @ResultMap("questionResult")
    List<KnowledgeQuestionRow> findAll();

    /** 按专题查询条目的轻量列表投影（不含正文 answer_text）。 */
    @Select("SELECT " + SUMMARY_COLUMNS + " FROM knowledge_question q WHERE q.topic_id = #{topicId} ORDER BY q.pinned DESC, q.sort_order, q.id")
    @ResultMap("questionResult")
    List<KnowledgeQuestionRow> findByTopicId(@Param("topicId") long topicId);

    /** 按条件筛选条目的轻量列表投影（不含正文 answer_text）。 */
    @Select("<script>SELECT " + SUMMARY_COLUMNS + " FROM knowledge_question q "
            + "<where>"
            + "<if test='topicId != null'>AND q.topic_id = #{topicId}</if>"
            + "<if test='entryType != null'>AND q.entry_type = #{entryType}</if>"
            + "<if test='starred != null'>AND q.starred = #{starred}</if>"
            + "<if test='tag != null'>AND EXISTS (SELECT 1 FROM knowledge_entry_tag et JOIN knowledge_tag t ON t.id = et.tag_id WHERE et.entry_id = q.id AND t.name = #{tag})</if>"
            + "</where> "
            + "<choose>"
            + "<when test='sort != null and sort == &quot;recent&quot;'>ORDER BY q.updated_at DESC, q.id DESC</when>"
            + "<when test='topicId == null and starred != null and starred'>ORDER BY q.updated_at DESC, q.id DESC</when>"
            + "<when test='topicId != null'>ORDER BY q.pinned DESC, q.sort_order ASC, q.id ASC</when>"
            + "<otherwise>ORDER BY q.pinned DESC, q.updated_at DESC, q.id DESC</otherwise>"
            + "</choose></script>")
    @ResultMap("questionResult")
    List<KnowledgeQuestionRow> findFiltered(@Param("topicId") Long topicId,
                                            @Param("entryType") String entryType,
                                            @Param("tag") String tag,
                                            @Param("starred") Boolean starred, @Param("sort") String sort);

    /** 按置顶优先（pinned DESC, sort_order ASC, id ASC）查询同一专题的上一篇。 */
    @Select("SELECT id, topic_id, question_text, NULL AS answer_text, entry_type, summary, source_url, starred, pinned, sort_order, created_at, updated_at "
            + "FROM knowledge_question WHERE topic_id = #{topicId} "
            + "AND (pinned > #{pinned} OR (pinned = #{pinned} AND (sort_order < #{sortOrder} OR (sort_order = #{sortOrder} AND id < #{id})))) "
            + "ORDER BY pinned ASC, sort_order DESC, id DESC LIMIT 1")
    @ResultMap("questionResult")
    KnowledgeQuestionRow findPrevious(@Param("topicId") long topicId, @Param("pinned") boolean pinned,
                                      @Param("sortOrder") int sortOrder, @Param("id") long id);

    /** 按置顶优先（pinned DESC, sort_order ASC, id ASC）查询同一专题的下一篇。 */
    @Select("SELECT id, topic_id, question_text, NULL AS answer_text, entry_type, summary, source_url, starred, pinned, sort_order, created_at, updated_at "
            + "FROM knowledge_question WHERE topic_id = #{topicId} "
            + "AND (pinned < #{pinned} OR (pinned = #{pinned} AND (sort_order > #{sortOrder} OR (sort_order = #{sortOrder} AND id > #{id})))) "
            + "ORDER BY pinned DESC, sort_order ASC, id ASC LIMIT 1")
    @ResultMap("questionResult")
    KnowledgeQuestionRow findNext(@Param("topicId") long topicId, @Param("pinned") boolean pinned,
                                  @Param("sortOrder") int sortOrder, @Param("id") long id);

    @Select("<script>SELECT id FROM knowledge_question "
            + "<if test='excludeId != null'>WHERE id &lt;&gt; #{excludeId}</if> "
            + "ORDER BY RAND() LIMIT 1</script>")
    Long findRandomId(@Param("excludeId") Long excludeId);

    /** 查询随手回顾全部候选条目及当前权重（未记录的条目通过 COALESCE 默认返回初始权重 1）。 */
    @Select("<script>SELECT q.id AS questionId, COALESCE(w.weight, 1) AS weight, COALESCE(w.draw_count, 0) AS drawCount "
            + "FROM knowledge_question q "
            + "LEFT JOIN knowledge_question_random_weight w ON w.question_id = q.id "
            + "<if test='excludeId != null'>WHERE q.id &lt;&gt; #{excludeId}</if> "
            + "ORDER BY q.id ASC</script>")
    List<QuestionRandomWeightRow> findRandomWeightCandidates(@Param("excludeId") Long excludeId);

    /** 原子递增指定知识条目的随手回顾权重与累计次数。 */
    @Insert("INSERT INTO knowledge_question_random_weight (question_id, weight, draw_count, last_drawn_at) "
            + "VALUES (#{questionId}, 2, 1, #{drawnAt}) "
            + "ON DUPLICATE KEY UPDATE weight = weight + 1, draw_count = draw_count + 1, last_drawn_at = VALUES(last_drawn_at)")
    int incrementRandomWeight(@Param("questionId") long questionId, @Param("drawnAt") LocalDateTime drawnAt);

    /** 清空随手回顾权重表，使所有知识条目恢复统一初始权重 1。 */
    @Delete("DELETE FROM knowledge_question_random_weight")
    int resetAllRandomWeights();

    /** 按主键游标分批查询尚未回填纯文本检索列的历史记录。 */
    @Select("SELECT " + COLUMNS + " FROM knowledge_question q "
            + "WHERE q.question_plain_text IS NULL AND q.id > #{afterId} "
            + "ORDER BY q.id ASC LIMIT #{limit}")
    @ResultMap("questionResult")
    List<KnowledgeQuestionRow> findUnindexedPlainTextBatch(@Param("afterId") long afterId, @Param("limit") int limit);

    /** 写入知识条目，同时持久化题干、摘要与正文的纯文本检索列。 */
    @Insert("INSERT INTO knowledge_question (topic_id, question_text, question_plain_text, answer_text, answer_plain_text, entry_type, summary, summary_plain_text, source_url, starred, pinned, sort_order) "
            + "VALUES (#{topicId}, #{questionText}, #{questionPlainText}, #{answerText}, #{answerPlainText}, #{entryType}, #{summary}, #{summaryPlainText}, #{sourceUrl}, #{starred}, #{pinned}, #{sortOrder})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insert(KnowledgeQuestionRow row);

    /** 更新知识条目，同步刷新题干、摘要与正文的纯文本检索列。 */
    @Update("UPDATE knowledge_question SET topic_id = #{topicId}, question_text = #{questionText}, question_plain_text = #{questionPlainText}, "
            + "answer_text = #{answerText}, answer_plain_text = #{answerPlainText}, entry_type = #{entryType}, summary = #{summary}, summary_plain_text = #{summaryPlainText}, "
            + "source_url = #{sourceUrl}, starred = #{starred}, pinned = #{pinned}, sort_order = #{sortOrder} "
            + "WHERE id = #{id}")
    int update(KnowledgeQuestionRow row);

    /** 幂等回填单条历史记录的纯文本检索列，保持原 updated_at 不变且不覆盖并发写入的新值。 */
    @Update("UPDATE knowledge_question "
            + "SET question_plain_text = #{questionPlainText}, summary_plain_text = #{summaryPlainText}, "
            + "answer_plain_text = #{answerPlainText}, updated_at = updated_at "
            + "WHERE id = #{id} AND question_plain_text IS NULL")
    int updatePlainTextIfAbsent(@Param("id") long id,
                                @Param("questionPlainText") String questionPlainText,
                                @Param("summaryPlainText") String summaryPlainText,
                                @Param("answerPlainText") String answerPlainText);

    @Update("UPDATE knowledge_question SET starred = #{starred} WHERE id = #{id}")
    int updateStarred(@Param("id") long id, @Param("starred") boolean starred);

    @Update("UPDATE knowledge_question SET pinned = #{pinned} WHERE id = #{id}")
    int updatePinned(@Param("id") long id, @Param("pinned") boolean pinned);

    @Delete("DELETE FROM knowledge_question WHERE id = #{id}")
    int deleteById(@Param("id") long id);
}
