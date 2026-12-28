package com.example.backend.knowledge.category.domain.model;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.LocalDateTime;
import java.util.Base64;
import javax.imageio.ImageIO;

/** 知识分类自定义图标领域模型，约束为 128x128 且解码后不超过 96 KB 的 PNG Data URL。 */
public record KnowledgeCategoryIcon(long categoryId, String dataUrl, LocalDateTime updatedAt) {
    public static final String DATA_URL_PREFIX = "data:image/png;base64,";
    public static final int MAX_DECODED_BYTES = 96 * 1024;
    public static final int REQUIRED_SIZE = 128;
    private static final byte[] PNG_SIGNATURE = new byte[] {
        (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    /** 校验并规范化上传的 PNG Data URL，非法内容抛出 IllegalArgumentException（对应 HTTP 400）。 */
    public static String validateDataUrl(String rawDataUrl) {
        if (rawDataUrl == null || rawDataUrl.isBlank()) {
            throw new IllegalArgumentException("图标数据不能为空");
        }
        String value = rawDataUrl.trim();
        if (!value.startsWith(DATA_URL_PREFIX)) {
            throw new IllegalArgumentException("仅支持 PNG 格式的 Data URL（前缀必须为 data:image/png;base64,）");
        }
        String base64Payload = value.substring(DATA_URL_PREFIX.length());
        if (base64Payload.isEmpty()) {
            throw new IllegalArgumentException("图标 Base64 内容不能为空");
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64Payload);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("图标 Base64 编码无效", ex);
        }
        if (bytes.length == 0 || bytes.length > MAX_DECODED_BYTES) {
            throw new IllegalArgumentException("图标解码后大小不能超过 96 KB");
        }
        if (!hasValidPngHeader(bytes)) {
            throw new IllegalArgumentException("文件内容不是有效的 PNG 图片");
        }
        // 先检查 IHDR 块尺寸，避免解码异常大图造成内存开销。
        int headerWidth = readIhdrInt(bytes, 16);
        int headerHeight = readIhdrInt(bytes, 20);
        if (headerWidth != REQUIRED_SIZE || headerHeight != REQUIRED_SIZE) {
            throw new IllegalArgumentException("图标尺寸必须为 128×128");
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null || image.getWidth() != REQUIRED_SIZE || image.getHeight() != REQUIRED_SIZE) {
                throw new IllegalArgumentException("图标图片无法解码或尺寸不是 128×128");
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("图标图片解码失败", ex);
        }
        return DATA_URL_PREFIX + base64Payload;
    }

    private static boolean hasValidPngHeader(byte[] bytes) {
        if (bytes.length < 24) {
            return false;
        }
        for (int i = 0; i < PNG_SIGNATURE.length; i++) {
            if (bytes[i] != PNG_SIGNATURE[i]) {
                return false;
            }
        }
        // IHDR 块长度应为 13，且紧随签名之后。
        return readIhdrInt(bytes, 8) == 13
            && bytes[12] == 'I'
            && bytes[13] == 'H'
            && bytes[14] == 'D'
            && bytes[15] == 'R';
    }

    private static int readIhdrInt(byte[] bytes, int offset) {
        return ByteBuffer.wrap(bytes, offset, 4).getInt();
    }
}