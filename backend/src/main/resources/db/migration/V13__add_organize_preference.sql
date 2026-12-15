-- 增加可选的整理偏好，现有实例继续使用原整理规则，无需重新设置。
ALTER TABLE knowledge_mcp_setup
    ADD COLUMN organize_preference TEXT NULL COMMENT '知识库整理偏好';
