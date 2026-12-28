package com.example.backend.knowledge.category.domain.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** 知识分类自定义图标 PNG Data URL 校验单元测试。 */
class KnowledgeCategoryIconTests {
    private static String createPngDataUrl(int width, int height) throws IOException {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(37, 99, 235));
        g.fillRect(0, 0, width, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    }

    @Test
    void acceptsValid128x128Png() throws IOException {
        String dataUrl = createPngDataUrl(128, 128);
        assertEquals(dataUrl, KnowledgeCategoryIcon.validateDataUrl(dataUrl));
    }

    @Test
    void rejectsSvgAndWrongPrefix() {
        String svg = "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString("<svg></svg>".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> KnowledgeCategoryIcon.validateDataUrl(svg));
        assertThrows(IllegalArgumentException.class, () -> KnowledgeCategoryIcon.validateDataUrl("https://example.com/a.png"));
        assertThrows(IllegalArgumentException.class, () -> KnowledgeCategoryIcon.validateDataUrl(" "));
    }

    @Test
    void rejectsInvalidBase64() {
        assertThrows(IllegalArgumentException.class, () -> KnowledgeCategoryIcon.validateDataUrl("data:image/png;base64,!!!not-base64!!!"));
    }

    @Test
    void rejectsNonPngBytesAndWrongSize() throws IOException {
        String fakePng = "data:image/png;base64," + Base64.getEncoder().encodeToString("not-a-png".getBytes(StandardCharsets.UTF_8));
        assertThrows(IllegalArgumentException.class, () -> KnowledgeCategoryIcon.validateDataUrl(fakePng));
        String small = createPngDataUrl(64, 64);
        assertThrows(IllegalArgumentException.class, () -> KnowledgeCategoryIcon.validateDataUrl(small));
    }

    @Test
    void rejectsOversizedPayload() {
        byte[] tooLarge = new byte[KnowledgeCategoryIcon.MAX_DECODED_BYTES + 1];
        String payload = "data:image/png;base64," + Base64.getEncoder().encodeToString(tooLarge);
        assertThrows(IllegalArgumentException.class, () -> KnowledgeCategoryIcon.validateDataUrl(payload));
    }
}