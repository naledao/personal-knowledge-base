package com.example.backend.jianguoyun.infrastructure.webdav;

import com.example.backend.jianguoyun.domain.gateway.JianguoyunWebDavGateway;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException;
import com.example.backend.jianguoyun.domain.model.JianguoyunAuthException.ErrorCode;
import com.example.backend.jianguoyun.domain.model.JianguoyunConnectionCheckResult;
import com.example.backend.jianguoyun.domain.model.JianguoyunCredential;
import com.example.backend.jianguoyun.domain.model.JianguoyunDirectoryListing;
import com.example.backend.jianguoyun.domain.model.JianguoyunDownloadStream;
import com.example.backend.jianguoyun.domain.model.JianguoyunRemoteFile;
import com.example.backend.jianguoyun.domain.model.JianguoyunUploadFile;
import com.example.backend.jianguoyun.domain.model.JianguoyunUploadResult;
import com.example.backend.jianguoyun.infrastructure.config.JianguoyunProperties;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongSupplier;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * 基于 JDK 17 原生 HttpClient 的坚果云 WebDAV 网关实现。
 * 使用 PROPFIND 校验 Basic Auth 认证并列举目录，使用 MKCOL 逐级创建目录，使用 PUT 上传文件。
 */
@Component
public class HttpClientJianguoyunWebDavGateway implements JianguoyunWebDavGateway {
    private static final String DAV_NS = "DAV:";
    private static final String PROPFIND_BODY = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
            + "<d:propfind xmlns:d=\"DAV:\"><d:prop><d:displayname/><d:resourcetype/></d:prop></d:propfind>";
    /** 列举目录时额外请求文件大小、类型、修改时间与 ETag，供前端展示备份文件元数据。 */
    private static final String LIST_PROPFIND_BODY = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
            + "<d:propfind xmlns:d=\"DAV:\"><d:prop><d:displayname/><d:resourcetype/>"
            + "<d:getcontentlength/><d:getcontenttype/><d:getlastmodified/><d:getetag/></d:prop></d:propfind>";
    /** 防止深层或超大目录触发坚果云 WebDAV 限流（429）与耗时过长。 */
    private static final int MAX_LIST_DEPTH = 5;
    private static final int MAX_LIST_DIRECTORIES = 30;
    private static final int MAX_LIST_FILES = 500;
    /** 单次递归列举的整体耗时预算，低于前端 25 秒请求超时，避免长时间卡死或整页失败。 */
    static final Duration DEFAULT_LIST_TIME_BUDGET = Duration.ofSeconds(15);
    /** 下载 GET 允许的最大安全重定向次数，防止重定向死循环。 */
    private static final int MAX_DOWNLOAD_REDIRECTS = 5;

    private final HttpClient httpClient;
    private final Duration requestTimeout;
    private final Duration uploadTimeout;
    private final Duration listTimeBudget;
    private final LongSupplier nanoClock;

    @Autowired
    public HttpClientJianguoyunWebDavGateway(JianguoyunProperties properties) {
        this(
                HttpClient.newBuilder().connectTimeout(properties.connectTimeout()).build(),
                properties.requestTimeout(),
                properties.uploadTimeout()
        );
    }

    /** 供单元测试注入自定义超时与 HttpClient 的构造器。 */
    HttpClientJianguoyunWebDavGateway(HttpClient httpClient, Duration requestTimeout) {
        this(httpClient, requestTimeout, requestTimeout);
    }

    /** 供单元测试分别指定常规请求超时与上传超时的构造器。 */
    HttpClientJianguoyunWebDavGateway(HttpClient httpClient, Duration requestTimeout, Duration uploadTimeout) {
        this(httpClient, requestTimeout, uploadTimeout, DEFAULT_LIST_TIME_BUDGET, System::nanoTime);
    }

    /** 供单元测试指定目录列举总耗时预算与单调时钟的构造器。 */
    HttpClientJianguoyunWebDavGateway(
            HttpClient httpClient,
            Duration requestTimeout,
            Duration uploadTimeout,
            Duration listTimeBudget,
            LongSupplier nanoClock
    ) {
        this.httpClient = Objects.requireNonNull(httpClient, "httpClient 不能为空");
        this.requestTimeout = Objects.requireNonNull(requestTimeout, "requestTimeout 不能为空");
        this.uploadTimeout = Objects.requireNonNull(uploadTimeout, "uploadTimeout 不能为空");
        this.listTimeBudget = Objects.requireNonNull(listTimeBudget, "listTimeBudget 不能为空");
        this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock 不能为空");
    }

