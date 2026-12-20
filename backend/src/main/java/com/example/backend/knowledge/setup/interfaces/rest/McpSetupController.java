package com.example.backend.knowledge.setup.interfaces.rest;

import com.example.backend.knowledge.setup.application.McpSetupService;
import com.example.backend.knowledge.setup.application.McpSetupService.PostQuizActionSettings;
import com.example.backend.knowledge.setup.application.McpSetupService.QuizPhrasingPreferenceSettings;
import com.example.backend.knowledge.setup.domain.McpSetupException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** MCP 全局设置 REST 控制器：供前端配置页面查看和编辑出题表述偏好与出题后动作设置。 */
@RestController
@RequestMapping("/api/mcp-setup")
public class McpSetupController {
    private final McpSetupService setupService;

    public McpSetupController(McpSetupService setupService) {
        this.setupService = setupService;
    }

    /** 更新出题后动作的请求体，留空表示清除。 */
    public record UpdatePostQuizActionRequest(String postQuizAction) {
    }

    /** 更新出题表述偏好的请求体，留空表示清除。 */
    public record UpdateQuizPhrasingPreferenceRequest(String quizPhrasingPreference) {
    }

    /** 读取当前生效的出题后动作设置。 */
    @GetMapping("/post-quiz-action")
    public PostQuizActionSettings getPostQuizAction() {
        return setupService.getPostQuizActionSettings();
    }

    /** 保存或清空当前生效的出题后动作设置。 */
    @PutMapping("/post-quiz-action")
    public PostQuizActionSettings updatePostQuizAction(@RequestBody UpdatePostQuizActionRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        return setupService.updatePostQuizAction(request.postQuizAction());
    }

    /** 读取当前生效的出题表述偏好设置。 */
    @GetMapping("/quiz-phrasing-preference")
    public QuizPhrasingPreferenceSettings getQuizPhrasingPreference() {
        return setupService.getQuizPhrasingPreferenceSettings();
    }

    /** 保存或清空当前生效的出题表述偏好设置。 */
    @PutMapping("/quiz-phrasing-preference")
    public QuizPhrasingPreferenceSettings updateQuizPhrasingPreference(
            @RequestBody UpdateQuizPhrasingPreferenceRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        return setupService.updateQuizPhrasingPreference(request.quizPhrasingPreference());
    }

    /** 参数校验失败时返回 400 ProblemDetail。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleBadRequest(IllegalArgumentException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    /** MCP 设置领域异常映射为对应 HTTP 状态码。 */
    @ExceptionHandler(McpSetupException.class)
    public ProblemDetail handleSetupException(McpSetupException ex) {
        HttpStatus status = switch (ex.code()) {
            case "SETUP_CONFLICT" -> HttpStatus.CONFLICT;
            case "SETUP_UNAVAILABLE" -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ProblemDetail.forStatusAndDetail(status, ex.getMessage());
    }
}