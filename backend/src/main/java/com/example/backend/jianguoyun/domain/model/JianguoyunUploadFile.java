package com.example.backend.jianguoyun.domain.model;

import java.util.Arrays;
import java.util.Objects;

/**
 * 坚果云通用待上传文件值对象。
 * 封装相对目录、文件名、字节内容、MIME 类型与覆盖策略的领域校验及远程路径计算。
 */
public final class JianguoyunUploadFile {
    /** 未指定 MIME 类型时的默认二进制流类型。 */
    public static final String DEFAULT_CONTENT_TYPE = "application/octet-stream";

    private final String relativeDirectory;
    private final String fileName;
    private final byte[] content;
    private final String contentType;
    private final boolean overwrite;

    /**
     * 构造待上传文件值对象，并校验相对目录、文件名与字节数组。
     *
     * @param relativeDirectory 相对于坚果云工作目录的子目录（可为空，支持多级路径）
     * @param fileName          文件名（不可包含路径分隔符、控制字符或上级路径）
     * @param content           文件字节内容（不能为 null）
     * @param contentType       MIME 类型（为空时默认 application/octet-stream）
     * @param overwrite         目标文件已存在时是否允许覆盖
     */
    public JianguoyunUploadFile(
            String relativeDirectory,
            String fileName,
            byte[] content,
            String contentType,
            boolean overwrite
    ) {
        this.relativeDirectory = normalizeRelativeDirectory(relativeDirectory);
        this.fileName = normalizeFileName(fileName);
        if (content == null) {
            throw new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.INVALID_FILE, "上传文件内容不能为空");
        }
        this.content = content.clone();
        String normalizedType = contentType == null ? "" : contentType.trim();
        this.contentType = normalizedType.isEmpty() ? DEFAULT_CONTENT_TYPE : normalizedType;
        this.overwrite = overwrite;
    }

    /** 便捷工厂方法：默认开启覆盖模式。 */
    public static JianguoyunUploadFile of(String relativeDirectory, String fileName, byte[] content, String contentType) {
        return new JianguoyunUploadFile(relativeDirectory, fileName, content, contentType, true);
    }

    /** 规范化相对子目录，统一为无首尾斜杠的多级路径格式；空值返回空字符串。 */
    public static String normalizeRelativeDirectory(String rawDirectory) {
        if (rawDirectory == null) {
            return "";
        }
        String cleaned = rawDirectory.trim().replace('\\', '/');
        if (cleaned.isEmpty() || "/".equals(cleaned)) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String segment : cleaned.split("/")) {
            String trimmed = segment.trim();
            if (trimmed.isEmpty() || ".".equals(trimmed)) {
                continue;
            }
            if ("..".equals(trimmed)) {
                throw new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.INVALID_FILE, "目录路径不能包含上级路径 '..'");
            }
            validatePathSegmentChars(trimmed, "目录名");
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(trimmed);
        }
        return sb.toString();
    }

    /** 校验并规范化文件名，禁止空值、路径分隔符与控制字符。 */
    public static String normalizeFileName(String rawFileName) {
        String trimmed = rawFileName == null ? "" : rawFileName.trim();
        if (trimmed.isEmpty()) {
            throw new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.INVALID_FILE, "上传文件名不能为空");
        }
        if (trimmed.contains("/") || trimmed.contains("\\")) {
            throw new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.INVALID_FILE, "上传文件名不能包含路径分隔符");
        }
        if (".".equals(trimmed) || "..".equals(trimmed)) {
            throw new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.INVALID_FILE, "上传文件名不合法");
        }
        validatePathSegmentChars(trimmed, "上传文件名");
        return trimmed;
    }

    private static void validatePathSegmentChars(String segment, String fieldLabel) {
        for (int i = 0; i < segment.length(); i++) {
            char ch = segment.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                throw new JianguoyunAuthException(JianguoyunAuthException.ErrorCode.INVALID_FILE, fieldLabel + "不能包含控制字符");
            }
        }
    }

    /** 返回相对于工作目录的规范化文件路径（如 attachments/demo.txt 或 demo.txt）。 */
    public String relativePath() {
        return relativeDirectory.isEmpty() ? fileName : relativeDirectory + "/" + fileName;
    }

    /** 计算该文件在坚果云上的目标父目录绝对路径（以单斜杠开头，无末尾斜杠）。 */
    public String resolveRemoteDirectory(JianguoyunCredential credential) {
        Objects.requireNonNull(credential, "credential 不能为空");
        String base = credential.basePath();
        if (relativeDirectory.isEmpty()) {
            return base;
        }
        return "/".equals(base) ? "/" + relativeDirectory : base + "/" + relativeDirectory;
    }

    /** 计算该文件在坚果云上的完整绝对路径（以单斜杠开头）。 */
    public String resolveRemotePath(JianguoyunCredential credential) {
        String dir = resolveRemoteDirectory(credential);
        return "/".equals(dir) ? "/" + fileName : dir + "/" + fileName;
    }

    /** 计算该文件对应的完整 WebDAV 请求 URL（含中文与空格路径段编码）。 */
    public String resolveRemoteUrl(JianguoyunCredential credential) {
        Objects.requireNonNull(credential, "credential 不能为空");
        String root = credential.serverUrl().endsWith("/")
                ? credential.serverUrl().substring(0, credential.serverUrl().length() - 1)
                : credential.serverUrl();
        return root + JianguoyunCredential.encodePathSegments(resolveRemotePath(credential));
    }

    public String relativeDirectory() {
        return relativeDirectory;
    }

    public String fileName() {
        return fileName;
    }

    /** 返回文件字节内容的防御性副本。 */
    public byte[] content() {
        return content.clone();
    }

    public long sizeBytes() {
        return content.length;
    }

    public String contentType() {
        return contentType;
    }

    public boolean overwrite() {
        return overwrite;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof JianguoyunUploadFile that)) return false;
        return overwrite == that.overwrite
                && Objects.equals(relativeDirectory, that.relativeDirectory)
                && Objects.equals(fileName, that.fileName)
                && Arrays.equals(content, that.content)
                && Objects.equals(contentType, that.contentType);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(relativeDirectory, fileName, contentType, overwrite);
        result = 31 * result + Arrays.hashCode(content);
        return result;
    }
}