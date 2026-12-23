package com.example.backend.knowledge.setup.domain;

/** 读取实例设置状态，所有写入都按版本比较并递增。 */
public interface McpSetupRepository {
    McpSetupState read();

    McpSetupState lock();

    boolean saveDraft(long expectedRevision, String draftJson);

    boolean complete(long expectedRevision, String requestId, String answerSkillCode,
            String answerMode, String answerPrompt, String organizePreference);

}
