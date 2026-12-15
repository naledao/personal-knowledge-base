package com.example.backend.knowledge.study.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** 只加载随应用发布、经审阅的解答 Skill，不接收客户端指定的文件路径。 */
@Component
public class StudyAnswerSkills {
    public static final String DEFAULT_CODE = "eli5";
    private final Map<String, LoadedSkill> skills;
    private final List<Summary> summaries;

    public record Summary(String code, String name, String description, String source) { }
    public record LoadedSkill(Summary skill, String original, String instructions) { }
    private record Entry(String code, String name, String description, String resource, String source,
            boolean frontMatter) { }

    public StudyAnswerSkills() throws IOException {
        Map<String, LoadedSkill> catalog = new LinkedHashMap<>();
        try (var stream = new ClassPathResource("answer-skills/catalog.json").getInputStream()) {
            List<Entry> entries = new ObjectMapper().readValue(stream, new TypeReference<List<Entry>>() { });
            for (Entry entry : entries) {
                if (entry.code() == null || !entry.code().matches("[a-z][a-z0-9_-]{0,63}")
                        || entry.resource() == null || !entry.resource().startsWith("answer-skills/")
                        || entry.resource().contains("..") || !entry.resource().endsWith(".md")
                        || catalog.containsKey(entry.code())) {
                    throw new IllegalStateException("无效或重复的解答 Skill 目录项");
                }
                String original;
                try (var content = new ClassPathResource(entry.resource()).getInputStream()) {
                    original = new String(content.readAllBytes(), StandardCharsets.UTF_8);
                }
                String instructions = original;
                if (entry.frontMatter()) {
                    String normalized = original.replace("\r\n", "\n");
                    int end = normalized.indexOf("\n---\n", 4);
                    if (!normalized.startsWith("---\n") || end < 0) {
                        throw new IllegalStateException("Skill 缺少说明头: " + entry.code());
                    }
                    instructions = normalized.substring(end + 5);
                }
                if (instructions.isBlank()) {
                    throw new IllegalStateException("Skill 内容为空: " + entry.code());
                }
                catalog.put(entry.code(), new LoadedSkill(
                        new Summary(entry.code(), entry.name(), entry.description(), entry.source()),
                        original, instructions.strip()));
            }
        }
        if (!catalog.containsKey(DEFAULT_CODE)) {
            throw new IllegalStateException("缺少默认解答 Skill");
        }
        summaries = catalog.values().stream().map(LoadedSkill::skill).toList();
        skills = Map.copyOf(catalog);
    }

    public List<Summary> list() {
        return summaries;
    }

    public boolean contains(String code) {
        return code != null && skills.containsKey(code);
    }

    public LoadedSkill get(String code) {
        if (!contains(code)) {
            throw new IllegalArgumentException("未找到解答 Skill: " + code);
        }
        return skills.get(code);
    }

    /** 已生效的 Skill 意外下架时，回退到随应用发布的默认项。 */
    public String effectiveCode(String code) {
        return contains(code) ? code : DEFAULT_CODE;
    }
}
