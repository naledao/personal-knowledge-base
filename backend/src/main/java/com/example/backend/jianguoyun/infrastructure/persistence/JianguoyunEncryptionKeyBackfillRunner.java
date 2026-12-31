package com.example.backend.jianguoyun.infrastructure.persistence;

import com.example.backend.jianguoyun.infrastructure.security.JianguoyunSecretCipher;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 应用启动就绪后，将环境变量 JIANGUOYUN_ENCRYPTION_KEY 幂等回填到存量密文记录的 encryption_key 列。
 * 仅在密钥列为空且环境变量可成功解密时补写；解密失败仅记录不含敏感值的告警，不阻止应用启动。
 */
@Component
@ConditionalOnProperty(
        name = "jianguoyun.webdav.encryption-key-backfill-enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class JianguoyunEncryptionKeyBackfillRunner {
    private static final Logger log = LoggerFactory.getLogger(JianguoyunEncryptionKeyBackfillRunner.class);

    private final JianguoyunAccountConfigMapper mapper;
    private final JianguoyunSecretCipher secretCipher;

    public JianguoyunEncryptionKeyBackfillRunner(
            JianguoyunAccountConfigMapper mapper,
            JianguoyunSecretCipher secretCipher
    ) {
        this.mapper = mapper;
        this.secretCipher = secretCipher;
    }

    /** Spring Boot 启动就绪后执行存量密文密钥列回填，异常仅记告警而不影响服务可用性。 */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            backfillMissingKeys();
        } catch (RuntimeException ex) {
            log.warn("启动后回填坚果云加密密钥列失败，将在下次启动时重试：{}", ex.getClass().getSimpleName());
        }
    }

    /** 执行一次幂等回填，返回实际补写成功的记录数。 */
    public int backfillMissingKeys() {
        if (!secretCipher.hasKey()) {
            return 0;
        }
        List<JianguoyunAccountConfigRow> rows = mapper.findEncryptedRowsMissingKey();
        if (rows == null || rows.isEmpty()) {
            return 0;
        }
        int updated = 0;
        for (JianguoyunAccountConfigRow row : rows) {
            if (row == null || !JianguoyunSecretCipher.isEncrypted(row.getAppPassword())) {
                continue;
            }
            try {
                // 先确认环境变量密钥确实可解密当前密文，避免写入错误密钥
                secretCipher.decrypt(row.getAppPassword());
            } catch (IllegalStateException ex) {
                log.warn("坚果云配置 {} 启动回填加密密钥失败（已跳过，不阻止启动）：{}", row.getConfigKey(), ex.getMessage());
                continue;
            }
            try {
                if (mapper.backfillEncryptionKey(row.getId(), row.getAppPassword(), secretCipher.rawKey()) > 0) {
                    updated++;
                }
            } catch (RuntimeException ex) {
                // 数据库层异常仅记录异常类名，避免底层消息带出 SQL 参数细节
                log.warn("坚果云配置 {} 写入回填密钥失败（已跳过，不阻止启动）：{}", row.getConfigKey(), ex.getClass().getSimpleName());
            }
        }
        if (updated > 0) {
            log.info("已为 {} 条坚果云存量加密配置补写数据库加密密钥列", updated);
        }
        return updated;
    }
}