    @Override
    public JianguoyunConnectionCheckResult verifyAndPrepare(JianguoyunCredential credential, boolean ensureBasePath) {
        HttpResponse<String> rootResp = sendPropfind(credential.serverUrl(), credential.basicAuthorizationHeader(), "1");
        validateRootStatus(rootResp.statusCode());
        List<String> rootEntries = parseDisplayNames(rootResp.body());

        if (!ensureBasePath) {
            boolean exists = resourceExists(credential.targetDirectoryUrl(), credential.basicAuthorizationHeader());
            String msg = exists
                    ? "WebDAV 认证成功，工作目录已就绪。"
                    : "WebDAV 认证成功（工作目录将在保存连接时自动创建）。";
            return new JianguoyunConnectionCheckResult(true, rootResp.statusCode(), exists, false, rootEntries, msg);
        }

        boolean created = ensureDirectoryHierarchy(credential, credential.basePath());
        String msg = created
                ? "WebDAV 认证成功，并已自动创建工作目录：" + credential.basePath()
                : "WebDAV 认证成功，工作目录已就绪：" + credential.basePath();
        return new JianguoyunConnectionCheckResult(true, rootResp.statusCode(), true, created, rootEntries, msg);
    }

    @Override
    public JianguoyunUploadResult uploadFile(JianguoyunCredential credential, JianguoyunUploadFile file) {
        Objects.requireNonNull(credential, "credential 不能为空");
        Objects.requireNonNull(file, "file 不能为空");

        String authHeader = credential.basicAuthorizationHeader();
        // 先确保目标父目录（含基础工作目录与相对子目录）逐级存在
        ensureDirectoryHierarchy(credential, file.resolveRemoteDirectory(credential));

        String remotePath = file.resolveRemotePath(credential);
        String remoteUrl = file.resolveRemoteUrl(credential);

        // 若调用方关闭覆盖模式，则先探测目标文件是否已存在
        if (!file.overwrite() && resourceExists(remoteUrl, authHeader)) {
            throw new JianguoyunAuthException(ErrorCode.FILE_ALREADY_EXISTS,
                    "坚果云目标文件已存在，未开启覆盖模式：" + remotePath);
        }

        HttpRequest putRequest = HttpRequest.newBuilder()
                .uri(URI.create(remoteUrl))
                .timeout(uploadTimeout)
                .header("Authorization", authHeader)
                .header("Content-Type", file.contentType())
                .PUT(HttpRequest.BodyPublishers.ofByteArray(file.content()))
                .build();

        HttpResponse<String> resp = execute(putRequest, "上传文件到坚果云失败");
        int statusCode = resp.statusCode();
        validateUploadStatus(statusCode);

        String etag = resp.headers().firstValue("ETag").orElse("");
        boolean created = statusCode == 201;
        return new JianguoyunUploadResult(
                remotePath,
                file.relativePath(),
                remoteUrl,
                file.fileName(),
                file.contentType(),
                file.sizeBytes(),
                etag,
                statusCode,
                created,
                Instant.now()
        );
    }

