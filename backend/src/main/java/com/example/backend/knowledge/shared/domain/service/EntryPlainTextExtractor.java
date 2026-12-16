package com.example.backend.knowledge.shared.domain.service;

import java.util.List;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * 知识条目纯文本提取领域服务：
 * 1. 当内容为 HTML 文档或片段时（判定规则与前端 answerFormat.ts 的 isHtmlAnswer 保持一致），
 *    使用 jsoup 移除 script/style/head/svg 等非正文节点，按块级元素补空格并解码实体，提取可读纯文本；
 * 2. 当内容为历史 Markdown 或纯文本时，沿用 Markdown 清洗规则，保持向后兼容。
 */
public final class EntryPlainTextExtractor {
    private record Rule(Pattern pattern, String replacement) { }

    /** 显式 HTML 格式声明注释，与前端 isHtmlAnswer 规则对齐。 */
    private static final Pattern EXPLICIT_HTML_COMMENT = Pattern.compile(
            "(?i)^<!--\\s*answer-format\\s*:\\s*html\\s*-->");
    /** 前导 HTML 注释，用于剥离注释后再判定起始标签。 */
    private static final Pattern LEADING_HTML_COMMENTS = Pattern.compile(
            "(?s)^(?:\\s*<!--.*?-->\\s*)+");
    /** HTML 根标签或常见块级/媒体标签起始模式，与前端 answerFormat.ts 保持一致。 */
    private static final Pattern HTML_LEADING_TAG = Pattern.compile(
            "(?i)^<(?:!doctype\\s+html\\b|html\\b|head\\b|body\\b|main\\b|article\\b|section\\b|div\\b|p\\b|h[1-6]\\b|ul\\b|ol\\b|table\\b|pre\\b|style\\b|script\\b|figure\\b|svg\\b|canvas\\b|form\\b|button\\b|blockquote\\b|details\\b|summary\\b|img\\b|video\\b)");

    /** 需剥离的非正文节点选择器。 */
    private static final String NON_CONTENT_SELECTOR =
            "script, style, head, title, meta, link, base, noscript, template, iframe, object, embed, svg, [hidden]";
    /** 块级与表格分隔元素选择器，提取文本前在其后补空格以防词句粘连。 */
    private static final String BLOCK_SEPARATOR_SELECTOR =
            "p, div, section, article, main, header, footer, nav, aside, h1, h2, h3, h4, h5, h6, li, dt, dd, br, hr, tr, td, th, pre, blockquote, figure, figcaption, details, summary, table, caption";
    /** 折叠所有空白字符（含不间断空格 NBSP）为单个空格。 */
    private static final Pattern WHITESPACE = Pattern.compile("[\\s\\u00A0]+");

    /** 历史 Markdown 转单行纯文本规则，与前端 utils/plainText.ts 保持一致。 */
    private static final List<Rule> MARKDOWN_RULES = List.of(
            rule("(?m)^\\s*(```|~~~).*$", " "),
            rule("!\\[([^\\]]*)\\]\\([^)]*\\)", "$1"),
            rule("\\[([^\\]]+)\\]\\([^)]*\\)", "$1"),
            rule("(?m)^\\s{0,3}#{1,6}\\s+", ""),
            rule("(?m)^\\s{0,3}>\\s?", ""),
            rule("(?m)^\\s*(?:[-*+]|\\d+[.)])\\s+(?:\\[[ xX]\\]\\s+)?", ""),
            rule("(?m)^\\s*\\|?(?:\\s*:?-{3,}:?\\s*\\|)+\\s*:?-{3,}:?\\s*\\|?\\s*$", " "),
            rule("\\|", " "),
            rule("(?m)^\\s*(?:[-*_]\\s*){3,}$", " "),
            rule("(\\*\\*|__)(.+?)\\1", "$2"),
            rule("(^|[^\\w*])[*_]([^*_\\s][^*_]*?)[*_](?=[^\\w*]|$)", "$1$2"),
            rule("~~(.+?)~~", "$1"),
            rule("`+([^`]+?)`+", "$1"),
            rule("\\s+", " "));

    private EntryPlainTextExtractor() { }

    private static Rule rule(String regex, String replacement) {
        return new Rule(Pattern.compile(regex), replacement);
    }

    /** 判定文本是否为 HTML 文档或 HTML 片段（Markdown 代码围栏不视为 HTML）。 */
    public static boolean isHtml(String source) {
        if (source == null) return false;
        String text = source.strip();
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1).strip();
        }
        if (text.isEmpty() || text.startsWith("```") || text.startsWith("~~~")) {
            return false;
        }
        if (EXPLICIT_HTML_COMMENT.matcher(text).find()) {
            return true;
        }
        String withoutComments = LEADING_HTML_COMMENTS.matcher(text).replaceFirst("");
        return HTML_LEADING_TAG.matcher(withoutComments).find();
    }

    /** 提取可读纯文本；输入为空或空白时返回空字符串。 */
    public static String extract(String source) {
        if (source == null || source.isBlank()) return "";
        if (isHtml(source)) {
            return extractHtmlPlainText(source);
        }
        return markdownToPlainText(source);
    }

    /** 提取可空纯文本；输入为空或提取结果为空时返回 null。 */
    public static String extractNullable(String source) {
        if (source == null || source.isBlank()) return null;
        String extracted = extract(source);
        return extracted.isEmpty() ? null : extracted;
    }

    /** 仅按 Markdown 规则清洗为单行纯文本，供历史 Markdown 兼容与单元测试复用。 */
    public static String markdownToPlainText(String markdown) {
        if (markdown == null || markdown.isEmpty()) return "";
        String text = markdown;
        for (Rule rule : MARKDOWN_RULES) {
            text = rule.pattern().matcher(text).replaceAll(rule.replacement());
        }
        return text.strip();
    }

    private static String extractHtmlPlainText(String html) {
        Document doc = Jsoup.parse(html);
        doc.select(NON_CONTENT_SELECTOR).remove();
        for (Element element : doc.select(BLOCK_SEPARATOR_SELECTOR)) {
            element.after(" ");
        }
        String text = doc.text();
        if (text.isEmpty()) return "";
        return WHITESPACE.matcher(text).replaceAll(" ").strip();
    }
}
