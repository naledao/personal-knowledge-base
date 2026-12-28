package com.example.backend.knowledge.category.infrastructure.persistence;

import com.example.backend.knowledge.category.domain.model.KnowledgeCategoryIcon;
import com.example.backend.knowledge.category.domain.repository.KnowledgeCategoryIconRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/** 基于 MyBatis 的知识分类自定义图标仓储实现。 */
@Repository
public class MyBatisKnowledgeCategoryIconRepository implements KnowledgeCategoryIconRepository {
    private final KnowledgeCategoryIconMapper mapper;

    public MyBatisKnowledgeCategoryIconRepository(KnowledgeCategoryIconMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Optional<KnowledgeCategoryIcon> findByCategoryId(long categoryId) {
        KnowledgeCategoryIconRow row = mapper.findByCategoryId(categoryId);
        return Optional.ofNullable(row).map(this::toDomain);
    }

    @Override
    public Map<Long, String> findDataUrlsByCategoryIds(List<Long> categoryIds) {
        if (categoryIds == null || categoryIds.isEmpty()) {
            return Map.of();
        }
        List<KnowledgeCategoryIconRow> rows = mapper.findByCategoryIds(categoryIds);
        Map<Long, String> result = new HashMap<>();
        for (KnowledgeCategoryIconRow row : rows) {
            if (row.getCategoryId() != null && row.getDataUrl() != null) {
                result.put(row.getCategoryId(), row.getDataUrl());
            }
        }
        return result;
    }

    @Override
    public void upsert(long categoryId, String dataUrl) {
        mapper.upsert(categoryId, dataUrl);
    }

    @Override
    public int deleteByCategoryId(long categoryId) {
        return mapper.deleteByCategoryId(categoryId);
    }

    private KnowledgeCategoryIcon toDomain(KnowledgeCategoryIconRow row) {
        return new KnowledgeCategoryIcon(row.getCategoryId(), row.getDataUrl(), row.getUpdatedAt());
    }
}