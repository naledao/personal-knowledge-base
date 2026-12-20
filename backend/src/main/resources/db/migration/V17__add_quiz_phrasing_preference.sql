-- 增加可选的出题表述偏好设置，现有实例默认留空（无额外偏好），无需重新设置。
ALTER TABLE knowledge_mcp_setup
    ADD COLUMN quiz_phrasing_preference TEXT NULL COMMENT '出题表述偏好';