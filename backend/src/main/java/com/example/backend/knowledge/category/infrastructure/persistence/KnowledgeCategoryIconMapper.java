package com.example.backend.knowledge.category.infrastructure.persistence;

import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Result;
import org.apache.ibatis.annotations.ResultMap;
import org.apache.ibatis.annotations.Results;
import org.apache.ibatis.annotations.Select;

/** 知识分类自定义图标 MyBatis Mapper。 */
@Mapper
public interface KnowledgeCategoryIconMapper {
    @Select("SELECT category_id, data_url, updated_at FROM knowledge_category_icon WHERE category_id = #{categoryId}")
    @Results(id = "categoryIconResult", value = {
        @Result(id = true, column = "category_id", property = "categoryId"),
        @Result(column = "data_url", property = "dataUrl"),
        @Result(column = "updated_at", property = "updatedAt")
    })
    KnowledgeCategoryIconRow findByCategoryId(@Param("categoryId") long categoryId);

    @Select({"<script>",
        "SELECT category_id, data_url, updated_at FROM knowledge_category_icon WHERE category_id IN",
        "<foreach item='id' collection='ids' open='(' separator=',' close=')'>#{id}</foreach>",
        "</script>"})
    @ResultMap("categoryIconResult")
    List<KnowledgeCategoryIconRow> findByCategoryIds(@Param("ids") List<Long> ids);

    @Insert("INSERT INTO knowledge_category_icon (category_id, data_url) VALUES (#{categoryId}, #{dataUrl}) " +
            "ON DUPLICATE KEY UPDATE data_url = VALUES(data_url), updated_at = CURRENT_TIMESTAMP")
    int upsert(@Param("categoryId") long categoryId, @Param("dataUrl") String dataUrl);

    @Delete("DELETE FROM knowledge_category_icon WHERE category_id = #{categoryId}")
    int deleteByCategoryId(@Param("categoryId") long categoryId);
}