package com.example.backend.knowledge.category.application;

import com.example.backend.knowledge.category.domain.model.KnowledgeCategoryIcon;
import com.example.backend.knowledge.category.domain.repository.KnowledgeCategoryIconRepository;
import com.example.backend.knowledge.category.domain.repository.KnowledgeCategoryRepository;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 知识分类自定义图标应用服务：负责分类存在性检查、PNG 校验与图标持久化。 */
@Service
public class KnowledgeCategoryIconApplicationService {
    private final KnowledgeCategoryRepository categoryRepository;
    private final KnowledgeCategoryIconRepository iconRepository;

    public KnowledgeCategoryIconApplicationService(KnowledgeCategoryRepository categoryRepository,
                                                   KnowledgeCategoryIconRepository iconRepository) {
        this.categoryRepository = categoryRepository;
        this.iconRepository = iconRepository;
    }

    /** 查询单个分类的自定义图标 Data URL，未配置时返回 null。 */
    @Transactional(readOnly = true)
    public String findDataUrl(long categoryId) {
        checkId(categoryId);
        return iconRepository.findByCategoryId(categoryId)
            .map(KnowledgeCategoryIcon::dataUrl)
            .orElse(null);
    }

    /** 批量查询多个分类的自定义图标 Data URL。 */
    @Transactional(readOnly = true)
    public Map<Long, String> findDataUrls(List<Long> categoryIds) {
        if (categoryIds == null || categoryIds.isEmpty()) {
            return Map.of();
        }
        return iconRepository.findDataUrlsByCategoryIds(categoryIds);
    }

    /** 保存或替换分类自定义图标，要求分类存在且图片通过严格 PNG 校验。 */
    @Transactional
    public KnowledgeCategoryIcon save(long categoryId, String rawDataUrl) {
        ensureCategoryExists(categoryId);
        String validDataUrl = KnowledgeCategoryIcon.validateDataUrl(rawDataUrl);
        iconRepository.upsert(categoryId, validDataUrl);
        return iconRepository.findByCategoryId(categoryId)
            .orElseGet(() -> new KnowledgeCategoryIcon(categoryId, validDataUrl, null));
    }

    /** 清除分类自定义图标，恢复前端默认匹配规则。 */
    @Transactional
    public void delete(long categoryId) {
        ensureCategoryExists(categoryId);
        iconRepository.deleteByCategoryId(categoryId);
    }

    private void ensureCategoryExists(long categoryId) {
        checkId(categoryId);
        if (categoryRepository.findById(categoryId).isEmpty()) {
            throw new NoSuchElementException("分类不存在: " + categoryId);
        }
    }

    private void checkId(long categoryId) {
        if (categoryId <= 0) {
            throw new IllegalArgumentException("分类ID必须大于0");
        }
    }
}