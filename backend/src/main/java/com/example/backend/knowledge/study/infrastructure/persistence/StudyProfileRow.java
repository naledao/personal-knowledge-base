package com.example.backend.knowledge.study.infrastructure.persistence;

import java.time.LocalDateTime;

/** 学习画像数据库行映射对象。 */
public class StudyProfileRow {
    private Long id;
    private String profileCode;
    private String name;
    private Boolean isDefault;
    private String scopeSource;
    private String topicsJson;
    private String techStackRule;
    private String explainStyleRule;
    private String quizPhrasingPreference;
    private String postQuizAction;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getProfileCode() { return profileCode; }
    public void setProfileCode(String profileCode) { this.profileCode = profileCode; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Boolean getIsDefault() { return isDefault; }
    public void setIsDefault(Boolean isDefault) { this.isDefault = isDefault; }
    public String getScopeSource() { return scopeSource; }
    public void setScopeSource(String scopeSource) { this.scopeSource = scopeSource; }
    public String getTopicsJson() { return topicsJson; }
    public void setTopicsJson(String topicsJson) { this.topicsJson = topicsJson; }
    public String getTechStackRule() { return techStackRule; }
    public void setTechStackRule(String techStackRule) { this.techStackRule = techStackRule; }
    public String getExplainStyleRule() { return explainStyleRule; }
    public void setExplainStyleRule(String explainStyleRule) { this.explainStyleRule = explainStyleRule; }
    public String getQuizPhrasingPreference() { return quizPhrasingPreference; }
    public void setQuizPhrasingPreference(String value) { this.quizPhrasingPreference = value; }
    public String getPostQuizAction() { return postQuizAction; }
    public void setPostQuizAction(String value) { this.postQuizAction = value; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
