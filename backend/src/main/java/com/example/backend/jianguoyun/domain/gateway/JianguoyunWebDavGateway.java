package com.example.backend.jianguoyun.domain.gateway;

import com.example.backend.jianguoyun.domain.model.JianguoyunConnectionCheckResult;
import com.example.backend.jianguoyun.domain.model.JianguoyunCredential;
import com.example.backend.jianguoyun.domain.model.JianguoyunDirectoryListing;
import com.example.backend.jianguoyun.domain.model.JianguoyunUploadFile;
import com.example.backend.jianguoyun.domain.model.JianguoyunUploadResult;

/** 坚果云 WebDAV 网关端口：负责连通性认证校验、工作目录初始化、文件上传与目录列表查询。 */
public interface JianguoyunWebDavGateway {
    /**
     * 校验坚果云 WebDAV 账号与第三方应用密码是否有效。
     * 若 ensureBasePath 为 true，则在认证成功后确保目标同步目录存在（不存在时逐级创建）。
     */
    JianguoyunConnectionCheckResult verifyAndPrepare(JianguoyunCredential credential, boolean ensureBasePath);

    /**
     * 将文件上传到坚果云 WebDAV 目标路径，必要时自动逐级创建父目录。
     *
     * @param credential 坚果云 WebDAV 连接凭据
     * @param file       待上传文件值对象
     * @return 上传结果元数据
     */
    JianguoyunUploadResult uploadFile(JianguoyunCredential credential, JianguoyunUploadFile file);

    /**
     * 递归列举坚果云工作目录（或其指定相对子目录）下的远程文件元数据列表。
     * 若目标目录尚未创建（HTTP 404），返回 exists=false 的空列表。
     *
     * @param credential        坚果云 WebDAV 连接凭据
     * @param relativeDirectory 相对于工作目录的子目录（可为空）
     * @return 目录文件列表及遍历元数据
     */
    JianguoyunDirectoryListing listFiles(JianguoyunCredential credential, String relativeDirectory);
}
