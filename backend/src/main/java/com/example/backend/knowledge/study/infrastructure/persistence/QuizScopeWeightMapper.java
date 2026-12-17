package com.example.backend.knowledge.study.infrastructure.persistence;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 学习画像出题范围权重表 MyBatis Mapper。 */
@Mapper
public interface QuizScopeWeightMapper {
    /** 查询指定画像与范围来源下的全部权重记录。 */
    @Select("SELECT id, profile_code AS profileCode, scope_source AS scopeSource, topic_name AS topicName, "
            + "weight, draw_count AS drawCount, last_drawn_at AS lastDrawnAt, "
            + "created_at AS createdAt, updated_at AS updatedAt "
            + "FROM knowledge_study_scope_weight "
            + "WHERE LOWER(profile_code) = LOWER(#{profileCode}) AND scope_source = #{scopeSource} "
            + "ORDER BY weight ASC, id ASC")
    List<QuizScopeWeightRow> findByProfileAndSource(
            @Param("profileCode") String profileCode,
            @Param("scopeSource") String scopeSource);

    /** 批量惰性初始化缺失的范围条目为初始权重 1，已存在的记录忽略不覆盖。 */
    @Insert("<script>INSERT IGNORE INTO knowledge_study_scope_weight "
            + "(profile_code, scope_source, topic_name, weight, draw_count) VALUES "
            + "<foreach collection='topicNames' item='topicName' separator=','>"
            + "(#{profileCode}, #{scopeSource}, #{topicName}, 1, 0)"
            + "</foreach></script>")
    int insertMissingBatch(
            @Param("profileCode") String profileCode,
            @Param("scopeSource") String scopeSource,
            @Param("topicNames") Collection<String> topicNames);

    /** 将命中条目的权重与累计抽中次数原子加 1；若不存在则以初始值 1 递增至 2 插入。 */
    @Insert("INSERT INTO knowledge_study_scope_weight "
            + "(profile_code, scope_source, topic_name, weight, draw_count, last_drawn_at) "
            + "VALUES (#{profileCode}, #{scopeSource}, #{topicName}, 2, 1, #{drawnAt}) "
            + "ON DUPLICATE KEY UPDATE "
            + "weight = weight + 1, draw_count = draw_count + 1, last_drawn_at = VALUES(last_drawn_at)")
    int incrementWeight(
            @Param("profileCode") String profileCode,
            @Param("scopeSource") String scopeSource,
            @Param("topicName") String topicName,
            @Param("drawnAt") LocalDateTime drawnAt);

    /** 将指定画像与范围来源下的全部条目权重重置为 1、抽中次数归零。 */
    @Update("UPDATE knowledge_study_scope_weight "
            + "SET weight = 1, draw_count = 0, last_drawn_at = NULL "
            + "WHERE LOWER(profile_code) = LOWER(#{profileCode}) AND scope_source = #{scopeSource}")
    int resetWeights(
            @Param("profileCode") String profileCode,
            @Param("scopeSource") String scopeSource);

    /** 删除指定画像与范围来源下所有权重记录（当有效范围为空时调用）。 */
    @Delete("DELETE FROM knowledge_study_scope_weight "
            + "WHERE LOWER(profile_code) = LOWER(#{profileCode}) AND scope_source = #{scopeSource}")
    int deleteByProfileAndSource(
            @Param("profileCode") String profileCode,
            @Param("scopeSource") String scopeSource);

    /** 清理已不在当前有效范围中的孤立权重记录。 */
    @Delete("<script>DELETE FROM knowledge_study_scope_weight "
            + "WHERE LOWER(profile_code) = LOWER(#{profileCode}) AND scope_source = #{scopeSource} "
            + "AND topic_name NOT IN "
            + "<foreach collection='activeTopics' item='topic' open='(' separator=',' close=')'>#{topic}</foreach></script>")
    int deleteRemovedTopics(
            @Param("profileCode") String profileCode,
            @Param("scopeSource") String scopeSource,
            @Param("activeTopics") Collection<String> activeTopics);

    /** 删除指定学习画像下的全部权重记录。 */
    @Delete("DELETE FROM knowledge_study_scope_weight WHERE LOWER(profile_code) = LOWER(#{profileCode})")
    int deleteByProfileCode(@Param("profileCode") String profileCode);
}