package com.example.backend.knowledge.study.infrastructure.persistence;

import java.time.LocalDateTime;

/** 学习画像出题范围权重表持久化行对象。 */
public class QuizScopeWeightRow {
    private Long id;
    private String profileCode;
    private String scopeSource;
    private String topicName;
    private Integer weight;
    private Integer drawCount;
    private LocalDateTime lastDrawnAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getProfileCode() { return profileCode; }
    public void setProfileCode(String profileCode) { this.profileCode = profileCode; }
    public String getScopeSource() { return scopeSource; }
    public void setScopeSource(String scopeSource) { this.scopeSource = scopeSource; }
    public String getTopicName() { return topicName; }
    public void setTopicName(String topicName) { this.topicName = topicName; }
    public Integer getWeight() { return weight; }
    public void setWeight(Integer weight) { this.weight = weight; }
    public Integer getDrawCount() { return drawCount; }
    public void setDrawCount(Integer drawCount) { this.drawCount = drawCount; }
    public LocalDateTime getLastDrawnAt() { return lastDrawnAt; }
    public void setLastDrawnAt(LocalDateTime lastDrawnAt) { this.lastDrawnAt = lastDrawnAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}