package com.example.backend.jianguoyun.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * 坚果云 WebDAV 远程文件元数据值对象。
 * 仅包含展示所需的只读元数据，不包含任何认证凭据或第三方应用密码。
 */
public record JianguoyunRemoteFile(
        String fileName,
        String relativePath,
        String remotePath,
        long sizeBytes,
        String contentType,
        Instant lastModified,
        String etag
) {
    public JianguoyunRemoteFile {
        fileName = Objects.requireNonNullElse(fileName, "");
        relativePath = Objects.requireNonNullElse(relativePath, "");
        remotePath = Objects.requireNonNullElse(remotePath, "");
        sizeBytes = Math.max(0L, sizeBytes);
        contentType = Objects.requireNonNullElse(contentType, "");
        etag = Objects.requireNonNullElse(etag, "");
    }
}
