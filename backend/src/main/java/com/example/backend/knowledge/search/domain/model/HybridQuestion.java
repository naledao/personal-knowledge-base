package com.example.backend.knowledge.search.domain.model;

import com.example.backend.knowledge.shared.domain.service.EntryPlainTextExtractor;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 混合检索使用的独立正文投影，不改变原有轻量列表查询。 */
public record HybridQuestion(long id, String title, String summary, String answer) {
    public HybridQuestion plainText() {
        return new HybridQuestion(id, plain(title), plain(summary), plain(answer));
    }

    private static String plain(String value) {
        return value == null ? "" : EntryPlainTextExtractor.extract(value);
    }

    /** 长度前缀避免不同字段组合产生相同的哈希输入。 */
    public String contentHash(String model, int dimensions, String queryPrefix, String documentPrefix) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : new String[]{title, summary, answer, model, Integer.toString(dimensions), queryPrefix, documentPrefix}) {
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.length).array());
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public String embeddingText() {
        String text = title + "\n" + summary;
        int length = text.codePointCount(0, text.length());
        return text.substring(0, text.offsetByCodePoints(0, Math.min(length, 4000)));
    }
}
