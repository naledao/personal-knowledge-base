package com.example.backend.knowledge.study.interfaces.mcp;

import com.example.backend.knowledge.study.application.StudyGuidanceApplicationService;
import com.example.backend.knowledge.study.application.StudyGuidanceApplicationService.StudyProfileSummary;
import io.modelcontextprotocol.spec.McpSchema.GetPromptResult;
import io.modelcontextprotocol.spec.McpSchema.PromptMessage;
import io.modelcontextprotocol.spec.McpSchema.Role;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.util.List;
import org.springframework.ai.mcp.annotation.McpArg;
import org.springframework.ai.mcp.annotation.McpPrompt;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/**
 * 学习与自测引导 MCP 接口层：同时提供 @McpTool 通用入口与 @McpPrompt 快捷指令入口。
 */
@Component
public class KnowledgeStudyGuidanceTools {
    private final StudyGuidanceApplicationService service;

    public KnowledgeStudyGuidanceTools(StudyGuidanceApplicationService service) {
        this.service = service;
    }

    /** 出题前调用：在服务端随机抽选或锁定考察方向，并返回完整出题红线与去重参考。 */
    @McpTool(name = "prepare_quiz_question", description = "出题准备工具：当用户索要题目/面试题/自测题时必须先调用。支持指定方向或由服务端按方案 B 反比权重随机抽选方向（初始权重相同，每抽中一次权重加 1，权重越小抽中概率越大，指定方向命中范围时同样累加权重），并返回去重摘要与出题规范（只出题、绝不输出答案）。")
    public String prepareQuizQuestion(
            @McpToolParam(description = "可选，用户明确指定的考察方向（如 Redis、Spring Security）；不传时由服务端随机抽选", required = false) String topic,
            @McpToolParam(description = "可选，学习画像标识（如 java-fullstack-interview），缺省使用默认画像", required = false) String profileCode,
            @McpToolParam(description = "可选，覆盖抽题范围来源：profile、kb_category 或 kb_topic", required = false) String scopeSource,
            @McpToolParam(description = "可选，是否查询知识库已有相关条目标题作为去重参考，默认 true", required = false) Boolean includeExistingHints) {
        return service.prepareQuizGuidance(topic, profileCode, scopeSource, includeExistingHints);
    }

    /** 为支持 MCP Prompts 的客户端提供出题快捷指令，与 prepare_quiz_question 共用逻辑。 */
    @McpPrompt(name = "quiz_question", title = "随机或定向出题", description = "锁定或随机抽选考察方向并获取严格出题规范（只输出题目，绝不输出答案）")
    public GetPromptResult quizQuestionPrompt(
            @McpArg(name = "topic", description = "可选，指定考察方向", required = false) String topic,
            @McpArg(name = "profileCode", description = "可选，学习画像标识", required = false) String profileCode) {
        String guidance = service.prepareQuizGuidance(topic, profileCode, null, true);
        return GetPromptResult.builder(List.of(
                new PromptMessage(Role.USER, TextContent.builder(guidance).build())))
                .description("knowledge-mcp 出题与自测规范")
                .build();
    }

    /** 解答或讲解问题前调用：获取当前生效学习画像的技术栈偏好与通俗图解讲解方法论。 */
    @McpTool(name = "get_answer_explain_rules", description = "只读解答规范工具：当用户明确要求回答题目、给解析或讲解原理时调用，获取当前学习画像的技术栈偏好与通俗图解讲解规范。")
    public String getAnswerExplainRules(
            @McpToolParam(description = "可选，学习画像标识，缺省使用默认画像", required = false) String profileCode) {
        return service.getAnswerExplainRules(profileCode);
    }

    /** 为支持 MCP Prompts 的客户端提供解答快捷指令，与 get_answer_explain_rules 共用逻辑。 */
    @McpPrompt(name = "explain_answer", title = "解答与图解讲解规范", description = "获取当前学习画像的技术栈约束与通俗图解（ELI5）讲解规范")
    public GetPromptResult explainAnswerPrompt(
            @McpArg(name = "profileCode", description = "可选，学习画像标识", required = false) String profileCode) {
        String rules = service.getAnswerExplainRules(profileCode);
        return GetPromptResult.builder(List.of(
                new PromptMessage(Role.USER, TextContent.builder(rules).build())))
                .description("knowledge-mcp 解答与通俗图解讲解规范")
                .build();
    }

    @McpTool(name = "list_answer_skills", description = "列出知识库后端已经集成的解答 Skill 及其来源；设置期间使用 mcp_setup_status 查看选项。")
    public List<com.example.backend.knowledge.study.application.StudyAnswerSkills.Summary> listAnswerSkills() {
        return service.listAnswerSkills();
    }

    @McpTool(name = "get_answer_skill", description = "读取指定或当前辅助 Skill 的原文；它只辅助解释，不决定正文。回答问题请先调用 get_answer_explain_rules。")
    public com.example.backend.knowledge.study.application.StudyAnswerSkills.LoadedSkill getAnswerSkill(
            @McpToolParam(required = false, description = "可选 Skill 标识；缺省读取当前生效的默认项") String skillCode) {
        return service.getAnswerSkill(skillCode);
    }

    /** 查询当前可用的学习与出题画像列表。 */
    @McpTool(name = "list_study_profiles", description = "只读查询当前可用的学习与出题画像列表（含标识、名称、范围来源、技术栈偏好与范围条目数）。")
    public List<StudyProfileSummary> listStudyProfiles() {
        return service.listStudyProfiles();
    }
}
