package com.example.backend.knowledge.study.domain.model;

import java.util.Locale;

/** 出题范围来源枚举：支持学习画像自定义大纲、知识库现有分类及知识库现有专题。 */
public enum QuizScopeSource {
    /** 使用学习画像中配置的自定义出题大纲。 */
    PROFILE("profile"),
    /** 使用知识库中已有的分类名称作为抽题范围。 */
    KB_CATEGORY("kb_category"),
    /** 使用知识库中已有的专题标题作为抽题范围。 */
    KB_TOPIC("kb_topic");

    private final String code;

    QuizScopeSource(String code) {
        this.code = code;
    }

    /** 返回协议层使用的小写标识。 */
    public String code() {
        return code;
    }

    /** 将外部输入字符串解析为范围来源枚举，空值默认返回 PROFILE。 */
    public static QuizScopeSource fromValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return PROFILE;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        return switch (normalized) {
            case "profile", "custom", "custom_list" -> PROFILE;
            case "kb_category", "category" -> KB_CATEGORY;
            case "kb_topic", "topic" -> KB_TOPIC;
            default -> throw new IllegalArgumentException(
                    "不支持的出题范围来源: " + raw + "，可选值为 profile、kb_category、kb_topic");
        };
    }
}
