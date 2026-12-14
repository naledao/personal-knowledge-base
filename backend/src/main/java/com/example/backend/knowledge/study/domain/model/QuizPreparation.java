package com.example.backend.knowledge.study.domain.model;

import java.util.List;

/**
 * 单次出题准备结果值对象：记录生效画像、锁定方向、范围规模及去重参考标题。
 */
public record QuizPreparation(
        String profileCode,
        String profileName,
        QuizScopeSource scopeSource,
        String selectedTopic,
        boolean userSpecified,
        int candidateCount,
        List<String> existingTitles) {

    /** 规范化可选去重标题列表。 */
    public QuizPreparation {
        existingTitles = existingTitles == null ? List.of() : List.copyOf(existingTitles);
    }
}
