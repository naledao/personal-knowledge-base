package com.example.backend.knowledge.question.interfaces.mcp;

import com.example.backend.knowledge.question.application.KnowledgeQuestionApplicationService;
import com.example.backend.knowledge.question.domain.model.KnowledgeQuestion;
import com.example.backend.knowledge.shared.domain.model.PageRequest;
import com.example.backend.knowledge.shared.domain.model.PagedResult;
import java.util.List;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/** 面向 AI Agent 的知识条目操作工具，只负责数据校验与 CRUD，不负责知识提取或整理决策。 */
@Component
public class KnowledgeQuestionTools {
    private final KnowledgeQuestionApplicationService service;

    public KnowledgeQuestionTools(KnowledgeQuestionApplicationService service) {
        this.service = service;
    }

    /** 兼容既有 Java 调用方的四参数创建重载（非 MCP 工具）。 */
    public KnowledgeQuestion create(long topicId, String questionText, String answerText, Integer sortOrder) {
        return create(topicId, questionText, answerText, sortOrder, null, null, null, null);
    }

    /** 兼容既有 Java 调用方的五参数更新重载（非 MCP 工具）。 */
    public KnowledgeQuestion update(long id, Long topicId, String questionText, String answerText, Integer sortOrder) {
        return update(id, topicId, questionText, answerText, sortOrder, null, null, null, null);
    }

    /** 在指定专题下创建知识条目，支持笔记、自测问答、实践指南与速查清单。 */
    @McpTool(name = "create_knowledge_question", description = "在已有专题下创建知识条目；questionText、summary和answerText统一使用浅色主题的完整HTML文档，内联CSS及必要的JavaScript，可选传 entryType(note/qa/guide/cheatsheet)、summary、sourceUrl，但必须传入 1–4 个 tags；创建前先检查重复条目")
    public KnowledgeQuestion create(
            @McpToolParam(description = "所属专题ID", required = true) long topicId,
            @McpToolParam(description = "条目标题或具体问题，完整HTML文档，内联CSS与必要的JavaScript，适配移动端", required = true) String questionText,
            @McpToolParam(description = "知识正文或解析，完整 HTML 文档，采用浅色主题并内联 CSS 和必要的 JavaScript；不使用 Markdown 代码围栏，可选", required = false) String answerText,
            @McpToolParam(description = "排序值，非负整数，默认0", required = false) Integer sortOrder,
            @McpToolParam(description = "条目类型：note(知识笔记，默认)、qa(自测问答)、guide(实践指南/踩坑)、cheatsheet(速查清单)，可选", required = false) String entryType,
            @McpToolParam(description = "摘要，完整HTML文档，内联CSS与必要的JavaScript，适配移动端，可选", required = false) String summary,
            @McpToolParam(description = "知识来源链接（官方文档、博客或论文出处），可选", required = false) String sourceUrl,
            @McpToolParam(description = "关联标签名称列表（如 ['高频', '速查']），新建条目应传 1–4 个，缺失标签会自动创建", required = false) List<String> tags) {
        McpHtmlAnswerValidator.validate(answerText);
        return service.create(topicId, questionText, answerText, entryType, summary, sourceUrl, tags, sortOrder);
    }

    @McpTool(name = "get_knowledge_question", description = "根据条目ID获取完整知识条目内容与元数据")
    public KnowledgeQuestion get(@McpToolParam(description = "条目ID", required = true) long id) {
        return service.get(id);
    }

    @McpTool(name = "list_knowledge_questions", description = "分页查询知识条目摘要列表，默认第一页6条、每页最多6条；支持按专题ID筛选，列表不包含完整正文 answerText（如需正文请调用 get_knowledge_question），创建前可先检查已有内容")
    public PagedResult<KnowledgeQuestion> list(
            @McpToolParam(description = "可选的专题ID，不提供则查询全部", required = false) Long topicId,
            @McpToolParam(description = "页码，从1开始，默认1", required = false) Integer pageNum,
            @McpToolParam(description = "每页条数，默认6，最大6", required = false) Integer pageSize) {
        return service.list(topicId, PageRequest.of(pageNum, pageSize));
    }

    @McpTool(name = "update_knowledge_question", description = "更新已有知识条目，仅修改提供的字段；正文/摘要/来源传空字符串可清除，tags 传空列表可清空标签")
    public KnowledgeQuestion update(
            @McpToolParam(description = "需要更新的条目ID", required = true) long id,
            @McpToolParam(description = "新的所属专题ID，可选", required = false) Long topicId,
            @McpToolParam(description = "新的条目标题或问题，完整HTML文档，内联CSS与必要的JavaScript，可选", required = false) String questionText,
            @McpToolParam(description = "新的知识正文，完整 HTML 文档（内联 CSS 与必要的 JavaScript），可选；空字符串表示清除正文", required = false) String answerText,
            @McpToolParam(description = "新的排序值，可选", required = false) Integer sortOrder,
            @McpToolParam(description = "新的条目类型：note、qa、guide、cheatsheet，可选", required = false) String entryType,
            @McpToolParam(description = "新的摘要，完整HTML文档，内联CSS与必要的JavaScript，可选；空字符串表示清除", required = false) String summary,
            @McpToolParam(description = "新的来源链接，可选；空字符串表示清除", required = false) String sourceUrl,
            @McpToolParam(description = "新的标签名称列表，可选；传空数组表示清空标签", required = false) List<String> tags) {
        McpHtmlAnswerValidator.validate(answerText);
        return service.update(id, topicId, questionText, answerText, entryType, summary, sourceUrl, tags, null, null, sortOrder);
    }

    @McpTool(name = "delete_knowledge_question", description = "根据条目ID删除知识条目")
    public boolean delete(@McpToolParam(description = "条目ID", required = true) long id) {
        return service.delete(id);
    }
}
