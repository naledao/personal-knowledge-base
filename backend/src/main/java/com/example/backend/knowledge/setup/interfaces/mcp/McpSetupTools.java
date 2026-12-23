package com.example.backend.knowledge.setup.interfaces.mcp;

import com.example.backend.knowledge.setup.application.McpSetupService;
import com.example.backend.knowledge.setup.domain.McpSetupException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

/** 设置工具始终经过现有 API Key 鉴权，在首次完成前也可以调用。 */
@Component
public class McpSetupTools {
    public static final Set<String> NAMES = Set.of(
            "mcp_setup_status", "mcp_setup_save_step", "mcp_setup_finish", "mcp_setup_cancel_draft");
    private static final Logger LOG = LoggerFactory.getLogger(McpSetupTools.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private final McpSetupService service;

    public McpSetupTools(McpSetupService service) {
        this.service = service;
    }

    @McpTool(name = "mcp_setup_status", description = "用户说我要设置时先调用；只读列出全部设置项、当前生效值、草稿、revision 和可选学习画像，首次配置前后均可调用。")
    public CallToolResult status() {
        return result(service::status);
    }

    @McpTool(name = "mcp_setup_save_step", description = "按用户给出的答案保存单项草稿，不改生效值；返回下一步所需的最新 revision。首次沿用整套现有值时先保存 profileCode/use_current；主回答模式用 answerMode，自定义主回答提示词用 answerPrompt，辅助 Skill 用 answerSkill，知识库整理偏好用 organizePreference，可设置、沿用或清空自定义以恢复项目默认；当前目标画像的出题后动作使用 postQuizAction，可设置、沿用或清空（留空表示无额外动作）；当前目标画像的出题表述偏好使用 quizPhrasingPreference，可设置、沿用或清空（留空表示无额外偏好）。")
    public CallToolResult saveStep(
            @McpToolParam(description = "当前 revision") long expectedRevision,
            @McpToolParam(description = "设置目录中的字段 ID") String field,
            @McpToolParam(description = "操作：set、use_current、skip、clear") String operation,
            @McpToolParam(required = false, description = "文本字段的新值；profileCode 填已有或新画像标识") String value,
            @McpToolParam(required = false, description = "设置 topics 时传大纲条目数组") List<String> topics) {
        return result(() -> service.saveStep(expectedRevision, field, operation, value, topics));
    }

    @McpTool(name = "mcp_setup_finish", description = "展示最终摘要并得到用户明确确认后才调用；校验并提交草稿。仅在收到成功时告知用户已完成。")
    public CallToolResult finish(
            @McpToolParam(description = "用户确认的草稿 revision") long expectedRevision,
            @McpToolParam(description = "本次提交的唯一请求 ID，网络失败重试时复用同一个 ID") String requestId) {
        return result(() -> service.finish(expectedRevision, requestId));
    }

    @McpTool(name = "mcp_setup_cancel_draft", description = "用户明确取消本轮设置时丢弃草稿，不改变之前已生效的配置或完成状态。")
    public CallToolResult cancel(@McpToolParam(description = "当前 revision") long expectedRevision) {
        return result(() -> service.cancel(expectedRevision));
    }

    private static CallToolResult result(Supplier<?> action) {
        try {
            return CallToolResult.builder().addTextContent(JSON.writeValueAsString(action.get())).build();
        } catch (McpSetupException ex) {
            return CallToolResult.builder().isError(true).addTextContent(ex.getMessage()).build();
        } catch (DataAccessException | JsonProcessingException ex) {
            LOG.warn("MCP 设置数据暂不可用", ex);
            return CallToolResult.builder().isError(true).addTextContent("SETUP_UNAVAILABLE: 设置数据暂不可用").build();
        }
    }
}
