package com.example.backend.knowledge.study.infrastructure.persistence;

import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 学习画像 MyBatis Mapper。 */
@Mapper
public interface StudyProfileMapper {
    @Select("SELECT id FROM knowledge_study_profile ORDER BY id FOR UPDATE")
    java.util.List<Long> lockForSetup();

    @Select("SELECT id, profile_code AS profileCode, name, is_default AS isDefault, " +
            "scope_source AS scopeSource, topics_json AS topicsJson, tech_stack_rule AS techStackRule, " +
            "explain_style_rule AS explainStyleRule, created_at AS createdAt, updated_at AS updatedAt " +
            "FROM knowledge_study_profile ORDER BY is_default DESC, id ASC")
    List<StudyProfileRow> findAll();

    @Select("SELECT id, profile_code AS profileCode, name, is_default AS isDefault, " +
            "scope_source AS scopeSource, topics_json AS topicsJson, tech_stack_rule AS techStackRule, " +
            "explain_style_rule AS explainStyleRule, created_at AS createdAt, updated_at AS updatedAt " +
            "FROM knowledge_study_profile WHERE LOWER(profile_code) = LOWER(#{profileCode}) LIMIT 1")
    StudyProfileRow findByCode(@Param("profileCode") String profileCode);

    @Insert("INSERT INTO knowledge_study_profile " +
            "(profile_code, name, is_default, scope_source, topics_json, tech_stack_rule, explain_style_rule) " +
            "VALUES (#{profileCode}, #{name}, #{isDefault}, #{scopeSource}, #{topicsJson}, #{techStackRule}, #{explainStyleRule}) " +
            "ON DUPLICATE KEY UPDATE " +
            "name = VALUES(name), is_default = VALUES(is_default), scope_source = VALUES(scope_source), " +
            "topics_json = VALUES(topics_json), tech_stack_rule = VALUES(tech_stack_rule), " +
            "explain_style_rule = VALUES(explain_style_rule)")
    int upsert(StudyProfileRow row);

    @Update("UPDATE knowledge_study_profile SET is_default = 0 WHERE is_default = 1")
    int clearDefault();

    @Update("UPDATE knowledge_study_profile SET is_default = 1 WHERE LOWER(profile_code) = LOWER(#{profileCode})")
    int markDefault(@Param("profileCode") String profileCode);

    @Delete("DELETE FROM knowledge_study_profile WHERE LOWER(profile_code) = LOWER(#{profileCode})")
    int deleteByCode(@Param("profileCode") String profileCode);
}
