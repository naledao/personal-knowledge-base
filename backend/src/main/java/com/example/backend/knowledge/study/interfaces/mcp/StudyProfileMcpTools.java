package com.example.backend.knowledge.study.interfaces.mcp;

import com.example.backend.knowledge.study.application.StudyProfileManagementService;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.SaveStudyProfileCommand;
import com.example.backend.knowledge.study.application.StudyProfileManagementService.StudyProfileDetail;
import java.util.List;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

/** 学习画像管理 MCP 工具层（二期）：查询详情、创建或更新画像、切换默认激活画像。 */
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
            @McpToolParam(description = "可选，额外讲解风格补充", required = false) String explainStyleRule) {
        return managementService.save(new SaveStudyProfileCommand(
                profileCode, name, isDefault, scopeSource, topics, techStackRule, explainStyleRule));
    }

    /** 将指定学习画像设为默认激活画像。 */
    @McpTool(name = "set_default_study_profile", description = "将指定学习画像设为默认激活画像，后续未指定 profileCode 的出题与解答均默认使用该画像。")
    public StudyProfileDetail setDefaultStudyProfile(
            @McpToolParam(description = "要设为默认的学习画像标识 profileCode", required = true) String profileCode) {
        return managementService.setDefault(profileCode);
    }
}
