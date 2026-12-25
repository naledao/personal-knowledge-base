package com.example.backend.jianguoyun.application;

import com.example.backend.jianguoyun.domain.gateway.DatabaseBackupExporter;
import com.example.backend.jianguoyun.domain.model.DatabaseBackupSnapshot;
import com.example.backend.jianguoyun.domain.model.JianguoyunDatabaseBackupResult;
import com.example.backend.jianguoyun.domain.model.JianguoyunUploadResult;
import org.springframework.stereotype.Service;

/**
 * 坚果云数据库备份应用服务。
 * 负责编排坚果云连接校验、导出 MySQL SQL 快照以及调用通用文件上传服务将备份文件上传至坚果云。
 */
@Service
public class JianguoyunDatabaseBackupApplicationService {
    /** 默认数据库备份子目录（位于坚果云工作目录下）。 */
    public static final String DEFAULT_BACKUP_DIRECTORY = "backups/database";

    private final JianguoyunAuthApplicationService authService;
    private final DatabaseBackupExporter backupExporter;
    private final JianguoyunFileApplicationService fileApplicationService;

    public JianguoyunDatabaseBackupApplicationService(
            JianguoyunAuthApplicationService authService,
            DatabaseBackupExporter backupExporter,
            JianguoyunFileApplicationService fileApplicationService
    ) {
        this.authService = authService;
        this.backupExporter = backupExporter;
        this.fileApplicationService = fileApplicationService;
    }

    /** 导出当前数据库 SQL 快照并上传到坚果云默认备份目录。 */
    public JianguoyunDatabaseBackupResult backupToJianguoyun() {
        return backupToJianguoyun(null);
    }

    /**
     * 导出当前数据库 SQL 快照并上传到坚果云指定子目录。
     *
     * @param customDirectory 可选相对子目录；为空时默认使用 backups/database
     * @return 数据库备份与上传结果摘要
     */
    public JianguoyunDatabaseBackupResult backupToJianguoyun(String customDirectory) {
        return observations.task("database_backup", () -> backupToJianguoyunInternal(customDirectory), result -> "success");
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.example.backend.shared.application.Observability observations = com.example.backend.shared.application.Observability.NOOP;

    private JianguoyunDatabaseBackupResult backupToJianguoyunInternal(String customDirectory) {
        // 先校验坚果云连接凭据是否已配置，未连接时快速失败，避免无意义的数据库导出
        authService.requireActiveCredential();

        DatabaseBackupSnapshot snapshot = backupExporter.exportSqlSnapshot();
        String targetDirectory = (customDirectory == null || customDirectory.isBlank())
                ? DEFAULT_BACKUP_DIRECTORY
                : customDirectory;

        JianguoyunUploadResult uploadResult = fileApplicationService.upload(
                targetDirectory,
                snapshot.fileName(),
                snapshot.sqlContent(),
                "application/sql; charset=utf-8",
                true
        );

        return new JianguoyunDatabaseBackupResult(
                snapshot.databaseName(),
                uploadResult.fileName(),
                uploadResult.remotePath(),
                uploadResult.relativePath(),
                uploadResult.remoteUrl(),
                snapshot.tableCount(),
                snapshot.totalRows(),
                uploadResult.sizeBytes(),
                uploadResult.statusCode(),
                uploadResult.uploadedAt()
        );
    }
}