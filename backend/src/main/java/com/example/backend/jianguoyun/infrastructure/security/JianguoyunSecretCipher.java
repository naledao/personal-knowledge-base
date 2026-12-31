package com.example.backend.jianguoyun.infrastructure.security;

import com.example.backend.jianguoyun.infrastructure.config.JianguoyunProperties;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 坚果云第三方应用密码落盘加解密组件。
 * 支持环境变量 JIANGUOYUN_ENCRYPTION_KEY 与记录自带密钥列配合使用；两者均为空时透明透传明文。
 */
@Component
public class JianguoyunSecretCipher {
    private static final String PREFIX = "enc:v1:";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH_BYTES = 12;
    private static final int TAG_LENGTH_BITS = 128;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final String rawKey;
    private final SecretKey secretKey;

    @Autowired
    public JianguoyunSecretCipher(JianguoyunProperties properties) {
        this(properties.getEncryptionKey());
    }

    /** 使用给定密钥初始化加解密器；留空表示未配置环境变量密钥。 */
    public JianguoyunSecretCipher(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            this.rawKey = null;
            this.secretKey = null;
        } else {
            this.rawKey = rawKey;
            this.secretKey = deriveAes256Key(rawKey);
        }
    }

    /** 判断环境变量是否配置了有效的加密密钥。 */
    public boolean hasKey() {
        return rawKey != null;
    }

    /** 返回当前环境配置的原始加密密钥（未配置返回 null），禁止写入日志或接口响应。 */
    public String rawKey() {
        return rawKey;
    }

    /** 判断数据库存储值是否带有本组件密文前缀。 */
    public static boolean isEncrypted(String storedValue) {
        return storedValue != null && storedValue.startsWith(PREFIX);
    }

    /**
     * 计算写入数据库时应使用的加密密钥。
     * 优先级：环境变量密钥 > 记录已有密钥 > null（明文存储）。
     */
    public String resolveWriteKey(String existingStoredKey) {
        if (this.rawKey != null) {
            return this.rawKey;
        }
        if (existingStoredKey != null && !existingStoredKey.isBlank()) {
            return existingStoredKey;
        }
        return null;
    }

    /** 使用当前环境变量密钥加密明文密码；未配置时原样返回。 */
    public String encrypt(String plaintext) {
        return encrypt(plaintext, this.rawKey);
    }

    /** 使用指定原始密钥加密明文密码；密钥为空时原样返回。 */
    public String encrypt(String plaintext, String overrideRawKey) {
        if (plaintext == null || plaintext.isBlank() || overrideRawKey == null || overrideRawKey.isBlank()) {
            return plaintext;
        }
        SecretKey effectiveKey = resolveSecretKey(overrideRawKey);
        try {
            byte[] iv = new byte[IV_LENGTH_BYTES];
            SECURE_RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, effectiveKey, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] cipherBytes = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = ByteBuffer.allocate(iv.length + cipherBytes.length)
                    .put(iv)
                    .put(cipherBytes)
                    .array();
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("坚果云密码加密失败", ex);
        }
    }

    /** 使用当前环境变量密钥解密密码；若不带密文前缀则按明文返回。 */
    public String decrypt(String storedValue) {
        return decrypt(storedValue, null);
    }

    /**
     * 解密已保存的密码；若不带密文前缀则按明文返回。
     * 密文密钥优先级：记录自带密钥 > 环境变量 JIANGUOYUN_ENCRYPTION_KEY。
     */
    public String decrypt(String storedValue, String storedRawKey) {
        if (storedValue == null || storedValue.isBlank() || !isEncrypted(storedValue)) {
            return storedValue;
        }
        String effectiveRawKey = (storedRawKey != null && !storedRawKey.isBlank()) ? storedRawKey : this.rawKey;
        if (effectiveRawKey == null) {
            throw new IllegalStateException("数据库中的坚果云应用密码已加密，但既未保存记录密钥也未配置 JIANGUOYUN_ENCRYPTION_KEY");
        }
        SecretKey effectiveKey = resolveSecretKey(effectiveRawKey);
        try {
            byte[] combined = Base64.getDecoder().decode(storedValue.substring(PREFIX.length()));
            if (combined.length <= IV_LENGTH_BYTES) {
                throw new IllegalStateException("坚果云密文格式损坏");
            }
            byte[] iv = new byte[IV_LENGTH_BYTES];
            byte[] cipherBytes = new byte[combined.length - IV_LENGTH_BYTES];
            System.arraycopy(combined, 0, iv, 0, IV_LENGTH_BYTES);
            System.arraycopy(combined, IV_LENGTH_BYTES, cipherBytes, 0, cipherBytes.length);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, effectiveKey, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            return new String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("坚果云密码解密失败，请核对记录密钥或 JIANGUOYUN_ENCRYPTION_KEY 配置", ex);
        }
    }

    private SecretKey resolveSecretKey(String candidateRawKey) {
        if (this.rawKey != null && this.rawKey.equals(candidateRawKey)) {
            return this.secretKey;
        }
        return deriveAes256Key(candidateRawKey);
    }

    private static SecretKey deriveAes256Key(String rawKey) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            byte[] keyBytes = sha256.digest(rawKey.getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(keyBytes, "AES");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("当前运行环境不支持 SHA-256", ex);
        }
    }
}
