package com.example.backend.knowledge.search.infrastructure.persistence;

import com.example.backend.knowledge.search.domain.model.HybridQuestion;
import com.example.backend.knowledge.search.domain.model.HybridSearchFilter;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface HybridQuestionMapper {
    String FILTER = "<if test='filter.topicId != null'> AND q.topic_id = #{filter.topicId}</if>"
            + "<if test='filter.entryType != null'> AND q.entry_type = #{filter.entryType}</if>"
            + "<if test='filter.starred != null'> AND q.starred = #{filter.starred}</if>"
            + "<if test='filter.tag != null'> AND EXISTS (SELECT 1 FROM knowledge_entry_tag et JOIN knowledge_tag t ON t.id = et.tag_id WHERE et.entry_id = q.id AND t.name = #{filter.tag})</if>";
    String MATCH = "MATCH(q.question_plain_text, q.summary_plain_text, q.answer_plain_text) AGAINST(#{query} IN NATURAL LANGUAGE MODE)";

    /** 同步专用完整投影，避免复用省略答案的 findAll。 */
    @Select("SELECT id, question_text AS title, summary, answer_text AS answer FROM knowledge_question ORDER BY id")
    @ConstructorArgs({@Arg(column="id", javaType=long.class), @Arg(column="title", javaType=String.class), @Arg(column="summary", javaType=String.class), @Arg(column="answer", javaType=String.class)})
    List<HybridQuestion> findAllContent();

    @Select("<script>SELECT id, question_text AS title, summary, answer_text AS answer FROM knowledge_question WHERE id IN <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach> ORDER BY id</script>")
    @ConstructorArgs({@Arg(column="id", javaType=long.class), @Arg(column="title", javaType=String.class), @Arg(column="summary", javaType=String.class), @Arg(column="answer", javaType=String.class)})
    List<HybridQuestion> findByIds(@Param("ids") List<Long> ids);

    @Select("<script>SELECT q.id FROM knowledge_question q WHERE 1=1 " + FILTER + " ORDER BY q.id</script>")
    List<Long> findEligibleIds(@Param("filter") HybridSearchFilter filter);

    @Select("<script>SELECT q.id FROM knowledge_question q WHERE " + MATCH + " > 0 " + FILTER + " ORDER BY " + MATCH + " DESC, q.id LIMIT #{limit}</script>")
    List<Long> searchNaturalLanguage(@Param("query") String query, @Param("filter") HybridSearchFilter filter, @Param("limit") int limit);
}
