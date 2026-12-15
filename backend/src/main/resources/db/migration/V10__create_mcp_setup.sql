-- 单知识库实例共用一份设置状态；迁移不会自动完成首次设置。
CREATE TABLE knowledge_mcp_setup (
    scope_key VARCHAR(32) NOT NULL,
    revision BIGINT NOT NULL DEFAULT 0,
    schema_version INT NOT NULL DEFAULT 1,
    active_revision BIGINT NULL,
    draft_json MEDIUMTEXT NULL,
    committed_draft_revision BIGINT NULL,
    committed_request_id VARCHAR(80) NULL,
    completed_at DATETIME NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (scope_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
INSERT INTO knowledge_mcp_setup (scope_key) VALUES ('knowledge-base');
