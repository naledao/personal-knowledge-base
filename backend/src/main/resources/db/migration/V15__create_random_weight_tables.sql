-- 为学习画像出题范围与知识库随手回顾创建权重表，实现“初始权重一致、抽中递增、权重越小抽中概率越大”的加权随机机制。

CREATE TABLE IF NOT EXISTS knowledge_study_scope_weight (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键 ID',
    profile_code VARCHAR(64) NOT NULL COMMENT '所属学习画像标识',
    scope_source VARCHAR(32) NOT NULL COMMENT '出题范围来源：PROFILE / KB_CATEGORY / KB_TOPIC',
    topic_name VARCHAR(255) NOT NULL COMMENT '出题范围条目名称（自定义方向、分类名或专题标题）',
    weight INT NOT NULL DEFAULT 1 COMMENT '当前权重值，初始统一为 1，每抽中一次加 1；值越小抽中概率越大',
    draw_count INT NOT NULL DEFAULT 0 COMMENT '累计抽中次数',
    last_drawn_at DATETIME NULL COMMENT '最近一次抽中时间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_study_scope_weight (profile_code, scope_source, topic_name),
    KEY idx_study_scope_weight_profile (profile_code, scope_source)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='学习画像出题范围权重表';

CREATE TABLE IF NOT EXISTS knowledge_question_random_weight (
    question_id BIGINT UNSIGNED NOT NULL COMMENT '知识条目主键 ID',
    weight INT NOT NULL DEFAULT 1 COMMENT '随手回顾权重值，初始统一为 1，每抽中一次加 1；值越小抽中概率越大',
    draw_count INT NOT NULL DEFAULT 0 COMMENT '累计随手回顾抽中次数',
    last_drawn_at DATETIME NULL COMMENT '最近一次抽中时间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (question_id),
    KEY idx_question_random_weight (weight, question_id),
    CONSTRAINT fk_question_random_weight_question
        FOREIGN KEY (question_id) REFERENCES knowledge_question (id) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识条目随手回顾权重表';