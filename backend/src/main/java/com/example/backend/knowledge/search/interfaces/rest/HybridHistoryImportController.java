package com.example.backend.knowledge.search.interfaces.rest;

import com.example.backend.jianguoyun.application.JianguoyunSerialBackupApplicationService;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunBackupSubmission;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** 手动提交历史索引导入，复用备份串行队列，不依赖坚果云认证。 */
@RestController
public class HybridHistoryImportController {
    private final JianguoyunSerialBackupApplicationService service;

    public HybridHistoryImportController(JianguoyunSerialBackupApplicationService service) {
        this.service = service;
    }

    @PostMapping("/api/search/import-history")
    public JianguoyunBackupSubmission importHistory() {
        return service.submitHistoryImport();
    }

    @org.springframework.web.bind.annotation.GetMapping("/api/search/import-history/status")
    public com.example.backend.knowledge.search.domain.model.HistoryImportProgress status() {
        return service.historyImportStatus();
    }

    @ExceptionHandler(IllegalStateException.class)
    public ProblemDetail handleDisabled(IllegalStateException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }

    @ExceptionHandler(JianguoyunAuthException.class)
    public ProblemDetail handleQueueError(JianguoyunAuthException ex) {
        HttpStatus status = ex.errorCode() == JianguoyunAuthException.ErrorCode.BACKUP_BUSY
                ? HttpStatus.TOO_MANY_REQUESTS : HttpStatus.INTERNAL_SERVER_ERROR;
        return ProblemDetail.forStatusAndDetail(status, ex.getMessage());
    }
}
