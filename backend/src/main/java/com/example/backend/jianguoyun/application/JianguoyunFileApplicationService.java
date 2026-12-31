package com.example.backend.jianguoyun.application;

import com.example.backend.jianguoyun.domain.gateway.JianguoyunWebDavGateway;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException.ErrorCode;
import com.example.backend.jianguoyun.domain.model.JianguoyunCredential;
import com.example.backend.jianguoyun.domain.model.JianguoyunDirectoryListing;
import com.example.backend.jianguoyun.domain.model.JianguoyunDownloadStream;
import com.example.backend.jianguoyun.domain.model.JianguoyunUploadFile;
import com.example.backend.jianguoyun.domain.model.JianguoyunUploadResult;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 坚果云通用文件上传应用服务。
 * 编排当前已绑定的坚果云连接凭据与 WebDAV 网关，提供字节数组、输入流、本地文件与 MultipartFile 多种通用上传入口。
 */
@Service
public class JianguoyunFileApplicationService {
    private final JianguoyunAuthApplicationService authService;
    private final JianguoyunWebDavGateway webDavGateway;

    public JianguoyunFileApplicationService(
            JianguoyunAuthApplicationService authService,
            JianguoyunWebDavGateway webDavGateway
    ) {
        this.authService = authService;
        this.webDavGateway = webDavGateway;
    }

    /**
     * 核心通用上传方法：使用当前已配置的坚果云凭据上传文件值对象。
     *
     * @param file 已封装目录、文件名、内容、MIME 类型与覆盖策略的领域值对象
     * @return 上传结果元数据
     */
    public JianguoyunUploadResult upload(JianguoyunUploadFile file) {
        return observations.task("file_upload", () -> uploadInternal(file), result -> "success");
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.example.backend.shared.application.Observability observations = com.example.backend.shared.application.Observability.NOOP;

    private JianguoyunUploadResult uploadInternal(JianguoyunUploadFile file) {
        if (file == null) {
            throw new JianguoyunAuthException(ErrorCode.INVALID_FILE, "上传文件参数不能为空");
        }
        JianguoyunCredential credential = authService.requireActiveCredential();
        return webDavGateway.uploadFile(credential, file);
    }

    /** 通用字节数组上传方法（默认允许覆盖同名文件）。 */
    public JianguoyunUploadResult upload(
            String relativeDirectory,
            String fileName,
            byte[] content,
            String contentType
    ) {
        return upload(relativeDirectory, fileName, content, contentType, true);
    }

    /** 通用字节数组上传方法（可指定是否覆盖同名文件）。 */
    public JianguoyunUploadResult upload(
            String relativeDirectory,
            String fileName,
            byte[] content,
            String contentType,
            boolean overwrite
    ) {
        JianguoyunUploadFile file = new JianguoyunUploadFile(relativeDirectory, fileName, content, contentType, overwrite);
        return upload(file);
    }

    /** 通用输入流上传方法：读取全部字节后上传到坚果云目标路径。 */
    public JianguoyunUploadResult upload(
            String relativeDirectory,
            String fileName,
            InputStream inputStream,
            String contentType,
            boolean overwrite
    ) {
        if (inputStream == null) {
            throw new JianguoyunAuthException(ErrorCode.INVALID_FILE, "上传文件输入流不能为空");
        }
        try {
            byte[] bytes = inputStream.readAllBytes();
            return upload(relativeDirectory, fileName, bytes, contentType, overwrite);
        } catch (IOException ex) {
            throw new JianguoyunAuthException(ErrorCode.INVALID_FILE, "读取上传文件流失败：" + ex.getMessage(), ex);
        }
    }

    /** 通用本地文件上传方法：自动探测文件名与 MIME 类型并上传至坚果云。 */
    public JianguoyunUploadResult upload(String relativeDirectory, Path localFile, boolean overwrite) {
        if (localFile == null || !Files.isRegularFile(localFile)) {
            throw new JianguoyunAuthException(ErrorCode.INVALID_FILE, "待上传的本地文件不存在或不是常规文件");
        }
        try {
            Path fileNamePath = localFile.getFileName();
            String fileName = fileNamePath == null ? "" : fileNamePath.toString();
            String contentType = Files.probeContentType(localFile);
            byte[] bytes = Files.readAllBytes(localFile);
            return upload(relativeDirectory, fileName, bytes, contentType, overwrite);
        } catch (IOException ex) {
            throw new JianguoyunAuthException(ErrorCode.INVALID_FILE, "读取本地文件失败：" + ex.getMessage(), ex);
        }
    }

    /** 通用 Web MultipartFile 上传方法（保留原始文件名）。 */
    public JianguoyunUploadResult upload(String relativeDirectory, MultipartFile multipartFile, boolean overwrite) {
        return upload(relativeDirectory, multipartFile, null, overwrite);
    }

    /** 通用 Web MultipartFile 上传方法（支持通过 overrideFileName 自定义远端文件名）。 */
    public JianguoyunUploadResult upload(
            String relativeDirectory,
            MultipartFile multipartFile,
            String overrideFileName,
            boolean overwrite
    ) {
        if (multipartFile == null || multipartFile.isEmpty()) {
            throw new JianguoyunAuthException(ErrorCode.INVALID_FILE, "请选择非空的上传文件");
        }
        String targetFileName = (overrideFileName != null && !overrideFileName.isBlank())
                ? overrideFileName
                : extractSafeFileName(multipartFile.getOriginalFilename());
        try {
            return upload(relativeDirectory, targetFileName, multipartFile.getBytes(), multipartFile.getContentType(), overwrite);
        } catch (IOException ex) {
            throw new JianguoyunAuthException(ErrorCode.INVALID_FILE, "读取上传文件内容失败：" + ex.getMessage(), ex);
        }
    }

    /**
     * 列举当前已绑定坚果云工作目录（或其指定相对子目录）下的远程文件列表。
     *
     * @param relativeDirectory 可选，相对于坚果云工作目录的子目录
     * @return 远程文件列表元数据（不含凭据）
     */
    public JianguoyunDirectoryListing listFiles(String relativeDirectory) {
        String normalizedDirectory = JianguoyunUploadFile.normalizeRelativeDirectory(relativeDirectory);
        JianguoyunCredential credential = authService.requireActiveCredential();
        return webDavGateway.listFiles(credential, normalizedDirectory);
    }

    /**
     * 打开当前已绑定坚果云工作目录内指定文件的流式下载句柄。
     *
     * @param relativePath 相对于坚果云工作目录的文件路径（如 backups/database/demo.sql）
     * @return 可关闭的远程文件下载流与元数据
     */
    public JianguoyunDownloadStream openDownload(String relativePath) {
        String normalizedPath = JianguoyunDownloadStream.normalizeRelativeFilePath(relativePath);
        JianguoyunCredential credential = authService.requireActiveCredential();
        return webDavGateway.openDownload(credential, normalizedPath);
    }
    /** 兼容部分客户端在原始文件名中携带路径前缀（如 C:\fakepath\a.png）的情况，仅提取末级文件名。 */
    private static String extractSafeFileName(String originalFilename) {
        if (originalFilename == null) {
            return "";
        }
        String normalized = originalFilename.trim().replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        return lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
    }
}