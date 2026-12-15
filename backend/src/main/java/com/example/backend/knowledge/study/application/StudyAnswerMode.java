package com.example.backend.knowledge.study.application;

import java.util.Arrays;
import java.util.List;

/** 主回答模式与辅助 Skill 独立，所有模式都先在对话里直接回答。 */
public enum StudyAnswerMode {
    STANDARD("standard", "标准", "先给结论，再展开关键原理、示例和取舍。"),
    CONCISE("concise", "简明", "直接给结论、关键理由和必要步骤，不展开无关细节。"),
    DETAILED("detailed", "深入", "完整解释机制、工程示例、适用边界和常见误区，必要时在正文给出代码。"),
    CUSTOM("custom", "自定义", "按用户保存的主回答提示词组织正文。");

    private final String code;
    private final String label;
    private final String instruction;

    StudyAnswerMode(String code, String label, String instruction) {
        this.code = code;
        this.label = label;
        this.instruction = instruction;
    }

    public record Option(String code, String label, String instruction) { }

    public static List<Option> options() {
        return Arrays.stream(values()).map(mode -> new Option(mode.code, mode.label, mode.instruction)).toList();
    }

    public static StudyAnswerMode find(String code) {
        return Arrays.stream(values()).filter(mode -> mode.code.equals(code)).findFirst().orElse(null);
    }

    public static StudyAnswerMode effective(String code, String customPrompt) {
        StudyAnswerMode mode = find(code);
        return mode == null || (mode == CUSTOM && (customPrompt == null || customPrompt.isBlank())) ? STANDARD : mode;
    }

    public String code() { return code; }
    public String label() { return label; }
    public String instruction() { return instruction; }
}
