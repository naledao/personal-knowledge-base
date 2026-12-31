package com.example.backend.jianguoyun.domain.model;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * 坚果云 WebDAV 远程文件流式下载句柄。
 * 封装文件元数据与底层输入流，调用方必须在使用完毕后关闭释放网络连接。
 */
public final class JianguoyunDownloadStream implements AutoCloseable {
    private final String fileName;
    private final String relativePath;
    private final String remotePath;
    private final String contentType;
    private final long contentLength;
    private final InputStream inputStream;

    public JianguoyunDownloadStream(
            String fileName,
            String relativePath,
            String remotePath,
            String contentType,
            long contentLength,
            InputStream inputStream
    ) {
        this.fileName = Objects.requireNonNull(fileName, "fileName 不能为空");
        this.relativePath = Objects.requireNonNull(relativePath, "relativePath 不能为空");
        this.remotePath = Objects.requireNonNull(remotePath, "remotePath 不能为空");
        String normalizedType = contentType == null ? "" : contentType.trim();
        this.contentType = normalizedType.isEmpty() ? JianguoyunUploadFile.DEFAULT_CONTENT_TYPE : normalizedType;
        this.contentLength = contentLength >= 0L ? contentLength : -1L;
        this.inputStream = Objects.requireNonNull(inputStream, "inputStream 不能为空");
    }

    /**
     * 严格校验并规范化相对于工作目录的下载文件路径。
     * 拒绝空值、绝对路径、驱动器前缀、目录路径（末尾斜杠）、空段、'.'/'..' 与控制字符。
     */
    public static String normalizeRelativeFilePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.INVALID_FILE, "下载文件路径不能为空");
        }
        String trimmed = rawPath.trim();
        if (trimmed.startsWith("/") || trimmed.startsWith("\\")) {
            throw new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.INVALID_FILE, "下载文件路径必须为工作目录内的相对路径");
        }
        if (trimmed.length() >= 2 && trimmed.charAt(1) == ':') {
            throw new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.INVALID_FILE, "下载文件路径不能包含绝对路径前缀");
        }
        if (trimmed.endsWith("/") || trimmed.endsWith("\\")) {
            throw new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.INVALID_FILE, "下载路径必须指向文件而非目录");
        }
        String unified = trimmed.replace('\\', '/');
        String[] segments = unified.split("/", -1);
        StringBuilder normalized = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            String seg = segments[i];
            if (seg.isEmpty()) {
                throw new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.INVALID_FILE, "下载文件路径格式无效");
            }
            if (".".equals(seg) || "..".equals(seg)) {
                throw new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.INVALID_FILE, "下载文件路径不能包含 '.' 或 '..'");
            }
            for (int j = 0; j < seg.length(); j++) {
                char ch = seg.charAt(j);
                if (ch < 0x20 || ch == 0x7F) {
                    throw new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.INVALID_FILE, "下载文件路径不能包含控制字符");
                }
            }
            String finalSeg = (i == segments.length - 1) ? JianguoyunUploadFile.normalizeFileName(seg) : seg;
            if (normalized.length() > 0) {
                normalized.append('/');
            }
            normalized.append(finalSeg);
        }
        return normalized.toString();
    }

    /** 从已规范化的相对文件路径中提取末级文件名。 */
    public static String extractFileName(String normalizedRelativePath) {
        int lastSlash = normalizedRelativePath.lastIndexOf('/');
        return lastSlash >= 0 ? normalizedRelativePath.substring(lastSlash + 1) : normalizedRelativePath;
    }

    public String fileName() { return fileName; }
    public String relativePath() { return relativePath; }
    public String remotePath() { return remotePath; }
    public String contentType() { return contentType; }
    public long contentLength() { return contentLength; }
    public InputStream inputStream() { return inputStream; }

    @Override
    public void close() throws IOException {
        inputStream.close();
    }
}
