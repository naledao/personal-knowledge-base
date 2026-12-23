-- 增加画像级出题设置。
ALTER TABLE knowledge_study_profile
    ADD COLUMN quiz_phrasing_preference TEXT NULL COMMENT '出题表述偏好',
    ADD COLUMN post_quiz_action TEXT NULL COMMENT '出题后动作';
