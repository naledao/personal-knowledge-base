package com.example.backend.knowledge.question.infrastructure.persistence;

import com.example.backend.knowledge.question.domain.model.QuestionRandomWeight;
import com.example.backend.knowledge.shared.domain.service.InverseWeightRandomSelector;

/** 知识条目随手回顾权重查询行对象。 */
public class QuestionRandomWeightRow {
    private Long questionId;
    private Integer weight;
    private Integer drawCount;

    public Long getQuestionId() { return questionId; }
    public void setQuestionId(Long questionId) { this.questionId = questionId; }
    public Integer getWeight() { return weight; }
    public void setWeight(Integer weight) { this.weight = weight; }
    public Integer getDrawCount() { return drawCount; }
    public void setDrawCount(Integer drawCount) { this.drawCount = drawCount; }

    /** 转换为领域值对象，缺省值自动回落到初始权重 1。 */
    public QuestionRandomWeight toDomain() {
        int effectiveWeight = weight == null ? InverseWeightRandomSelector.INITIAL_WEIGHT
                : Math.max(InverseWeightRandomSelector.INITIAL_WEIGHT, weight);
        int effectiveDraws = drawCount == null ? 0 : Math.max(0, drawCount);
        return new QuestionRandomWeight(questionId, effectiveWeight, effectiveDraws);
    }
}