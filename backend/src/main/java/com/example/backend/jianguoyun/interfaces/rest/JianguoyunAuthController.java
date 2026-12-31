package com.example.backend.jianguoyun.interfaces.rest;

import com.example.backend.jianguoyun.application.JianguoyunAuthApplicationService;
import com.example.backend.jianguoyun.application.dto.JianguoyunSaveResult;
import com.example.backend.jianguoyun.application.dto.SaveJianguoyunConfigCommand;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthStatus;
import com.example.backend.jianguoyun.domain.model.JianguoyunConnectionCheckResult;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 坚果云 WebDAV 认证与配置 REST 接口。
 * 全部接口均受现有 Bearer API Key 鉴权保护。
 */
@RestController
@RequestMapping("/api/jianguoyun/auth")
public class JianguoyunAuthController {
    private final JianguoyunAuthApplicationService authService;

    public JianguoyunAuthController(JianguoyunAuthApplicationService authService) {
        this.authService = authService;
    }

    /** 查询当前坚果云连接状态与配置摘要（不返回应用密码）。 */
    @GetMapping("/status")
    public JianguoyunAuthStatus status() {
        return authService.getStatus();
    }

    /** 测试坚果云 WebDAV 连通性与账号密码有效性，不强制修改数据库。 */
    @PostMapping("/test")
    public JianguoyunConnectionCheckResult testConnection(@RequestBody(required = false) SaveJianguoyunConfigCommand command) {
        return authService.testConnection(command);
    }

    /** 校验认证、自动准备同步工作目录并持久化保存配置。 */
    @PutMapping("/config")
    public JianguoyunSaveResult saveAndConnect(@RequestBody SaveJianguoyunConfigCommand command) {
        return authService.saveAndConnect(command);
    }

    /** 解绑当前坚果云账号并清除本地持久化配置。 */
    @DeleteMapping
    public ResponseEntity<Void> disconnect() {
        authService.disconnect();
        return ResponseEntity.noContent().build();
    }

    /** 将坚果云认证领域异常映射为标准 RFC 7807 ProblemDetail 响应。 */
    @ExceptionHandler(JianguoyunAuthException.class)
    public ProblemDetail handleAuthException(JianguoyunAuthException ex) {
        HttpStatus status = switch (ex.errorCode()) {
            case INVALID_CONFIG, INVALID_FILE -> HttpStatus.BAD_REQUEST;
            case FILE_ALREADY_EXISTS -> HttpStatus.CONFLICT;
            case NOT_CONNECTED, FILE_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case AUTHENTICATION_FAILED -> HttpStatus.BAD_REQUEST;
            case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
            case BACKUP_EXPORT_FAILED -> HttpStatus.INTERNAL_SERVER_ERROR;
            case WEBDAV_ERROR -> HttpStatus.BAD_GATEWAY;
            case BACKUP_BUSY -> HttpStatus.TOO_MANY_REQUESTS;
        };
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(status, ex.getMessage());
        detail.setProperty("errorCode", ex.errorCode().name());
        return detail;
    }
}