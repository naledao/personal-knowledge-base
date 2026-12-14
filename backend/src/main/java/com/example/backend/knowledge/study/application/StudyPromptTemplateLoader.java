package com.example.backend.knowledge.study.application;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * 从 classpath 加载出题与解答引导 Markdown 模板。
 */
@Component
public class StudyPromptTemplateLoader {
    private final String quizRulesTemplate;
    private final String explainRulesTemplate;

    /** 启动时加载并缓存模板内容，确保规则与服务一起打包部署。 */
    public StudyPromptTemplateLoader() {
        this.quizRulesTemplate = readResource("prompts/quiz-rules.md");
        this.explainRulesTemplate = readResource("prompts/explain-rules.md");
    }

    public String quizRulesTemplate() {
        return quizRulesTemplate;
    }

    public String explainRulesTemplate() {
        return explainRulesTemplate;
    }

    private String readResource(String path) {
        try (var input = new ClassPathResource(path).getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("无法读取学习引导模板资源: " + path, ex);
        }
    }
}
