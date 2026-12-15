package com.example.backend.knowledge.organization.application;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** 空值表示沿用随应用发布的整理偏好，设置页面和整理入口使用同一默认值。 */
@Component
public class KnowledgeOrganizePreference {
    private final String defaults;

    public KnowledgeOrganizePreference() {
        try (var input = new ClassPathResource("prompts/knowledge-organize-default-preference.md").getInputStream()) {
            this.defaults = new String(input.readAllBytes(), StandardCharsets.UTF_8).strip();
        } catch (IOException ex) {
            throw new IllegalStateException("无法读取默认知识库整理偏好", ex);
        }
        if (defaults.isEmpty()) {
            throw new IllegalStateException("默认知识库整理偏好不能为空");
        }
    }

    public String resolve(String preference) {
        return preference == null || preference.isBlank() ? defaults : preference;
    }
}
