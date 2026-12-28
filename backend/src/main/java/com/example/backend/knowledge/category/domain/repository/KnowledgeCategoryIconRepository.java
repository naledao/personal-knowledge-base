package com.example.backend.knowledge.category.domain.repository;

import com.example.backend.knowledge.category.domain.model.KnowledgeCategoryIcon;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 知识分类自定义图标仓储接口。 */
public interface KnowledgeCategoryIconRepository {
    Optional<KnowledgeCategoryIcon> findByCategoryId(long categoryId);

    /** 批量查询分类对应的图标 Data URL，缺失自定义图标的分类不包含在返回 Map 中。 */
    Map<Long, String> findDataUrlsByCategoryIds(List<Long> categoryIds);

    void upsert(long categoryId, String dataUrl);

    int deleteByCategoryId(long categoryId);
}