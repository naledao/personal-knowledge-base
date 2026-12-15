-- 主回答和辅助 Skill 分别持久化，保留既有 Skill 和设置完成状态。
ALTER TABLE knowledge_mcp_setup
    ADD COLUMN answer_mode VARCHAR(32) NOT NULL DEFAULT 'standard' COMMENT '主回答模式',
    ADD COLUMN answer_prompt TEXT NULL COMMENT '自定义主回答提示词';
