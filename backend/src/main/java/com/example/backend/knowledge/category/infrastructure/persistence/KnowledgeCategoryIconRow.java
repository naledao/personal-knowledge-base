package com.example.backend.knowledge.category.infrastructure.persistence;

import java.time.LocalDateTime;

/** 知识分类自定义图标持久化行对象。 */
public class KnowledgeCategoryIconRow {
    private Long categoryId;
    private String dataUrl;
    private LocalDateTime updatedAt;

    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long categoryId) { this.categoryId = categoryId; }
    public String getDataUrl() { return dataUrl; }
    public void setDataUrl(String dataUrl) { this.dataUrl = dataUrl; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}