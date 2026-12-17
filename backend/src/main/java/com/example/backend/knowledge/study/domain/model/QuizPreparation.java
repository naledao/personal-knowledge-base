package com.example.backend.knowledge.study.domain.model;

import java.util.List;

/**
 * 单次出题准备结果值对象：记录生效画像、锁定方向、范围规模、权重变更快照及去重参考标题。
 */
public record QuizPreparation(
        String profileCode,
        String profileName,
        QuizScopeSource scopeSource,
        String selectedTopic,
        boolean userSpecified,
        int candidateCount,
        List<String> existingTitles,
        Integer previousWeight,
        Integer currentWeight) {

    /** 兼容既有 7 参数构造器。 */
    public QuizPreparation(
            String profileCode,
            String profileName,
            QuizScopeSource scopeSource,
            String selectedTopic,
            boolean userSpecified,
            int candidateCount,
            List<String> existingTitles) {
        this(profileCode, profileName, scopeSource, selectedTopic, userSpecified, candidateCount, existingTitles, null, null);
    }

    /** 规范化可选去重标题列表。 */
    public QuizPreparation {
        existingTitles = existingTitles == null ? List.of() : List.copyOf(existingTitles);
    }

    /** 是否记录了本次抽题引起的权重递增变更。 */
    public boolean hasWeightUpdate() {
        return previousWeight != null && currentWeight != null;
    }
}