package com.example.backend.knowledge.study.interfaces.mcp;

import com.example.backend.knowledge.study.application.StudyProfileManagementService;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.StudyProfileEditSnapshot;
import java.util.List;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/** 日常通过对话局部更新画像，无需重走设置流程。 */
@Component
public class StudyProfileEditMcpTools {
    private final StudyProfileManagementService service;

    public StudyProfileEditMcpTools(StudyProfileManagementService service) {
        this.service = service;
    }

    @McpTool(name = "get_study_profile_for_edit", description = "修改前读取画像及其版本；省略标识时使用默认画像。")
    public StudyProfileEditSnapshot get(
            @McpToolParam(required = false, description = "可选画像标识") String profileCode) {
        return service.getEditSnapshot(profileCode);
    }

    @McpTool(name = "patch_study_profile", description = "用户明确确认后局部修改画像，仅修改提供的字段且不会改变默认画像；提交前必须读取并使用画像版本。")
    public StudyProfileEditSnapshot patch(
            @McpToolParam(description = "画像标识") String profileCode,
            @McpToolParam(description = "确认前读取的版本") String expectedRevision,
            @McpToolParam(required = false, description = "新画像名称") String name,
            @McpToolParam(required = false, description = "出题范围来源：profile、kb_category 或 kb_topic") String scopeSource,
            @McpToolParam(required = false, description = "新大纲条目") List<String> topics,
            @McpToolParam(required = false, description = "技术栈与落地偏好") String techStackRule,
            @McpToolParam(required = false, description = "新讲解风格") String explainStyleRule,
            @McpToolParam(required = false, description = "出题表述偏好，省略保留，空字符串清空") String quizPhrasingPreference,
            @McpToolParam(required = false, description = "出题后动作，省略保留，空字符串清空") String postQuizAction) {
        return service.patch(profileCode, expectedRevision, name, scopeSource, topics, techStackRule, explainStyleRule, quizPhrasingPreference, postQuizAction);
    }
}
