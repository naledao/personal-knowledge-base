package com.example.backend.knowledge.search.interfaces.mcp;

import com.example.backend.knowledge.search.application.HybridSearchService;
import com.example.backend.knowledge.search.domain.model.HybridSearchFilter;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import com.example.backend.knowledge.question.domain.repository.KnowledgeQuestionRepository;
import com.example.backend.knowledge.question.domain.model.KnowledgeQuestion;
import java.util.List;
import java.util.Optional;

/** 面向 AI 的相似题目搜索，独立于原有关键词搜索工具。 */
@Component
@ConditionalOnProperty(name="search.hybrid.enabled", havingValue="true")
public class HybridSearchTools {
    private final HybridSearchService service;
    private final KnowledgeQuestionRepository questions;
    public HybridSearchTools(HybridSearchService service, KnowledgeQuestionRepository questions) {
        this.service = service;
        this.questions = questions;
    }
    public record Result(String mode, List<KnowledgeQuestion> items) {}

    @McpTool(name="search_similar_questions", description="按自然语言搜索相似知识条目，融合语义与关键词排名，最多返回6个当前知识条目详情。支持专题、类型、标签和星标过滤；mode 表示实际检索模式。")
    public Result search(
            @McpToolParam(description="自然语言查询，必填，最长500字符", required=true) String query,
            @McpToolParam(description="专题ID", required=false) Long topicId,
            @McpToolParam(description="条目类型：note、qa、guide、cheatsheet", required=false) String entryType,
            @McpToolParam(description="精确标签名称", required=false) String tag,
            @McpToolParam(description="是否收藏", required=false) Boolean starred,
            @McpToolParam(description="返回数量，默认6，最多6", required=false) Integer limit) {
        var result = service.search(query, new HybridSearchFilter(topicId, entryType, tag, starred), limit);
        return new Result(result.mode(), result.questionIds().stream().map(questions::findById).flatMap(Optional::stream).toList());
    }
}
