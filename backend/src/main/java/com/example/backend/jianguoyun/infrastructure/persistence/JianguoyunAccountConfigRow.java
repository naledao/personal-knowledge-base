package com.example.backend.jianguoyun.infrastructure.persistence;

import com.example.backend.jianguoyun.domain.model.JianguoyunAccountConfig;
import com.example.backend.jianguoyun.domain.model.JianguoyunCredential;
import com.example.backend.jianguoyun.infrastructure.security.JianguoyunSecretCipher;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/** 坚果云账号配置 MyBatis 持久化对象，统一按 UTC 存取时间字段。 */
public class JianguoyunAccountConfigRow {
    private Long id;
    private String configKey;
    private String serverUrl;
    private String username;
    private String appPassword;
    private String encryptionKey;
    private String basePath;
    private LocalDateTime lastVerifiedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public JianguoyunAccountConfigRow() {
    }

    /** 将领域聚合根转换为持久化行对象（未指定已有记录密钥）。 */
    public static JianguoyunAccountConfigRow fromDomain(JianguoyunAccountConfig config, JianguoyunSecretCipher cipher) {
        return fromDomain(config, cipher, null);
    }

    /**
     * 将领域聚合根转换为持久化行对象。
     * 加密密钥优先级：环境变量 > 记录已有密钥；两者均为空时存明文且密钥列为 null。
     */
    public static JianguoyunAccountConfigRow fromDomain(
            JianguoyunAccountConfig config,
            JianguoyunSecretCipher cipher,
            String existingEncryptionKey
    ) {
        String writeKey = cipher.resolveWriteKey(existingEncryptionKey);
        JianguoyunAccountConfigRow row = new JianguoyunAccountConfigRow();
        row.setConfigKey(config.configKey());
        row.setServerUrl(config.credential().serverUrl());
        row.setUsername(config.credential().username());
        row.setAppPassword(cipher.encrypt(config.credential().appPassword(), writeKey));
        row.setEncryptionKey(writeKey);
        row.setBasePath(config.credential().basePath());
        row.setLastVerifiedAt(toUtcLocalDateTime(config.lastVerifiedAt()));
        row.setCreatedAt(toUtcLocalDateTime(config.createdAt()));
        row.setUpdatedAt(toUtcLocalDateTime(config.updatedAt()));
        return row;
    }

    /** 将数据库行解密并还原为领域聚合根（密文优先使用记录密钥，为空时回退环境变量密钥）。 */
    public JianguoyunAccountConfig toDomain(JianguoyunSecretCipher cipher) {
        JianguoyunCredential credential = new JianguoyunCredential(
                serverUrl,
                username,
                cipher.decrypt(appPassword, encryptionKey),
                basePath
        );
        return new JianguoyunAccountConfig(
                configKey,
                credential,
                toUtcInstant(lastVerifiedAt),
                toUtcInstant(createdAt),
                toUtcInstant(updatedAt)
        );
    }

    private static LocalDateTime toUtcLocalDateTime(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant toUtcInstant(LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.toInstant(ZoneOffset.UTC);
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getConfigKey() { return configKey; }
    public void setConfigKey(String configKey) { this.configKey = configKey; }
    public String getServerUrl() { return serverUrl; }
    public void setServerUrl(String serverUrl) { this.serverUrl = serverUrl; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getAppPassword() { return appPassword; }
    public void setAppPassword(String appPassword) { this.appPassword = appPassword; }
    public String getEncryptionKey() { return encryptionKey; }
    public void setEncryptionKey(String encryptionKey) { this.encryptionKey = encryptionKey; }
    public String getBasePath() { return basePath; }
    public void setBasePath(String basePath) { this.basePath = basePath; }
    public LocalDateTime getLastVerifiedAt() { return lastVerifiedAt; }
    public void setLastVerifiedAt(LocalDateTime lastVerifiedAt) { this.lastVerifiedAt = lastVerifiedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
