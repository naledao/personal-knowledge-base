package com.example.backend.jianguoyun.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.example.backend.jianguoyun.domain.model.JianguoyunAccountConfig;
import com.example.backend.jianguoyun.domain.model.JianguoyunCredential;
import com.example.backend.jianguoyun.infrastructure.security.JianguoyunSecretCipher;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 坚果云账号配置仓储单元测试：覆盖记录密钥读写优先级与旧数据兼容。 */
class MyBatisJianguoyunAccountConfigRepositoryTests {

    private static JianguoyunAccountConfig sampleConfig(String password) {
        Instant now = Instant.parse("2026-12-31T10:00:00Z");
        return new JianguoyunAccountConfig(
                "default",
                new JianguoyunCredential("https://dav.jianguoyun.com/dav/", "u@qq.com", password, "/我的坚果云/knowledge-interview"),
                now, now, now
        );
    }

    private static JianguoyunAccountConfigRow sampleRow(String storedPassword, String storedKey) {
        JianguoyunAccountConfigRow row = new JianguoyunAccountConfigRow();
        row.setId(1L);
        row.setConfigKey("default");
        row.setServerUrl("https://dav.jianguoyun.com/dav/");
        row.setUsername("u@qq.com");
        row.setAppPassword(storedPassword);
        row.setEncryptionKey(storedKey);
        row.setBasePath("/我的坚果云/knowledge-interview");
        LocalDateTime now = LocalDateTime.of(2026, 12, 31, 10, 0, 0);
        row.setLastVerifiedAt(now);
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        return row;
    }

    @Test
    void savesWithEnvKeyAndUpdatesKeyColumnWhenEnvDiffersFromRowKey() {
        JianguoyunAccountConfigMapper mapper = mock(JianguoyunAccountConfigMapper.class);
        JianguoyunSecretCipher newEnvCipher = new JianguoyunSecretCipher("new-env-key");
        MyBatisJianguoyunAccountConfigRepository repo = new MyBatisJianguoyunAccountConfigRepository(mapper, newEnvCipher);

        repo.save(sampleConfig("rotated-pass"));

        ArgumentCaptor<JianguoyunAccountConfigRow> captor = ArgumentCaptor.forClass(JianguoyunAccountConfigRow.class);
        verify(mapper).upsert(captor.capture());
        verify(mapper, never()).findEncryptionKeyByConfigKey(any());
        JianguoyunAccountConfigRow saved = captor.getValue();
        assertEquals("new-env-key", saved.getEncryptionKey());
        assertTrue(JianguoyunSecretCipher.isEncrypted(saved.getAppPassword()));
        assertEquals("rotated-pass", newEnvCipher.decrypt(saved.getAppPassword(), saved.getEncryptionKey()));
    }

    @Test
    void preservesExistingEncryptionKeyWhenEnvKeyMissing() {
        JianguoyunAccountConfigMapper mapper = mock(JianguoyunAccountConfigMapper.class);
        when(mapper.findEncryptionKeyByConfigKey("default")).thenReturn("imported-row-key");
        JianguoyunSecretCipher noEnvCipher = new JianguoyunSecretCipher("");
        MyBatisJianguoyunAccountConfigRepository repo = new MyBatisJianguoyunAccountConfigRepository(mapper, noEnvCipher);

        repo.save(sampleConfig("keep-encrypted-pass"));

        ArgumentCaptor<JianguoyunAccountConfigRow> captor = ArgumentCaptor.forClass(JianguoyunAccountConfigRow.class);
        verify(mapper).upsert(captor.capture());
        JianguoyunAccountConfigRow saved = captor.getValue();
        assertEquals("imported-row-key", saved.getEncryptionKey());
        assertTrue(JianguoyunSecretCipher.isEncrypted(saved.getAppPassword()));
        assertEquals("keep-encrypted-pass", noEnvCipher.decrypt(saved.getAppPassword(), saved.getEncryptionKey()));
    }

    @Test
    void savesPlaintextWithNullKeyWhenNeitherEnvNorExistingKeyPresent() {
        JianguoyunAccountConfigMapper mapper = mock(JianguoyunAccountConfigMapper.class);
        when(mapper.findEncryptionKeyByConfigKey("default")).thenReturn(null);
        MyBatisJianguoyunAccountConfigRepository repo = new MyBatisJianguoyunAccountConfigRepository(mapper, new JianguoyunSecretCipher(""));

        repo.save(sampleConfig("plain-pass"));

        ArgumentCaptor<JianguoyunAccountConfigRow> captor = ArgumentCaptor.forClass(JianguoyunAccountConfigRow.class);
        verify(mapper).upsert(captor.capture());
        JianguoyunAccountConfigRow saved = captor.getValue();
        assertEquals("plain-pass", saved.getAppPassword());
        assertNull(saved.getEncryptionKey());
    }

    @Test
    void loadsConfigDecryptingWithRowKeyEvenWhenEnvKeyDiffersOrMissing() {
        JianguoyunSecretCipher oldCipher = new JianguoyunSecretCipher("old-row-key");
        String enc = oldCipher.encrypt("imported-secret");
        JianguoyunAccountConfigMapper mapper = mock(JianguoyunAccountConfigMapper.class);
        when(mapper.findByConfigKey("default")).thenReturn(sampleRow(enc, "old-row-key"));

        MyBatisJianguoyunAccountConfigRepository differentEnvRepo = new MyBatisJianguoyunAccountConfigRepository(mapper, new JianguoyunSecretCipher("different-env-key"));
        Optional<JianguoyunAccountConfig> fromDifferentEnv = differentEnvRepo.findByConfigKey("default");
        assertTrue(fromDifferentEnv.isPresent());
        assertEquals("imported-secret", fromDifferentEnv.get().credential().appPassword());
        assertEquals(LocalDateTime.of(2026, 12, 31, 10, 0, 0).toInstant(ZoneOffset.UTC), fromDifferentEnv.get().updatedAt());

        MyBatisJianguoyunAccountConfigRepository noEnvRepo = new MyBatisJianguoyunAccountConfigRepository(mapper, new JianguoyunSecretCipher(""));
        assertEquals("imported-secret", noEnvRepo.findByConfigKey("default").orElseThrow().credential().appPassword());
    }

    @Test
    void loadsConfigFallingBackToEnvKeyWhenRowKeyMissing() {
        JianguoyunSecretCipher envCipher = new JianguoyunSecretCipher("env-key");
        String enc = envCipher.encrypt("legacy-env-secret");
        JianguoyunAccountConfigMapper mapper = mock(JianguoyunAccountConfigMapper.class);
        when(mapper.findByConfigKey("default")).thenReturn(sampleRow(enc, null));

        MyBatisJianguoyunAccountConfigRepository repo = new MyBatisJianguoyunAccountConfigRepository(mapper, envCipher);
        assertEquals("legacy-env-secret", repo.findByConfigKey("default").orElseThrow().credential().appPassword());
    }

    @Test
    void loadsPlaintextConfigWithOrWithoutEnvKey() {
        JianguoyunAccountConfigMapper mapper = mock(JianguoyunAccountConfigMapper.class);
        when(mapper.findByConfigKey("default")).thenReturn(sampleRow("legacy-plain", null));

        assertEquals("legacy-plain", new MyBatisJianguoyunAccountConfigRepository(mapper, new JianguoyunSecretCipher("")).findByConfigKey("default").orElseThrow().credential().appPassword());
        assertEquals("legacy-plain", new MyBatisJianguoyunAccountConfigRepository(mapper, new JianguoyunSecretCipher("some-env-key")).findByConfigKey("default").orElseThrow().credential().appPassword());
    }
}