    @Override
    public JianguoyunDirectoryListing listFiles(JianguoyunCredential credential, String relativeDirectory) {
        Objects.requireNonNull(credential, "credential 不能为空");
        String normalizedDir = JianguoyunUploadFile.normalizeRelativeDirectory(relativeDirectory);
        String basePath = credential.basePath();
        String rootRemotePath = normalizedDir.isEmpty()
                ? basePath
                : ("/".equals(basePath) ? "/" + normalizedDir : basePath + "/" + normalizedDir);
        String serverRoot = trimTrailingSlash(credential.serverUrl());
        String serverPathPrefix = extractServerPathPrefix(serverRoot);
        String rootUrl = serverRoot + JianguoyunCredential.encodePathSegments(rootRemotePath) + "/";
        String authHeader = credential.basicAuthorizationHeader();

        // 使用 Depth=1 广度优先遍历，避免坚果云拒绝 Depth=infinity，同时覆盖 backups/database 等子目录
        Deque<DirTask> queue = new ArrayDeque<>();
        Set<String> visitedDirs = new HashSet<>();
        List<JianguoyunRemoteFile> files = new ArrayList<>();
        queue.add(new DirTask(rootRemotePath, rootUrl, 0));
        visitedDirs.add(rootRemotePath);

        long startedAtNanos = nanoClock.getAsLong();
        long budgetNanos = Math.max(0L, listTimeBudget.toNanos());
        long defaultTimeoutNanos = requestTimeout.toNanos();
        int queriedDirs = 0;
        boolean truncated = false;
        while (!queue.isEmpty()) {
            long remainingNanos = budgetNanos - (nanoClock.getAsLong() - startedAtNanos);
            // 根目录已完成且总耗时预算耗尽时，提前结束并返回已收集文件
            if (queriedDirs > 0 && remainingNanos <= 0L) {
                truncated = true;
                break;
            }
            if (queriedDirs >= MAX_LIST_DIRECTORIES) {
                truncated = true;
                break;
            }
            DirTask current = queue.removeFirst();
            queriedDirs++;

            Duration effectiveTimeout = (remainingNanos > 0L && remainingNanos < defaultTimeoutNanos)
                    ? Duration.ofNanos(remainingNanos)
                    : requestTimeout;
            HttpResponse<String> resp;
            try {
                resp = sendPropfind(current.url(), authHeader, "1", LIST_PROPFIND_BODY, effectiveTimeout);
            } catch (JianguoyunAuthException ex) {
                // 子目录请求触发超时预算时保留已收集文件并标记截断；根目录超时仍向外抛出
                if (current.depth() > 0 && ex.getCause() instanceof HttpTimeoutException) {
                    truncated = true;
                    break;
                }
                throw ex;
            }
            int code = resp.statusCode();
            if (code == 404) {
                // 目标根目录尚未创建时返回 exists=false 空列表；子目录并发被删除时直接跳过
                if (current.depth() == 0) {
                    return new JianguoyunDirectoryListing(basePath, normalizedDir, rootRemotePath, false, false, List.of(), Instant.now());
                }
                continue;
            }
            validateRootStatus(code);

            List<ParsedEntry> entries = parseDirectoryEntries(resp.body(), basePath, current.remotePath(), serverPathPrefix);
            for (ParsedEntry entry : entries) {
                if (entry.isCollection()) {
                    if (visitedDirs.contains(entry.remotePath())) {
                        continue;
                    }
                    if (current.depth() + 1 > MAX_LIST_DEPTH) {
                        truncated = true;
                        continue;
                    }
                    visitedDirs.add(entry.remotePath());
                    String childUrl = serverRoot + JianguoyunCredential.encodePathSegments(entry.remotePath()) + "/";
                    queue.add(new DirTask(entry.remotePath(), childUrl, current.depth() + 1));
                } else {
                    if (files.size() >= MAX_LIST_FILES) {
                        truncated = true;
                        break;
                    }
                    files.add(entry.toRemoteFile());
                }
            }
            if (truncated && files.size() >= MAX_LIST_FILES) {
                break;
            }
        }

        files.sort(Comparator
                .comparing(JianguoyunRemoteFile::lastModified, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(JianguoyunRemoteFile::relativePath, String.CASE_INSENSITIVE_ORDER));
        return new JianguoyunDirectoryListing(basePath, normalizedDir, rootRemotePath, true, truncated, files, Instant.now());
    }

    @Override
    public JianguoyunDownloadStream openDownload(JianguoyunCredential credential, String relativePath) {
        Objects.requireNonNull(credential, "credential 不能为空");
        String normalizedPath = JianguoyunDownloadStream.normalizeRelativeFilePath(relativePath);
        String fileName = JianguoyunDownloadStream.extractFileName(normalizedPath);
        String basePath = credential.basePath();
        String basePrefix = "/".equals(basePath) ? "/" : basePath + "/";
        String remotePath = basePrefix + normalizedPath;
        if (!remotePath.startsWith(basePrefix)) {
            throw new JianguoyunAuthException(ErrorCode.INVALID_FILE, "下载文件路径超出同步工作目录范围");
        }
        String remoteUrl = trimTrailingSlash(credential.serverUrl()) + JianguoyunCredential.encodePathSegments(remotePath);
        String authHeader = credential.basicAuthorizationHeader();

        // 先通过 Depth=0 PROPFIND 校验目标存在且为常规文件而非目录
        HttpResponse<String> probeResp = sendPropfind(remoteUrl, authHeader, "0", LIST_PROPFIND_BODY);
        int probeCode = probeResp.statusCode();
        if (probeCode == 404) {
            throw new JianguoyunAuthException(ErrorCode.FILE_NOT_FOUND, "坚果云中未找到目标文件：" + normalizedPath);
        }
        validateRootStatus(probeCode);
        ProbeInfo probe = parseProbeInfo(probeResp.body());
        if (probe.isCollection()) {
            throw new JianguoyunAuthException(ErrorCode.INVALID_FILE, "目标路径是目录而非文件，无法下载");
        }

        // 以流式 InputStream 发起 WebDAV GET，手动处理安全重定向并确保跨域跳转绝不透传 Basic 凭据
        HttpResponse<InputStream> resp = sendDownloadGetWithSafeRedirects(URI.create(remoteUrl), authHeader, normalizedPath);

        String contentType = resp.headers().firstValue("Content-Type")
                .filter(v -> !v.isBlank())
                .orElse(probe.contentType());
        long contentLength = resp.headers().firstValueAsLong("Content-Length")
                .orElse(probe.contentLength());
        return new JianguoyunDownloadStream(fileName, normalizedPath, remotePath, contentType, contentLength, resp.body());
    }
    /** 使用 Depth=0 的 PROPFIND 探测远程目录或文件是否已存在。 */
    private boolean resourceExists(String resourceUrl, String authHeader) {
        HttpResponse<String> resp = sendPropfind(resourceUrl, authHeader, "0");
        int code = resp.statusCode();
        if (code == 207 || code == 200) {
            return true;
        }
        if (code == 404) {
            return false;
        }
        validateRootStatus(code);
        return false;
    }

    /** 按目录层级逐段检查并在缺失时执行 MKCOL 创建。 */
    private boolean ensureDirectoryHierarchy(JianguoyunCredential credential, String normalizedDirectoryPath) {
        String root = trimTrailingSlash(credential.serverUrl());
        StringBuilder currentEncoded = new StringBuilder();
        boolean anyCreated = false;

        for (String segment : normalizedDirectoryPath.split("/")) {
            if (segment.isEmpty()) {
                continue;
            }
            currentEncoded.append(JianguoyunCredential.encodePathSegments("/" + segment));
            String dirUrl = root + currentEncoded + "/";
            if (!resourceExists(dirUrl, credential.basicAuthorizationHeader())) {
                sendMkcol(dirUrl, credential.basicAuthorizationHeader());
                anyCreated = true;
            }
        }
        return anyCreated;
    }

    private HttpResponse<String> sendPropfind(String url, String authHeader, String depth) {
        return sendPropfind(url, authHeader, depth, PROPFIND_BODY);
    }

    private HttpResponse<String> sendPropfind(String url, String authHeader, String depth, String body) {
        return sendPropfind(url, authHeader, depth, body, requestTimeout);
    }

    private HttpResponse<String> sendPropfind(String url, String authHeader, String depth, String body, Duration timeout) {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(timeout)
                .header("Authorization", authHeader)
                .header("Depth", depth)
                .header("Content-Type", "application/xml; charset=utf-8")
                .method("PROPFIND", HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return execute(request, "查询坚果云 WebDAV 目录失败");
    }

    private void sendMkcol(String dirUrl, String authHeader) {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(dirUrl))
                .timeout(requestTimeout)
                .header("Authorization", authHeader)
                .method("MKCOL", HttpRequest.BodyPublishers.noBody())
                .build();
        HttpResponse<String> resp = execute(request, "创建坚果云工作目录失败");
        int code = resp.statusCode();
        // 201 Created 表示新建成功；405 Method Not Allowed 在 WebDAV 中常表示目录已存在
        if (code != 201 && code != 200 && code != 204 && code != 405) {
            validateRootStatus(code);
            throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR,
                    "创建坚果云工作目录失败（HTTP " + code + "）");
        }
    }

