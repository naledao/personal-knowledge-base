-- 将旧全局设置复制至所有已有画像，并废弃不兼容的设置草稿。
UPDATE knowledge_study_profile p
JOIN knowledge_mcp_setup s ON s.scope_key = 'knowledge-base'
SET p.quiz_phrasing_preference = s.quiz_phrasing_preference,
    p.post_quiz_action = s.post_quiz_action;

UPDATE knowledge_mcp_setup
SET draft_json = NULL, revision = revision + 1
WHERE scope_key = 'knowledge-base' AND draft_json IS NOT NULL;
