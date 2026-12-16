package com.example.backend.knowledge.shared.domain.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 验证纯文本提取领域服务对 HTML 文档、片段、实体解码及历史 Markdown 的兼容性。 */
class EntryPlainTextExtractorTests {
    @Test
    void stripsStyleScriptHeadSvgAndHiddenFromHtmlDocument() {
        String html = """
                <!DOCTYPE html>
                <html lang="zh-CN">
                <head>
                  <meta charset="UTF-8">
                  <title>页面标题不应泄露</title>
                  <style>body { display: flex; color: #333; font-size: 14px; border: 1px solid #ccc; }</style>
                </head>
                <body>
                  <h1>Redis 持久化机制</h1>
                  <p>RDB 与 AOF 的核心权衡。</p>
                  <table><tr><td>RDB</td><td>快照恢复快</td></tr></table>
                  <svg><text>SVG内部噪声</text></svg>
                  <div hidden>隐藏节点内容</div>
                  <noscript>无脚本提示</noscript>
                  <script>const fn = function() { return 'scriptNoise'; };</script>
                </body>
                </html>
                """;

        assertThat(EntryPlainTextExtractor.isHtml(html)).isTrue();
        String plain = EntryPlainTextExtractor.extract(html);
        assertThat(plain).isEqualTo("Redis 持久化机制 RDB 与 AOF 的核心权衡。 RDB 快照恢复快");
        assertThat(plain).doesNotContain("doctype", "style", "flex", "color", "font", "border", "function", "const", "scriptNoise", "SVG内部噪声", "隐藏节点内容", "无脚本提示", "页面标题不应泄露");
    }

    @Test
    void decodesHtmlEntitiesAndSupportsExplicitHtmlComment() {
        String html = "<!-- answer-format: html --><div>泛型 &lt;T&gt; &amp; &quot;约束&quot;&nbsp;&#39;示例&#39;</div>";
        assertThat(EntryPlainTextExtractor.isHtml(html)).isTrue();
        assertThat(EntryPlainTextExtractor.extract(html)).isEqualTo("泛型 <T> & \"约束\" '示例'");
    }

    @Test
    void treatsMarkdownCodeFenceAsMarkdownNotHtml() {
        String markdown = "```html\n<div>示例代码</div>\n```";
        assertThat(EntryPlainTextExtractor.isHtml(markdown)).isFalse();
        assertThat(EntryPlainTextExtractor.extract(markdown)).isEqualTo("<div>示例代码</div>");
    }

    @Test
    void keepsLegacyMarkdownAndPlainTextCompatible() {
        assertThat(EntryPlainTextExtractor.extract("## **MVCC** 与 `Undo Log`")).isEqualTo("MVCC 与 Undo Log");
        assertThat(EntryPlainTextExtractor.extractNullable("   ")).isNull();
        assertThat(EntryPlainTextExtractor.extractNullable("<style>.box{display:grid;}</style>")).isNull();
    }
}
