-- 知识分类自定义图标表：仅保存 128x128 PNG Data URL，删除分类时级联删除。
CREATE TABLE IF NOT EXISTS knowledge_category_icon (
    category_id BIGINT UNSIGNED NOT NULL COMMENT '关联分类主键',
    data_url MEDIUMTEXT NOT NULL COMMENT '128x128 PNG Data URL',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (category_id),
    CONSTRAINT fk_category_icon_category FOREIGN KEY (category_id) REFERENCES knowledge_category(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='知识分类自定义图标表';