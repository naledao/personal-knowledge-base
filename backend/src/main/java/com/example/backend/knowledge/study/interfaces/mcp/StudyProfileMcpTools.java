package com.example.backend.knowledge.study.interfaces.mcp;

import com.example.backend.knowledge.study.application.StudyProfileManagementService;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.SaveStudyProfileCommand;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.ScopeWeightSummary;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.StudyProfileDetail;
import java.util.List;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/** 学习画像管理 MCP 工具层：查询详情、创建或更新画像、切换默认激活画像以及管理出题范围权重。 */
@Component
public class StudyProfileMcpTools {
    private final StudyProfileManagementService managementService;

    public StudyProfileMcpTools(StudyProfileManagementService managementService) {
        this.managementService = managementService;
    }

    /** 查询指定学习画像的完整配置，缺省返回默认画像。 */
    @McpTool(name = "get_study_profile", description = "只读查询指定学习画像的完整配置（含全部大纲条目、技术栈偏好与讲解风格）；不传 profileCode 时返回默认画像。")
    public StudyProfileDetail getStudyProfile(
            @McpToolParam(description = "可选，学习画像标识，缺省返回默认画像", required = false) String profileCode) {
        return managementService.getDetail(profileCode);
    }

    /** 创建或更新学习画像并持久化到数据库。 */
    @McpTool(name = "save_study_profile", description = "创建或更新学习与出题画像（持久化到数据库）。支持维护大纲条目列表、切换范围来源(profile/kb_category/kb_topic)、技术栈偏好及讲解风格。")
    public StudyProfileDetail saveStudyProfile(
            @McpToolParam(description = "学习画像唯一标识，仅允许字母/数字/连字符/下划线", required = true) String profileCode,
            @McpToolParam(description = "画像显示名称", required = true) String name,
            @McpToolParam(description = "可选，是否设为默认激活画像", required = false) Boolean isDefault,
            @McpToolParam(description = "可选，出题范围来源：profile、kb_category 或 kb_topic", required = false) String scopeSource,
            @McpToolParam(description = "可选，自定义出题大纲条目列表", required = false) List<String> topics,
            @McpToolParam(description = "可选，默认技术栈与落地偏好说明", required = false) String techStackRule,
            @McpToolParam(description = "可选，额外讲解风格补充", required = false) String explainStyleRule,
            @McpToolParam(required = false, description = "出题表述偏好，省略保留，空字符串清空") String quizPhrasingPreference,
            @McpToolParam(required = false, description = "出题后动作，省略保留，空字符串清空") String postQuizAction) {
        return managementService.save(new SaveStudyProfileCommand(
                profileCode, name, isDefault, scopeSource, topics, techStackRule, explainStyleRule, quizPhrasingPreference, postQuizAction));
    }

    /** 将指定学习画像设为默认激活画像。 */
    @McpTool(name = "set_default_study_profile", description = "将指定学习画像设为默认激活画像，后续未指定 profileCode 的出题与解答均默认使用该画像。")
    public StudyProfileDetail setDefaultStudyProfile(
            @McpToolParam(description = "要设为默认的学习画像标识 profileCode", required = true) String profileCode) {
        return managementService.setDefault(profileCode);
    }

    /** 只读查询指定学习画像出题范围的权重分布与实时抽中概率。 */
    @McpTool(name = "get_quiz_scope_weights", description = "只读查询指定学习画像出题范围的权重分布、累计抽中次数与实时抽中概率（权重越小概率越大）；不传 profileCode 时使用默认画像。")
    public ScopeWeightSummary getQuizScopeWeights(
            @McpToolParam(description = "可选，学习画像标识，缺省使用默认画像", required = false) String profileCode,
            @McpToolParam(description = "可选，出题范围来源：profile、kb_category 或 kb_topic", required = false) String scopeSource) {
        return managementService.getScopeWeights(profileCode, scopeSource);
    }

    /** 重置指定学习画像出题范围的全部权重为初始值 1。 */
    @McpTool(name = "reset_quiz_scope_weights", description = "将指定学习画像出题范围的全部条目权重重置为初始值 1 并清空抽中计数，开启新一轮均匀随机出题。")
    public ScopeWeightSummary resetQuizScopeWeights(
            @McpToolParam(description = "可选，学习画像标识，缺省使用默认画像", required = false) String profileCode,
            @McpToolParam(description = "可选，出题范围来源：profile、kb_category 或 kb_topic", required = false) String scopeSource) {
        return managementService.resetScopeWeights(profileCode, scopeSource);
    }
}