-- 增加可选的出题后动作设置，现有实例默认留空（无额外动作），无需重新设置。
ALTER TABLE knowledge_mcp_setup
    ADD COLUMN post_quiz_action TEXT NULL COMMENT '出题后动作指令';