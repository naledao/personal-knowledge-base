package com.example.backend.jianguoyun.interfaces.rest;

import com.example.backend.jianguoyun.application.JianguoyunFileApplicationService;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunDirectoryListing;
import com.example.backend.jianguoyun.domain.model.JianguoyunUploadResult;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 坚果云通用文件上传与目录文件列表查询 REST 接口。
 * 路由位于 /api/jianguoyun/** 下，自动受现有 Bearer API Key 鉴权保护。
 */
@RestController
@RequestMapping("/api/jianguoyun/files")
public class JianguoyunFileController {
    private final JianguoyunFileApplicationService fileService;

    public JianguoyunFileController(JianguoyunFileApplicationService fileService) {
        this.fileService = fileService;
    }

    /**
     * 列举当前已绑定坚果云工作目录（或其相对子目录）下的远程文件列表。
     *
     * @param directory 可选，相对于坚果云工作目录的子目录（如 backups/database）
     * @return 远程文件列表元数据（不含任何密码或认证凭据）
     */
    @GetMapping
    public JianguoyunDirectoryListing listFiles(
            @RequestParam(value = "directory", required = false) String directory
    ) {
        return fileService.listFiles(directory);
    }

    /**
     * 通用文件上传接口：接收 multipart/form-data 文件并上传到当前已连接的坚果云工作目录。
     *
     * @param file      待上传文件
     * @param directory 可选，相对于坚果云工作目录的子目录（如 attachments/2026）
     * @param fileName  可选，覆盖原始文件名的远端目标文件名
     * @param overwrite 可选，目标已存在时是否覆盖，默认 true
     * @return 坚果云上传结果元数据
     */
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public JianguoyunUploadResult upload(
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "directory", required = false) String directory,
            @RequestParam(value = "fileName", required = false) String fileName,
            @RequestParam(value = "overwrite", defaultValue = "true") boolean overwrite
    ) {
        return fileService.upload(directory, file, fileName, overwrite);
    }

    /** 将坚果云领域异常映射为标准 RFC 7807 ProblemDetail 响应。 */
    @ExceptionHandler(JianguoyunAuthException.class)
    public ProblemDetail handleJianguoyunException(JianguoyunAuthException ex) {
        HttpStatus status = switch (ex.errorCode()) {
            case INVALID_CONFIG, INVALID_FILE, AUTHENTICATION_FAILED -> HttpStatus.BAD_REQUEST;
            case NOT_CONNECTED -> HttpStatus.NOT_FOUND;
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