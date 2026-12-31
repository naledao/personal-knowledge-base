package com.example.backend.jianguoyun.infrastructure.persistence;

import com.example.backend.jianguoyun.domain.model.JianguoyunAccountConfig;
import com.example.backend.jianguoyun.domain.repository.JianguoyunAccountConfigRepository;
import com.example.backend.jianguoyun.infrastructure.security.JianguoyunSecretCipher;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/** 坚果云账号配置仓储的 MyBatis 实现。 */
@Repository
public class MyBatisJianguoyunAccountConfigRepository implements JianguoyunAccountConfigRepository {
    private final JianguoyunAccountConfigMapper mapper;
    private final JianguoyunSecretCipher secretCipher;

    public MyBatisJianguoyunAccountConfigRepository(
            JianguoyunAccountConfigMapper mapper,
            JianguoyunSecretCipher secretCipher
    ) {
        this.mapper = mapper;
        this.secretCipher = secretCipher;
    }

    @Override
    public Optional<JianguoyunAccountConfig> findByConfigKey(String configKey) {
        JianguoyunAccountConfigRow row = mapper.findByConfigKey(configKey);
        return row == null ? Optional.empty() : Optional.of(row.toDomain(secretCipher));
    }

    @Override
    public void save(JianguoyunAccountConfig config) {
        // 无环境变量密钥时沿用记录中已有的加密密钥，避免再次保存误清空密钥列
        String existingKey = secretCipher.hasKey() ? null : mapper.findEncryptionKeyByConfigKey(config.configKey());
        mapper.upsert(JianguoyunAccountConfigRow.fromDomain(config, secretCipher, existingKey));
    }

    @Override
    public void deleteByConfigKey(String configKey) {
        mapper.deleteByConfigKey(configKey);
    }
}
