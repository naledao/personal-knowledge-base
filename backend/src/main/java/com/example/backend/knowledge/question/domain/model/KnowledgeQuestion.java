package com.example.backend.knowledge.question.domain.model;

import com.example.backend.knowledge.shared.domain.service.EntryPlainTextExtractor;
import java.time.LocalDateTime;
import java.util.List;

/** 知识条目领域模型：一个专题下包含多个条目，支持笔记、自测问答、实践指南与速查清单。 */
public record KnowledgeQuestion(
        Long id,
        Long topicId,
        String questionText,
        String answerText,
        String entryType,
        String summary,
        String sourceUrl,
        boolean starred,
        boolean pinned,
        List<String> tags,
        int sortOrder,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
    /** 校验条目核心字段并规范化扩展元数据。 */
    public KnowledgeQuestion {
        if (id != null && id <= 0) throw new IllegalArgumentException("条目ID必须大于0");
        if (topicId == null || topicId <= 0) throw new IllegalArgumentException("专题ID必须大于0");
        if (questionText == null || questionText.isBlank()) throw new IllegalArgumentException("条目内容不能为空");
        questionText = questionText.trim();
        if (sortOrder < 0) throw new IllegalArgumentException("排序值不能为负数");
        if (answerText != null && answerText.isBlank()) answerText = null;
        entryType = EntryType.normalize(entryType);
        if (summary != null) {
            summary = summary.trim();
            if (summary.isEmpty()) summary = null;
        }
        if (sourceUrl != null) {
            sourceUrl = sourceUrl.trim();
            if (sourceUrl.isEmpty()) sourceUrl = null;
            else if (sourceUrl.length() > 512) throw new IllegalArgumentException("来源链接长度不能超过512个字符");
        }
        tags = tags == null ? List.of() : List.copyOf(tags);
    }

    /** 兼容既有测试与旧调用方的七参数构造器。 */
    public KnowledgeQuestion(Long id, Long topicId, String questionText, String answerText,
                             int sortOrder, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this(id, topicId, questionText, answerText, EntryType.NOTE.value(), null, null, false, false, List.of(), sortOrder, createdAt, updatedAt);
    }

    /** 返回附加标签列表后的新实例。 */
    public KnowledgeQuestion withTags(List<String> newTags) {
        return new KnowledgeQuestion(id, topicId, questionText, answerText, entryType, summary, sourceUrl,
                starred, pinned, newTags == null ? List.of() : List.copyOf(newTags), sortOrder, createdAt, updatedAt);
    }

    /** 提取题干纯文本（保证非 null，空内容返回空字符串，用作检索列与回填完成标记）。 */
    public String extractQuestionPlainText() {
        return EntryPlainTextExtractor.extract(questionText);
    }

    /** 提取摘要纯文本；无摘要或提取后为空时返回 null。 */
    public String extractSummaryPlainText() {
        return EntryPlainTextExtractor.extractNullable(summary);
    }

    /** 提取正文纯文本；无正文或提取后为空时返回 null。 */
    public String extractAnswerPlainText() {
        return EntryPlainTextExtractor.extractNullable(answerText);
    }
}
