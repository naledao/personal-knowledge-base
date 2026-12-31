package com.example.backend.jianguoyun.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 坚果云 WebDAV 工作目录文件列表值对象。
 * 描述目标目录是否存在、遍历是否因数量/深度上限被截断以及按更新时间倒序排列的文件集合。
 */
public record JianguoyunDirectoryListing(
        String basePath,
        String directory,
        String remotePath,
        boolean exists,
        boolean truncated,
        List<JianguoyunRemoteFile> files,
        Instant listedAt
) {
    public JianguoyunDirectoryListing {
        basePath = Objects.requireNonNullElse(basePath, JianguoyunCredential.DEFAULT_BASE_PATH);
        directory = Objects.requireNonNullElse(directory, "");
        remotePath = Objects.requireNonNullElse(remotePath, basePath);
        files = files == null ? List.of() : List.copyOf(files);
        listedAt = listedAt == null ? Instant.now() : listedAt;
    }
}
