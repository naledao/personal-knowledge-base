-- 已完成设置的实例直接获得 ELI5 默认值，同时保留原有完成状态和草稿。
ALTER TABLE knowledge_mcp_setup
    ADD COLUMN answer_skill_code VARCHAR(64) NOT NULL DEFAULT 'eli5' COMMENT '当前生效的解答 Skill 标识';
