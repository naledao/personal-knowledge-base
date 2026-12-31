package com.example.backend.jianguoyun.infrastructure.security;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** 坚果云密码加解密组件单元测试。 */
class JianguoyunSecretCipherTests {

    @Test
    void encryptsAndDecryptsWithAesGcmWhenKeyConfigured() {
        JianguoyunSecretCipher cipher = new JianguoyunSecretCipher("jianguoyun-secret-key");
        String enc1 = cipher.encrypt("app-password-abc");
        String enc2 = cipher.encrypt("app-password-abc");

        assertTrue(enc1.startsWith("enc:v1:"));
        assertNotEquals(enc1, enc2);
        assertEquals("app-password-abc", cipher.decrypt(enc1));
        assertEquals("app-password-abc", cipher.decrypt(enc2));
    }

    @Test
    void passesThroughPlaintextWhenKeyIsBlank() {
        JianguoyunSecretCipher cipher = new JianguoyunSecretCipher("");
        assertEquals("plain-pass", cipher.encrypt("plain-pass"));
        assertEquals("plain-pass", cipher.decrypt("plain-pass"));
        assertEquals("plain-pass", cipher.decrypt("plain-pass", "unused-key"));
    }

    @Test
    void decryptsUsingStoredKeyFirstEvenWhenEnvKeyDiffers() {
        JianguoyunSecretCipher oldCipher = new JianguoyunSecretCipher("old-key");
        String ciphertext = oldCipher.encrypt("app-password-old");
        JianguoyunSecretCipher newEnvCipher = new JianguoyunSecretCipher("new-env-key");

        assertEquals("app-password-old", newEnvCipher.decrypt(ciphertext, "old-key"));
    }

    @Test
    void decryptsUsingStoredKeyWhenEnvKeyMissing() {
        JianguoyunSecretCipher oldCipher = new JianguoyunSecretCipher("stored-key");
        String ciphertext = oldCipher.encrypt("app-password-stored");
        JianguoyunSecretCipher noEnvCipher = new JianguoyunSecretCipher("");

        assertEquals("app-password-stored", noEnvCipher.decrypt(ciphertext, "stored-key"));
    }

    @Test
    void fallsBackToEnvKeyWhenStoredKeyBlank() {
        JianguoyunSecretCipher envCipher = new JianguoyunSecretCipher("env-only-key");
        String ciphertext = envCipher.encrypt("app-password-env");

        assertEquals("app-password-env", envCipher.decrypt(ciphertext, null));
        assertEquals("app-password-env", envCipher.decrypt(ciphertext, "   "));
    }

    @Test
    void failsWithoutLeakingSecretsWhenNoKeyOrWrongStoredKey() {
        JianguoyunSecretCipher origin = new JianguoyunSecretCipher("origin-key");
        String ciphertext = origin.encrypt("super-secret-pass");

        JianguoyunSecretCipher noEnv = new JianguoyunSecretCipher("");
        IllegalStateException missingKeyEx = assertThrows(IllegalStateException.class,
                () -> noEnv.decrypt(ciphertext, null));
        assertFalse(missingKeyEx.getMessage().contains(ciphertext));
        assertFalse(missingKeyEx.getMessage().contains("super-secret-pass"));

        // 记录密钥非空但错误时，即使环境变量匹配也不静默回退，避免掩盖损坏数据
        IllegalStateException wrongRowKeyEx = assertThrows(IllegalStateException.class,
                () -> origin.decrypt(ciphertext, "wrong-row-key"));
        assertFalse(wrongRowKeyEx.getMessage().contains(ciphertext));
        assertFalse(wrongRowKeyEx.getMessage().contains("wrong-row-key"));
        assertFalse(wrongRowKeyEx.getMessage().contains("origin-key"));
    }

    @Test
    void resolveWriteKeyPrefersEnvKeyThenExistingThenNull() {
        JianguoyunSecretCipher withEnv = new JianguoyunSecretCipher("env-key");
        assertEquals("env-key", withEnv.resolveWriteKey("old-key"));
        assertEquals("env-key", withEnv.resolveWriteKey(null));

        JianguoyunSecretCipher withoutEnv = new JianguoyunSecretCipher("");
        assertEquals("old-key", withoutEnv.resolveWriteKey("old-key"));
        assertNull(withoutEnv.resolveWriteKey(null));
        assertNull(withoutEnv.resolveWriteKey("   "));
    }

    @Test
    void encryptsWithOverrideKeyAndPassesThroughBlankKey() {
        JianguoyunSecretCipher noEnv = new JianguoyunSecretCipher("");
        String enc = noEnv.encrypt("p1", "override-key");
        assertTrue(JianguoyunSecretCipher.isEncrypted(enc));
        assertEquals("p1", noEnv.decrypt(enc, "override-key"));
        assertEquals("p1", noEnv.encrypt("p1", "  "));
    }
}
