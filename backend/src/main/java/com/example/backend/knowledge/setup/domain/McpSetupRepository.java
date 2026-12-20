package com.example.backend.knowledge.setup.domain;

/** 读取实例设置状态，所有写入都按版本比较并递增。 */
public interface McpSetupRepository {
    McpSetupState read();

    McpSetupState lock();

    boolean saveDraft(long expectedRevision, String draftJson);

    boolean complete(long expectedRevision, String requestId, String answerSkillCode,
            String answerMode, String answerPrompt, String organizePreference, String postQuizAction,
            String quizPhrasingPreference);

    /** 直接更新生效的出题后动作设置（供前端配置页保存使用），并同步更新已有草稿，按版本乐观锁递增 revision。 */
    boolean updatePostQuizAction(long expectedRevision, String postQuizAction, String draftJson);

    /** 直接更新生效的出题表述偏好设置（供前端配置页保存使用），并同步更新已有草稿，按版本乐观锁递增 revision。 */
    boolean updateQuizPhrasingPreference(long expectedRevision, String quizPhrasingPreference, String draftJson);
}