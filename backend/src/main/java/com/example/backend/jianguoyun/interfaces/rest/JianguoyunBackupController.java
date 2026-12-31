package com.example.backend.jianguoyun.interfaces.rest;

import com.example.backend.jianguoyun.application.JianguoyunDatabaseBackupApplicationService;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunDatabaseBackupResult;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 坚果云数据库备份 REST 接口。
 * 路由位于 /api/jianguoyun/** 下，自动受现有 Bearer API Key 鉴权保护。
 */
@RestController
@RequestMapping("/api/jianguoyun/backups")
public class JianguoyunBackupController {
    private final JianguoyunDatabaseBackupApplicationService backupService;

    public JianguoyunBackupController(JianguoyunDatabaseBackupApplicationService backupService) {
        this.backupService = backupService;
    }

    /**
     * 立即导出当前 MySQL 数据库 SQL 备份并上传至坚果云。
     *
     * @param directory 可选，坚果云工作目录下的相对子目录，默认 backups/database
     * @return 备份文件元数据与远端路径
     */
    @PostMapping("/database")
    public JianguoyunDatabaseBackupResult backupDatabase(
            @RequestParam(value = "directory", required = false) String directory
    ) {
        return backupService.backupToJianguoyun(directory);
    }

    /** 将坚果云与备份领域异常映射为标准 RFC 7807 ProblemDetail 响应。 */
    @ExceptionHandler(JianguoyunAuthException.class)
    public ProblemDetail handleBackupException(JianguoyunAuthException ex) {
        HttpStatus status = switch (ex.errorCode()) {
            case INVALID_CONFIG, INVALID_FILE, AUTHENTICATION_FAILED -> HttpStatus.BAD_REQUEST;
            case NOT_CONNECTED, FILE_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
            case FILE_ALREADY_EXISTS -> HttpStatus.CONFLICT;
            case BACKUP_EXPORT_FAILED -> HttpStatus.INTERNAL_SERVER_ERROR;
            case WEBDAV_ERROR -> HttpStatus.BAD_GATEWAY;
            case BACKUP_BUSY -> HttpStatus.TOO_MANY_REQUESTS;
        };
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(status, ex.getMessage());
        detail.setProperty("errorCode", ex.errorCode().name());
        return detail;
    }
}