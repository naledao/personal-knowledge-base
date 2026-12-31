package com.example.backend.jianguoyun.domain.model;

/** 坚果云 WebDAV 认证、配置、文件传输与数据库备份领域异常，使用错误码区分各类失败原因。 */
public class JianguoyunAuthException extends RuntimeException {
    private final ErrorCode errorCode;

    /** 坚果云领域错误码。 */
    public enum ErrorCode {
        /** 连接配置参数校验失败。 */
        INVALID_CONFIG,
        /** 上传文件参数、路径或内容校验失败。 */
        INVALID_FILE,
        /** 尚未保存坚果云连接凭据。 */
        NOT_CONNECTED,
        /** 坚果云账号或第三方应用密码无效（401）。 */
        AUTHENTICATION_FAILED,
        /** 坚果云访问受限或风控拦截（403/429）。 */
        ACCESS_DENIED,
        /** 目标文件已存在且未开启覆盖模式（409）。 */
        FILE_ALREADY_EXISTS,
        /** 坚果云远程目标文件不存在（404）。 */
        FILE_NOT_FOUND,
        /** 数据库备份导出失败（500）。 */
        BACKUP_EXPORT_FAILED,
        /** 请求坚果云 WebDAV 服务失败。 */
        WEBDAV_ERROR,
        /** 备份任务排队已满，暂时无法接收新的备份任务。 */
        BACKUP_BUSY
    }

    public JianguoyunAuthException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public JianguoyunAuthException(ErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    /** 返回领域错误码。 */
    public ErrorCode errorCode() {
        return errorCode;
    }
}