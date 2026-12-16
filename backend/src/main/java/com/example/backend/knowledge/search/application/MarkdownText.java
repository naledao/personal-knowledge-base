package com.example.backend.knowledge.search.application;

import com.example.backend.knowledge.shared.domain.service.EntryPlainTextExtractor;

/**
 * 把 Markdown 粗略转换为单行纯文本，供搜索摘要与历史兼容使用。
 * 实际清洗规则沉淀在领域服务 EntryPlainTextExtractor 中，与前端 utils/plainText.ts 保持一致。
 */
final class MarkdownText {
    private MarkdownText() { }

    static String toPlainText(String markdown) {
        return EntryPlainTextExtractor.markdownToPlainText(markdown);
    }
}