    private HttpResponse<String> execute(HttpRequest request, String errorPrefix) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR, errorPrefix + "：请求被中断", ex);
        } catch (IOException ex) {
            throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR, errorPrefix + "：" + ex.getMessage(), ex);
        }
    }

    /**
     * 执行流式 GET 下载并手动处理 301/302/303/307/308 重定向。
     * 相比 HttpClient.Redirect.NORMAL，手动处理可严格保证跨域跳转时绝不透传手工设置的 Authorization 请求头，
     * 同时阻止 HTTPS 降级为 HTTP 以及无限重定向循环。
     */
    private HttpResponse<InputStream> sendDownloadGetWithSafeRedirects(
            URI initialUri,
            String authHeader,
            String normalizedPath
    ) {
        URI currentUri = initialUri;
        boolean sendAuth = true;
        for (int hop = 0; hop <= MAX_DOWNLOAD_REDIRECTS; hop++) {
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(currentUri)
                    .timeout(uploadTimeout)
                    .GET();
            if (sendAuth) {
                reqBuilder.header("Authorization", authHeader);
            }
            HttpResponse<InputStream> resp = executeStream(reqBuilder.build(), "下载坚果云文件失败");
            int statusCode = resp.statusCode();
            if (statusCode == 200) {
                return resp;
            }
            closeQuietly(resp.body());
            if (isRedirectStatus(statusCode)) {
                if (hop == MAX_DOWNLOAD_REDIRECTS) {
                    throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR, "下载坚果云文件失败：重定向次数过多");
                }
                String location = resp.headers().firstValue("Location").orElse("").trim();
                if (location.isEmpty()) {
                    throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR, "下载坚果云文件失败：重定向缺少目标地址");
                }
                URI nextUri;
                try {
                    nextUri = currentUri.resolve(location);
                } catch (IllegalArgumentException ex) {
                    throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR, "下载坚果云文件失败：重定向目标地址无效", ex);
                }
                String nextScheme = nextUri.getScheme();
                if (nextScheme == null || (!"https".equalsIgnoreCase(nextScheme) && !"http".equalsIgnoreCase(nextScheme))) {
                    throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR, "下载坚果云文件失败：不支持的重定向协议");
                }
                if ("https".equalsIgnoreCase(currentUri.getScheme()) && "http".equalsIgnoreCase(nextScheme)) {
                    throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR, "下载坚果云文件失败：拒绝不安全的协议降级重定向");
                }
                sendAuth = sendAuth && isSameOrigin(initialUri, nextUri);
                currentUri = nextUri;
                continue;
            }
            if (statusCode == 404) {
                throw new JianguoyunAuthException(ErrorCode.FILE_NOT_FOUND, "坚果云中未找到目标文件：" + normalizedPath);
            }
            validateDownloadStatus(statusCode);
        }
        throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR, "下载坚果云文件失败：重定向次数过多");
    }

    private static boolean isRedirectStatus(int statusCode) {
        return statusCode == 301 || statusCode == 302 || statusCode == 303 || statusCode == 307 || statusCode == 308;
    }

    private static boolean isSameOrigin(URI a, URI b) {
        if (a.getScheme() == null || b.getScheme() == null || a.getHost() == null || b.getHost() == null) {
            return false;
        }
        return a.getScheme().equalsIgnoreCase(b.getScheme())
                && a.getHost().equalsIgnoreCase(b.getHost())
                && effectivePort(a) == effectivePort(b);
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }
    private HttpResponse<InputStream> executeStream(HttpRequest request, String errorPrefix) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR, errorPrefix + "：请求被中断", ex);
        } catch (IOException ex) {
            throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR, errorPrefix + "：" + ex.getMessage(), ex);
        }
    }

    private static void closeQuietly(InputStream stream) {
        if (stream == null) {
            return;
        }
        try {
            stream.close();
        } catch (IOException ignored) {
            // 忽略错误响应体关闭异常，避免掩盖原始业务错误
        }
    }

    /** 校验 WebDAV GET 下载响应状态码。 */
    private static void validateDownloadStatus(int statusCode) {
        if (statusCode == 401) {
            throw new JianguoyunAuthException(ErrorCode.AUTHENTICATION_FAILED,
                    "坚果云账号邮箱或第三方应用密码错误（HTTP 401），请确认填写的是第三方应用密码而非登录密码");
        }
        if (statusCode == 403) {
            throw new JianguoyunAuthException(ErrorCode.ACCESS_DENIED,
                    "坚果云拒绝下载文件（HTTP 403），请检查应用密码权限或稍后重试");
        }
        if (statusCode == 429) {
            throw new JianguoyunAuthException(ErrorCode.ACCESS_DENIED,
                    "坚果云 WebDAV 请求过于频繁（HTTP 429），请稍后再试");
        }
        throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR,
                "下载坚果云文件失败（HTTP " + statusCode + "）");
    }
    /** 校验 WebDAV PUT 上传响应状态码，200/201/204 视为成功。 */
    private static void validateUploadStatus(int statusCode) {
        if (statusCode == 201 || statusCode == 204 || statusCode == 200) {
            return;
        }
        if (statusCode == 401) {
            throw new JianguoyunAuthException(ErrorCode.AUTHENTICATION_FAILED,
                    "坚果云账号邮箱或第三方应用密码错误（HTTP 401），请确认填写的是第三方应用密码而非登录密码");
        }
        if (statusCode == 403) {
            throw new JianguoyunAuthException(ErrorCode.ACCESS_DENIED,
                    "坚果云拒绝上传文件（HTTP 403），请检查应用密码权限或稍后重试");
        }
        if (statusCode == 429) {
            throw new JianguoyunAuthException(ErrorCode.ACCESS_DENIED,
                    "坚果云 WebDAV 请求过于频繁（HTTP 429），请稍后再试");
        }
        throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR,
                "上传文件到坚果云失败（HTTP " + statusCode + "）");
    }

    private static void validateRootStatus(int statusCode) {
        if (statusCode == 207 || statusCode == 200) {
            return;
        }
        if (statusCode == 401) {
            throw new JianguoyunAuthException(ErrorCode.AUTHENTICATION_FAILED,
                    "坚果云账号邮箱或第三方应用密码错误（HTTP 401），请确认填写的是第三方应用密码而非登录密码");
        }
        if (statusCode == 403) {
            throw new JianguoyunAuthException(ErrorCode.ACCESS_DENIED,
                    "坚果云拒绝访问（HTTP 403），请检查应用密码权限或稍后重试");
        }
        if (statusCode == 429) {
            throw new JianguoyunAuthException(ErrorCode.ACCESS_DENIED,
                    "坚果云 WebDAV 请求过于频繁（HTTP 429），请稍后再试");
        }
        throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR,
                "坚果云 WebDAV 返回异常状态码：HTTP " + statusCode);
    }

    /** 从 WebDAV multistatus XML 中提取一级子目录/文件显示名，用于直观回显。 */
    static List<String> parseDisplayNames(String xmlBody) {
        if (xmlBody == null || xmlBody.isBlank()) {
            return List.of();
        }
        try {
            Document doc = parseXmlSecurely(xmlBody);
            NodeList nodes = doc.getElementsByTagNameNS(DAV_NS, "displayname");
            List<String> names = new ArrayList<>();
            for (int i = 0; i < nodes.getLength(); i++) {
                String text = nodes.item(i).getTextContent();
                if (text != null) {
                    String trimmed = text.trim();
                    if (!trimmed.isEmpty() && !"dav".equalsIgnoreCase(trimmed) && !names.contains(trimmed)) {
                        names.add(trimmed);
                    }
                }
            }
            return names;
        } catch (Exception ignored) {
            return List.of();
        }
    }

    /** 解析单层 PROPFIND Depth=1 的 multistatus XML，区分目录与文件并提取元数据。 */
    static List<ParsedEntry> parseDirectoryEntries(
            String xmlBody,
            String basePath,
            String currentRemotePath,
            String serverPathPrefix
    ) {
        if (xmlBody == null || xmlBody.isBlank()) {
            return List.of();
        }
        Document doc;
        try {
            doc = parseXmlSecurely(xmlBody);
        } catch (Exception ex) {
            throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR, "解析坚果云目录响应失败", ex);
        }

        String currentPrefix = "/".equals(currentRemotePath) ? "/" : currentRemotePath + "/";
        String basePrefix = "/".equals(basePath) ? "/" : basePath + "/";
        NodeList responses = doc.getElementsByTagNameNS(DAV_NS, "response");
        List<ParsedEntry> result = new ArrayList<>();

        for (int i = 0; i < responses.getLength(); i++) {
            if (!(responses.item(i) instanceof Element responseEl)) {
                continue;
            }
            String href = directChildText(responseEl, "href");
            String entryPath = normalizeHrefPath(href, serverPathPrefix);
            // 跳过自身节点、越界路径以及包含上级跳转的异常响应
            if (entryPath.isEmpty() || entryPath.equals(currentRemotePath)
                    || !entryPath.startsWith(currentPrefix) || !entryPath.startsWith(basePrefix)
                    || entryPath.contains("/../") || entryPath.endsWith("/..")) {
                continue;
            }

            List<Element> propElements = findOkPropElements(responseEl);
            if (propElements.isEmpty()) {
                continue;
            }

            boolean isCollection = propElements.stream().anyMatch(HttpClientJianguoyunWebDavGateway::isCollectionResource);
            String displayName = firstNonBlankChildText(propElements, "displayname");
            String fallbackName = entryPath.substring(entryPath.lastIndexOf('/') + 1);
            String fileName = displayName.isEmpty() ? fallbackName : displayName;
            String relativePath = entryPath.substring(basePrefix.length());
            if (relativePath.isEmpty()) {
                continue;
            }

            long sizeBytes = parseLongSafe(firstNonBlankChildText(propElements, "getcontentlength"));
            String contentType = firstNonBlankChildText(propElements, "getcontenttype");
            Instant lastModified = parseHttpInstant(firstNonBlankChildText(propElements, "getlastmodified"));
            String etag = firstNonBlankChildText(propElements, "getetag");
            result.add(new ParsedEntry(isCollection, fileName, relativePath, entryPath, sizeBytes, contentType, lastModified, etag));
        }
        return result;
    }

    /** 禁用 DTD 与外部实体，防范 XXE 注入。 */
    private static Document parseXmlSecurely(String xmlBody) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setExpandEntityReferences(false);
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xmlBody)));
    }

    /** 收集同一 response 下全部 HTTP 200 状态对应的 prop 节点（兼容 RFC 4918 多 propstat 分组）。 */
    private static List<Element> findOkPropElements(Element responseEl) {
        List<Element> okProps = new ArrayList<>();
        List<Element> statuslessProps = new ArrayList<>();
        boolean hasStatusPropstat = false;
        NodeList children = responseEl.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (!(node instanceof Element propstat) || !isDavElement(propstat, "propstat")) {
                continue;
            }
            Element prop = directChildElement(propstat, "prop");
            if (prop == null) {
                continue;
            }
            String status = directChildText(propstat, "status").trim();
            if (status.isEmpty()) {
                statuslessProps.add(prop);
                continue;
            }
            hasStatusPropstat = true;
            if (isOkHttpStatus(status)) {
                okProps.add(prop);
            }
        }
        if (!okProps.isEmpty()) {
            return okProps;
        }
        return hasStatusPropstat ? List.of() : statuslessProps;
    }

    private static boolean isOkHttpStatus(String status) {
        return status.matches(".*\\s200(\\s.*|$)");
    }

    /** 在合并后的多个 200 OK prop 节点中读取首个非空属性值。 */
    private static String firstNonBlankChildText(List<Element> propElements, String localName) {
        for (Element propEl : propElements) {
            String text = directChildText(propEl, localName).trim();
            if (!text.isEmpty()) {
                return text;
            }
        }
        return "";
    }

    private static boolean isCollectionResource(Element propEl) {
        Element resourceType = directChildElement(propEl, "resourcetype");
        return resourceType != null && directChildElement(resourceType, "collection") != null;
    }

    private static Element directChildElement(Element parent, String localName) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node instanceof Element el && isDavElement(el, localName)) {
                return el;
            }
        }
        return null;
    }

    private static String directChildText(Element parent, String localName) {
        Element el = directChildElement(parent, localName);
        return el == null || el.getTextContent() == null ? "" : el.getTextContent();
    }

    private static boolean isDavElement(Element el, String localName) {
        return DAV_NS.equals(el.getNamespaceURI()) && localName.equals(el.getLocalName());
    }

    private static String normalizeHrefPath(String href, String serverPathPrefix) {
        String rawPath = extractRawPath(href);
        if (rawPath.isEmpty()) {
            return "";
        }
        String decoded = decodePathSafely(rawPath);
        if (!decoded.startsWith("/")) {
            decoded = "/" + decoded;
        }
        decoded = trimTrailingSlash(decoded);
        if (decoded.isEmpty()) {
            decoded = "/";
        }
        if (serverPathPrefix.isEmpty()) {
            return decoded;
        }
        if (decoded.equals(serverPathPrefix)) {
            return "/";
        }
        if (decoded.startsWith(serverPathPrefix + "/")) {
            return decoded.substring(serverPathPrefix.length());
        }
        return "";
    }

    private static String extractRawPath(String href) {
        String trimmed = href == null ? "" : href.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        String pathPart = trimmed;
        int schemeSep = pathPart.indexOf("://");
        if (schemeSep >= 0) {
            int firstSlash = pathPart.indexOf('/', schemeSep + 3);
            pathPart = firstSlash >= 0 ? pathPart.substring(firstSlash) : "/";
        }
        int hashIdx = pathPart.indexOf('#');
        if (hashIdx >= 0) {
            pathPart = pathPart.substring(0, hashIdx);
        }
        int queryIdx = pathPart.indexOf('?');
        if (queryIdx >= 0) {
            pathPart = pathPart.substring(0, queryIdx);
        }
        return pathPart;
    }

    /** 解码 WebDAV 路径中的百分号编码，并将字面量加号保留为 + 而非空格。 */
    private static String decodePathSafely(String rawPath) {
        try {
            return URLDecoder.decode(rawPath.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return rawPath;
        }
    }

    private static String extractServerPathPrefix(String serverRoot) {
        String rawPath = trimTrailingSlash(extractRawPath(serverRoot));
        return "/".equals(rawPath) ? "" : rawPath;
    }

    private static String trimTrailingSlash(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        int end = value.length();
        while (end > 1 && value.charAt(end - 1) == '/') {
            end--;
        }
        return value.substring(0, end);
    }

    private static long parseLongSafe(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0L;
        }
        try {
            return Math.max(0L, Long.parseLong(raw.trim()));
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private static Instant parseHttpInstant(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        try {
            return ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
        } catch (DateTimeParseException ignored) {
            try {
                return Instant.parse(trimmed);
            } catch (DateTimeParseException ignoredAgain) {
                return null;
            }
        }
    }

    /** 解析单资源 PROPFIND Depth=0 响应，判断是否为目录并提取回退元数据。 */
    private static ProbeInfo parseProbeInfo(String xmlBody) {
        if (xmlBody == null || xmlBody.isBlank()) {
            return new ProbeInfo(false, "", -1L);
        }
        Document doc;
        try {
            doc = parseXmlSecurely(xmlBody);
        } catch (Exception ex) {
            throw new JianguoyunAuthException(ErrorCode.WEBDAV_ERROR, "解析坚果云文件元数据失败", ex);
        }
        NodeList responses = doc.getElementsByTagNameNS(DAV_NS, "response");
        for (int i = 0; i < responses.getLength(); i++) {
            if (!(responses.item(i) instanceof Element responseEl)) {
                continue;
            }
            List<Element> propElements = findOkPropElements(responseEl);
            if (propElements.isEmpty()) {
                continue;
            }
            boolean isCollection = propElements.stream().anyMatch(HttpClientJianguoyunWebDavGateway::isCollectionResource);
            String contentType = firstNonBlankChildText(propElements, "getcontenttype");
            String lenText = firstNonBlankChildText(propElements, "getcontentlength");
            long contentLength = lenText.isEmpty() ? -1L : parseLongSafe(lenText);
            return new ProbeInfo(isCollection, contentType, contentLength);
        }
        return new ProbeInfo(false, "", -1L);
    }

    private record ProbeInfo(boolean isCollection, String contentType, long contentLength) {}
    private record DirTask(String remotePath, String url, int depth) {}

    record ParsedEntry(
            boolean isCollection,
            String fileName,
            String relativePath,
            String remotePath,
            long sizeBytes,
            String contentType,
            Instant lastModified,
            String etag
    ) {
        JianguoyunRemoteFile toRemoteFile() {
            return new JianguoyunRemoteFile(fileName, relativePath, remotePath, sizeBytes, contentType, lastModified, etag);
        }
    }
}
