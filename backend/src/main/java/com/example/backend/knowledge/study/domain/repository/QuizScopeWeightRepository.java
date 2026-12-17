package com.example.backend.knowledge.study.domain.repository;

import com.example.backend.knowledge.study.domain.model.QuizScopeSource;
import com.example.backend.knowledge.study.domain.model.QuizScopeWeight;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 学习画像出题范围权重仓储接口：负责权重初始化、查询、原子递增、重置与生命周期清理。
 */
public interface QuizScopeWeightRepository {
    /** 查询指定画像与出题范围来源下的全部已持久化权重记录。 */
    List<QuizScopeWeight> findByProfileAndSource(String profileCode, QuizScopeSource scopeSource);

    /** 为缺失的出题范围条目批量初始化默认权重（weight = 1, drawCount = 0），已存在的条目保持原值。 */
    void initializeMissing(String profileCode, QuizScopeSource scopeSource, Collection<String> topicNames);

    /** 将指定范围条目的权重与累计抽中次数原子递增 1，并刷新最近抽中时间。 */
    void incrementWeight(String profileCode, QuizScopeSource scopeSource, String topicName, LocalDateTime drawnAt);

    /** 将指定画像与范围来源下的全部权重重置为初始值 1、抽中次数清零。 */
    void resetWeights(String profileCode, QuizScopeSource scopeSource);

    /** 清理指定画像与范围来源下已不在有效列表中的孤立权重记录。 */
    void deleteRemovedTopics(String profileCode, QuizScopeSource scopeSource, Collection<String> activeTopics);

    /** 删除指定学习画像的全部权重记录（删除画像时级联调用）。 */
    void deleteByProfileCode(String profileCode);
}