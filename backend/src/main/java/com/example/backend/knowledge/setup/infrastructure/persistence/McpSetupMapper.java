package com.example.backend.knowledge.setup.infrastructure.persistence;

import com.example.backend.knowledge.setup.domain.McpSetupState;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 以固定实例行串行化草稿和完成操作，不与 MCP 会话绑定。 */
@Mapper
public interface McpSetupMapper {
    String STATE_QUERY = """
            SELECT revision, schema_version, active_revision, draft_json,
                   committed_draft_revision, committed_request_id, answer_skill_code, answer_mode, answer_prompt,
                   organize_preference, post_quiz_action, quiz_phrasing_preference
            FROM knowledge_mcp_setup WHERE scope_key = 'knowledge-base'
            """;

    @Select(STATE_QUERY)
    McpSetupState read();

    @Select(STATE_QUERY + " FOR UPDATE")
    McpSetupState lock();

    @Update("""
            UPDATE knowledge_mcp_setup SET draft_json = #{draftJson,jdbcType=LONGVARCHAR},
                revision = revision + 1
            WHERE scope_key = 'knowledge-base' AND revision = #{expectedRevision}
            """)
    int saveDraft(@Param("expectedRevision") long expectedRevision, @Param("draftJson") String draftJson);

    @Update("""
            UPDATE knowledge_mcp_setup SET active_revision = #{expectedRevision} + 1,
                committed_draft_revision = #{expectedRevision}, committed_request_id = #{requestId},
                revision = #{expectedRevision} + 1, draft_json = NULL, answer_skill_code = #{answerSkillCode},
                answer_mode = #{answerMode}, answer_prompt = #{answerPrompt,jdbcType=LONGVARCHAR},
                organize_preference = #{organizePreference,jdbcType=LONGVARCHAR},
                post_quiz_action = #{postQuizAction,jdbcType=LONGVARCHAR},
                quiz_phrasing_preference = #{quizPhrasingPreference,jdbcType=LONGVARCHAR}, completed_at = CURRENT_TIMESTAMP
            WHERE scope_key = 'knowledge-base' AND revision = #{expectedRevision} AND draft_json IS NOT NULL
            """)
    int complete(@Param("expectedRevision") long expectedRevision, @Param("requestId") String requestId,
            @Param("answerSkillCode") String answerSkillCode, @Param("answerMode") String answerMode,
            @Param("answerPrompt") String answerPrompt, @Param("organizePreference") String organizePreference,
            @Param("postQuizAction") String postQuizAction,
            @Param("quizPhrasingPreference") String quizPhrasingPreference);

    /** 直接更新生效的出题后动作指令及同步后的草稿并递增版本号，不影响首次设置完成状态与其余设置项。 */
    @Update("""
            UPDATE knowledge_mcp_setup SET post_quiz_action = #{postQuizAction,jdbcType=LONGVARCHAR}, draft_json = #{draftJson,jdbcType=LONGVARCHAR},
                revision = revision + 1
            WHERE scope_key = 'knowledge-base' AND revision = #{expectedRevision}
            """)
    int updatePostQuizAction(@Param("expectedRevision") long expectedRevision,
            @Param("postQuizAction") String postQuizAction, @Param("draftJson") String draftJson);

    /** 直接更新生效的出题表述偏好及同步后的草稿并递增版本号，不影响首次设置完成状态与其余设置项。 */
    @Update("""
            UPDATE knowledge_mcp_setup SET quiz_phrasing_preference = #{quizPhrasingPreference,jdbcType=LONGVARCHAR}, draft_json = #{draftJson,jdbcType=LONGVARCHAR},
                revision = revision + 1
            WHERE scope_key = 'knowledge-base' AND revision = #{expectedRevision}
            """)
    int updateQuizPhrasingPreference(@Param("expectedRevision") long expectedRevision,
            @Param("quizPhrasingPreference") String quizPhrasingPreference, @Param("draftJson") String draftJson);
}