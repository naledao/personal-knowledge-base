package com.example.backend.jianguoyun.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.example.backend.jianguoyun.infrastructure.security.JianguoyunSecretCipher;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 坚果云存量密文密钥列启动回填单元测试。 */
class JianguoyunEncryptionKeyBackfillRunnerTests {

    private static JianguoyunAccountConfigRow row(Long id, String key, String password) {
        JianguoyunAccountConfigRow r = new JianguoyunAccountConfigRow();
        r.setId(id);
        r.setConfigKey(key);
        r.setAppPassword(password);
        return r;
    }

    @Test
    void skipsQueryWhenEnvKeyMissing() {
        JianguoyunAccountConfigMapper mapper = mock(JianguoyunAccountConfigMapper.class);
        JianguoyunEncryptionKeyBackfillRunner runner = new JianguoyunEncryptionKeyBackfillRunner(mapper, new JianguoyunSecretCipher(""));

        assertEquals(0, runner.backfillMissingKeys());
        verifyNoInteractions(mapper);
    }

    @Test
    void backfillsMatchingEncryptedRowsAndSkipsWrongKeyOrPlaintext() {
        JianguoyunSecretCipher envCipher = new JianguoyunSecretCipher("env-key");
        JianguoyunSecretCipher otherCipher = new JianguoyunSecretCipher("other-key");
        String matchEnc = envCipher.encrypt("p-match");
        String wrongEnc = otherCipher.encrypt("p-wrong");

        JianguoyunAccountConfigMapper mapper = mock(JianguoyunAccountConfigMapper.class);
        when(mapper.findEncryptedRowsMissingKey()).thenReturn(List.of(
                row(1L, "match", matchEnc),
                row(2L, "wrong", wrongEnc),
                row(3L, "plain", "plain-pass")
        ));
        when(mapper.backfillEncryptionKey(1L, matchEnc, "env-key")).thenReturn(1);

        JianguoyunEncryptionKeyBackfillRunner runner = new JianguoyunEncryptionKeyBackfillRunner(mapper, envCipher);
        assertEquals(1, runner.backfillMissingKeys());

        verify(mapper).backfillEncryptionKey(1L, matchEnc, "env-key");
        verify(mapper, never()).backfillEncryptionKey(eq(2L), any(), any());
        verify(mapper, never()).backfillEncryptionKey(eq(3L), any(), any());
    }

    @Test
    void swallowsRuntimeExceptionsOnApplicationReady() {
        JianguoyunAccountConfigMapper mapper = mock(JianguoyunAccountConfigMapper.class);
        when(mapper.findEncryptedRowsMissingKey()).thenThrow(new IllegalStateException("db unavailable"));
        JianguoyunEncryptionKeyBackfillRunner runner = new JianguoyunEncryptionKeyBackfillRunner(mapper, new JianguoyunSecretCipher("env-key"));

        assertDoesNotThrow(runner::onApplicationReady);
    }

    @Test
    void skipsSingleRowUpdateFailureAndContinuesRemainingRows() {
        JianguoyunSecretCipher envCipher = new JianguoyunSecretCipher("env-key");
        String enc1 = envCipher.encrypt("p1");
        String enc2 = envCipher.encrypt("p2");
        JianguoyunAccountConfigMapper mapper = mock(JianguoyunAccountConfigMapper.class);
        when(mapper.findEncryptedRowsMissingKey()).thenReturn(List.of(row(1L, "k1", enc1), row(2L, "k2", enc2)));
        when(mapper.backfillEncryptionKey(1L, enc1, "env-key")).thenThrow(new RuntimeException("simulated db error"));
        when(mapper.backfillEncryptionKey(2L, enc2, "env-key")).thenReturn(1);

        JianguoyunEncryptionKeyBackfillRunner runner = new JianguoyunEncryptionKeyBackfillRunner(mapper, envCipher);
        assertEquals(1, runner.backfillMissingKeys());
        verify(mapper).backfillEncryptionKey(2L, enc2, "env-key");
    }
}
